package ai.readflow.spike.ai

import android.content.Context
import ai.readflow.spike.core.TextMetrics
import ai.readflow.spike.train.Question
import ai.readflow.spike.library.VocabItem
import ai.readflow.spike.train.SentenceSplitter
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 三个固定调用点：切段、出题、抽词。
 *
 * 所有输出都必须能过机器校验，校验不过就当没做——宁可这一段没有题，
 * 也不把可能错的题给孩子。校验不过时整条链路退回本地规则。
 */
object AiStudio {

    class BadOutput(override val message: String) : Exception(message)

    data class SegUnit(val title: String, val text: String)

    // ------------------------------------------------------------ 切段

    /**
     * 按章总字数规划切几段、每段的实际目标字数。
     * 关键：目标字数是下限 —— 先用「章字数 / 目标」取整得到段数 n，
     * 再用「章字数 / n」作为每段的实际目标（必然 >= 目标），这样不会剩尾巴。
     * 例：1417 字、目标 500 -> n = 2、每段约 708 字。
     */
    fun plan(chars: Int, target: Int): Pair<Int, Int> {
        val t = target.coerceAtLeast(1)
        val min = (t * 0.8f).toInt()
        var n = Math.round(chars.toFloat() / t).coerceAtLeast(1)
        while (n > 1 && chars / n < min) n--
        return n to (chars / n).coerceAtLeast(1)
    }

    /**
     * 下限校验：只要有一段低于「目标字数 × 0.9」，就整章按句重切，
     * 而不是把剩下的字并到前一段（并段会让前一段越来越长、后一段越来越没有）。
     */
    fun enforce(units: List<SegUnit>, target: Int): List<SegUnit> {
        if (units.isEmpty()) return units
        val min = (target * 0.8f).toInt()
        if (units.all { TextMetrics.countReadableChars(it.text) >= min }) return units
        val total = units.sumOf { TextMetrics.countReadableChars(it.text) }
        val n = plan(total, target).first
        return balanced(SentenceSplitter.sentences(units.joinToString("") { it.text }), n, min)
    }

    /**
     * 把句子按「累计字数最接近 total*k/n」的位置切成 n 段，然后做一次下限修正
     * （某段不够就从下一段借一句）。这是兜底：保证每段接近均分且不低于下限。
     */
    fun balanced(sentences: List<String>, n: Int, min: Int): List<SegUnit> {
        if (sentences.isEmpty()) return emptyList()
        val cs = sentences.map { TextMetrics.countReadableChars(it) }
        val cum = IntArray(sentences.size + 1)
        for (i in sentences.indices) cum[i + 1] = cum[i] + cs[i]
        val total = cum[sentences.size]
        val want = n.coerceIn(1, sentences.size)

        val bounds = ArrayList<Int>()
        bounds.add(0)
        for (k in 1 until want) {
            val ideal = total.toLong() * k / want
            var best = bounds.last() + 1
            var bestD = Long.MAX_VALUE
            var j = bounds.last() + 1
            val limit = sentences.size - (want - k)
            while (j <= limit) {
                val d = kotlin.math.abs(cum[j] - ideal)
                if (d < bestD) { bestD = d; best = j }
                j++
            }
            bounds.add(best)
        }
        bounds.add(sentences.size)
        // 下限修正：不够就从下一段借句子（只借，不并段）
        for (i in 0 until want - 1) {
            while (cum[bounds[i + 1]] - cum[bounds[i]] < min && bounds[i + 1] + 1 < bounds[i + 2]) {
                bounds[i + 1] = bounds[i + 1] + 1
            }
        }
        val out = ArrayList<SegUnit>()
        for (i in 0 until want) {
            val a = bounds[i]
            val b = bounds[i + 1]
            if (b <= a) continue
            out.add(SegUnit("第 ${out.size + 1} 段", sentences.subList(a, b).joinToString("")))
        }
        return out
    }

    suspend fun segment(
        cfg: AiSettings.Config,
        sentences: List<String>,
        target: Int = 250,
        paras: List<Int>? = null,
    ): List<SegUnit> {
        if (sentences.isEmpty()) return emptyList()
        val paraOf = paras ?: sentences.indices.map { 0 }
        val out = ArrayList<SegUnit>()
        var start = 0
        while (start < sentences.size) {
            // 每次送 60 句 / 2200 字以内，避免模型记不住位置
            var end = start
            var chars = 0
            while (end < sentences.size && end - start < 60 && chars < 2200) {
                chars += TextMetrics.countReadableChars(sentences[end])
                end++
            }
            val chunk = sentences.subList(start, end)
            val chunkParas = paraOf.subList(start, end)
            val segs = runCatching { segmentChunk(cfg, chunk, chunkParas, target) }.getOrNull()
            val raw = if (segs.isNullOrEmpty()) ruleSplit(chunk, target, chunkParas) else segs
            out.addAll(rebalance(raw, target))
            start = end
        }
        // 跨 chunk 的接缝处也可能留下一个短段
        return rebalance(out, target)
    }

    private suspend fun segmentChunk(
        cfg: AiSettings.Config,
        sentences: List<String>,
        paras: List<Int>,
        target: Int,
    ): List<SegUnit> {
        val numbered = sentences.mapIndexed { i, s -> "${i + 1}. $s" }.joinToString("\n")
        val system = "你是中文分级读物的编辑，负责把一段书稿切成孩子一次能读完的短段落。只输出 JSON。"
        val user = """
            下面是一段书稿，已按顺序编号为 ${sentences.size} 句。

            $numbered

            请把它切成若干段，每段不少于 ${(target * 0.8f).toInt()} 字，一般在 $target 到 ${(target * 1.5f).toInt()} 字之间，**最后一小段也不能少于这个下限**。语义完整性优先于字数：宁可某段超出区间，也不要把一句话、一个场景拆开。要求：
            1) 只能在某一句结束之后断开，不能从句子中间断开；
            2) 按意思切：一个场景、一次完整的对话、一段完整的论述再断，不要把同一件事拆成两段；
            3) 对话连续时不要拆开；
            4) 每段给一个小标题，4 到 8 个字，不要用「第一段」这种编号。

            输出 JSON：{"breaks":[在哪些句号之后断开],"titles":["各段小标题"]}
            breaks 里是句子编号（1 到 ${sentences.size - 1} 之间），最后一个 break 之后的句子属于最后一段。
            breaks 的数量必须比 titles 少一个。
        """.trimIndent()

        val raw = AiClient.chat(cfg, system, user)
        val obj = parseObject(raw)
        val breaksArr = obj.optJSONArray("breaks") ?: throw BadOutput("缺少 breaks")
        val titlesArr = obj.optJSONArray("titles") ?: JSONArray()

        val breaks = ArrayList<Int>()
        for (i in 0 until breaksArr.length()) breaks.add(breaksArr.optInt(i, -1))
        val sorted = breaks.filter { it in 1 until sentences.size }.distinct().sorted()
        if (sorted.isEmpty()) throw BadOutput("没有合法的断点")

        val bounds = sorted + sentences.size
        val units = ArrayList<SegUnit>()
        var from = 0
        bounds.forEachIndexed { i, b ->
            val text = joinWithParas(sentences.subList(from, b), paras.subList(from, b))
            val chars = TextMetrics.countReadableChars(text)
            if (chars !in 80..800) throw BadOutput("第 ${i + 1} 段字数 $chars 超出范围")
            val title = titlesArr.optString(i).trim().ifBlank { "第 ${i + 1} 段" }
            units.add(SegUnit(title, text))
            from = b
        }
        if (units.isEmpty()) throw BadOutput("切分为空")
        return units
    }

    /**
     * 兜住「16 个字一段」这种结果。
     *
     * 模型只给「在第几句之后断」，它完全可能在第 1 句就断——那一句可能只有十几个字。
     * 字数目标是我们定的，模型只是执行者，所以要在这里强制对齐：
     * 比目标一半还短的段，并进相邻段；并完仍不足就继续并。
     * 合并只在句子边界上发生，不会切坏句子。
     */
    fun rebalance(units: List<SegUnit>, target: Int): List<SegUnit> {
        if (units.size < 2) return units
        // 「目标字数」是下限，不是上限：孩子一次要读够量，结尾不能剩个 91 字的尾巴。
        val min = (target * 0.8f).toInt().coerceAtLeast(40)
        val hardMax = (target * 1.75f).toInt()
        val tiny = (target * 0.5f).toInt()
        val out = ArrayList<SegUnit>()
        for (u in units) {
            val last = out.lastOrNull()
            if (last != null) {
                val lc = TextMetrics.countReadableChars(last.text)
                val c = TextMetrics.countReadableChars(u.text)
                val merged = lc + c
                // 不足下限就并进邻段。并完超过「两倍目标」时，只有它确实很短（< 35% 目标）
                // 才强行合并 —— 宁可这一段长一点，也别留一个读不够的尾巴。
                if ((c < min || lc < min) && (merged <= hardMax || c < tiny)) {
                    out[out.size - 1] = SegUnit(
                        title = if (lc >= c) last.title else u.title,
                        text = last.text + u.text,
                    )
                    continue
                }
            }
            out.add(u)
        }
        // 末尾兜底：最后一段还是短，就往前并（哪怕超过 hardMax）
        while (out.size >= 2) {
            val lastC = TextMetrics.countReadableChars(out.last().text)
            if (lastC >= min) break
            val prev = out[out.size - 2]
            out[out.size - 2] = SegUnit(prev.title, prev.text + out.last().text)
            out.removeAt(out.size - 1)
        }
        return out
    }

    /** 规则切分：只在句末切，保证句子完整。 */
    fun ruleSplit(sentences: List<String>, target: Int = 250, paras: List<Int>? = null): List<SegUnit> {
        if (sentences.isEmpty()) return emptyList()
        val paraOf = paras ?: sentences.indices.map { 0 }
        val units = ArrayList<SegUnit>()
        val group = ArrayList<String>()
        val groupPara = ArrayList<Int>()
        var count = 0

        fun flush() {
            if (group.isEmpty()) return
            units.add(SegUnit("第 ${units.size + 1} 段", joinWithParas(group, groupPara)))
            group.clear()
            groupPara.clear()
            count = 0
        }

        sentences.forEachIndexed { i, s ->
            val c = TextMetrics.countReadableChars(s)
            if (count > 0 && count + c > target + 80) flush()
            group.add(s)
            groupPara.add(paraOf.getOrElse(i) { 0 })
            count += c
        }
        flush()
        return units
    }

    /** 拼句子，遇到段号变化就换行——书里怎么分段，切出来还是怎么分段。 */
    private fun joinWithParas(sentences: List<String>, paras: List<Int>): String {
        val sb = StringBuilder()
        var prev: Int? = null
        sentences.forEachIndexed { i, s ->
            val p = paras.getOrElse(i) { 0 }
            if (prev != null && p != prev) sb.append('\n')
            sb.append(s)
            prev = p
        }
        return sb.toString()
    }

    /**
     * 每 4 句断一个自然段。
     *
     * 切段只保证「句子完整」，不管段落；但阅读页要段落，否则 250 字挤成一块，
     * 行首不缩进、段间没空隙，看着就是一堵墙。这里按句数粗略分段，够用且不改变字数口径。
     */
    /**
     * 按语义分段。
     *
     * 只让模型决定「在第几句之后断开」，句子顺序和文字一个字都不许改，
     * 返回值再按句号拼回去，所以哪怕模型乱写也不会出现错字或漏字。
     * 段数或字数不合理时退回「每 4 句一段」。
     */
    suspend fun paragraphize(cfg: AiSettings.Config, text: String, sentences: List<String>): String {
        if (sentences.size <= 2) return joinParagraphs(sentences, sentences.size.coerceAtLeast(1))
        val numbered = sentences.mapIndexed { i, s -> "${i + 1}. ${s.trim()}" }.joinToString("\n")
        val system = "你是中文少儿读物的排版编辑。把下面按顺序编号的句子切成自然段。" +
            "规则：1 每段 1～5 句；2 对话换人、场景转换、话题转换要另起一段；" +
            "3 段落长短要有变化，不要机械地每 N 句一段；4 句子顺序与文字一个字都不能改，只能决定在哪里分段。"
        val user = "句子：\n$numbered\n\n只输出 JSON：{\"paragraphs\": [第1段含几句, 第2段含几句, ...]}"
        val raw = runCatching {
            AiClient.chat(cfg, system, user, maxTokens = 300, temperature = 0.3)
        }.getOrNull() ?: return joinParagraphs(sentences, 4)

        val groups = runCatching {
            JSONObject(raw).optJSONArray("paragraphs")
        }.getOrNull() ?: return joinParagraphs(sentences, 4)

        var idx = 0
        val paras = ArrayList<String>()
        for (i in 0 until groups.length()) {
            val n = groups.optInt(i, 0)
            if (n <= 0) continue
            val end = (idx + n).coerceAtMost(sentences.size)
            if (idx >= end) break
            paras.add(sentences.subList(idx, end).joinToString("") { it.trim() })
            idx = end
        }
        if (idx < sentences.size) {
            paras.add(sentences.subList(idx, sentences.size).joinToString("") { it.trim() })
        }
        return if (paras.size < 2) joinParagraphs(sentences, 4) else paras.joinToString("\n")
    }

    private fun joinParagraphs(list: List<String>, per: Int = 4): String {
        val sb = StringBuilder()
        list.forEachIndexed { i, s ->
            if (i > 0 && i % per == 0) sb.append('\n')
            sb.append(s)
        }
        return sb.toString()
    }

    fun ruleSplitFromText(text: String, target: Int = 250): List<SegUnit> =
        ruleSplit(SentenceSplitter.sentences(text), target)

    // ------------------------------------------------------------ 出题

    suspend fun quiz(cfg: AiSettings.Config, text: String, grade: Int = 3): List<Question> {
        val system = "你是小学语文阅读测试的出题老师，只出有唯一正确答案的题。只输出 JSON。"
        val user = """
            下面是给小学${grade}年级孩子读的一段文字：

            $text

            请出 5 道选择题，覆盖 5 种能力，顺序固定：
            1) 细节题（文中直接写了的事实）
            2) 细节题（第二处事实，不要和第 1 题重复考点）
            3) 推断题（文中没直说，但可以推出来）
            4) 词义题（挑文中一个词，问它在这个语境里的意思）
            5) 顺序题或主旨题

            要求：
            - 每题 4 个选项，只有 1 个正确，干扰项要像真的、不能明显荒谬；
            - 选项不要出现「以上都对」「以上都不对」；
            - 每题的 evidence 必须是从原文里**原样复制**的一句话（用来核对，不改一个字）；
            - 题干不超过 40 字，选项不超过 20 字。

            输出 JSON：
            {"questions":[{"type":"detail|inference|vocabulary|structure","stem":"题干","options":["A","B","C","D"],"answer":0,"evidence":"原文中的一句话","explain":"为什么，一两句话"}]}
            answer 是正确选项的下标 0-3。
        """.trimIndent()

        repeat(2) { attempt ->
            val raw = runCatching {
                AiClient.chat(cfg, system, user, temperature = if (attempt == 0) 0.3 else 0.1)
            }.getOrNull() ?: return emptyList()
            val list = parseQuestions(raw, text)
            if (list.size >= 3) return list
        }
        return emptyList()
    }

    private fun parseQuestions(raw: String, source: String): List<Question> {
        val obj = runCatching { parseObject(raw) }.getOrNull() ?: return emptyList()
        val arr = obj.optJSONArray("questions") ?: return emptyList()
        val flat = source.replace(Regex("\\s+"), "")
        val out = ArrayList<Question>()
        for (i in 0 until arr.length()) {
            val q = arr.optJSONObject(i) ?: continue
            val stem = q.optString("stem").trim()
            val opts = ArrayList<String>()
            val oa = q.optJSONArray("options") ?: continue
            for (k in 0 until oa.length()) opts.add(oa.optString(k).trim())
            val ans = q.optInt("answer", -1)
            val evidence = q.optString("evidence").trim()
            if (stem.length !in 4..60) continue
            if (opts.size != 4 || opts.any { it.isBlank() }) continue
            if (opts.toSet().size != 4) continue
            if (ans !in 0..3) continue
            // 证据必须真在原文里：这是挡幻觉的那道闸
            val ev = evidence.replace(Regex("\\s+"), "")
            if (ev.length < 6 || !flat.contains(ev)) continue
            val explain = q.optString("explain").trim().ifBlank { "答案见原文。" }
            out.add(Question(stem, opts, ans, explain))
        }
        return out
    }

    // ------------------------------------------------------------ 抽词

    suspend fun vocab(cfg: AiSettings.Config, text: String, grade: Int = 3): List<VocabItem> {
        val system = "你是小学语文老师，负责从课文中挑出生字词。只输出 JSON。"
        val user = """
            从下面这段文字里挑 8 个最值得${grade}年级孩子学的词（含成语），要求：
            - 每个词都在原文里原样出现；
            - 优先挑书面语、动词、形容词、四字词，不要挑人名地名；
            - 每个词给拼音（带声调）、一句孩子能懂的释义（不超过 20 字）、3 个干扰释义（要像真的）。

            文字：
            $text

            输出 JSON：
            {"words":[{"word":"词","pinyin":"cí yǔ","meaning":"正确释义","distractors":["干扰1","干扰2","干扰3"]}]}
        """.trimIndent()

        val raw = runCatching { AiClient.chat(cfg, system, user, temperature = 0.3) }.getOrNull()
            ?: return emptyList()
        val obj = runCatching { parseObject(raw) }.getOrNull() ?: return emptyList()
        val arr = obj.optJSONArray("words") ?: return emptyList()
        val out = ArrayList<VocabItem>()
        for (i in 0 until arr.length()) {
            val w = arr.optJSONObject(i) ?: continue
            val word = w.optString("word").trim()
            val pinyin = w.optString("pinyin").trim()
            val meaning = w.optString("meaning").trim()
            val ds = ArrayList<String>()
            val da = w.optJSONArray("distractors") ?: continue
            for (k in 0 until da.length()) ds.add(da.optString(k).trim())
            if (word.length !in 2..4) continue
            if (!text.contains(word)) continue
            if (meaning.isBlank()) continue
            if (ds.size < 3) continue
            val clean = ds.filter { it.isNotBlank() && it != meaning }.distinct().take(3)
            if (clean.size < 3) continue
            out.add(VocabItem(word, pinyin, meaning, clean))
        }
        return out.distinctBy { it.word }.take(8)
    }

    // ------------------------------------------------------------ 缓存

    private fun cacheFile(context: Context, bookId: String): File {
        val dir = File(context.filesDir, "ai")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "$bookId.json")
    }

    fun readCache(context: Context, bookId: String): JSONObject = runCatching {
        val f = cacheFile(context, bookId)
        if (f.exists()) JSONObject(f.readText()) else JSONObject()
    }.getOrDefault(JSONObject())

    fun writeCache(context: Context, bookId: String, data: JSONObject) {
        runCatching { cacheFile(context, bookId).writeText(data.toString()) }
    }

    // ------------------------------------------------------------ 工具

    private fun parseObject(raw: String): JSONObject {
        val cleaned = raw.trim()
            .removePrefix("```json").removePrefix("```").removeSuffix("```")
            .trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start < 0 || end <= start) throw BadOutput("返回里没有 JSON 对象")
        return JSONObject(cleaned.substring(start, end + 1))
    }
}
