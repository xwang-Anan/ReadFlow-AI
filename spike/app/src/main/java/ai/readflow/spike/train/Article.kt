package ai.readflow.spike.train

/**
 * 一篇训练材料。
 *
 * 约束（来自产品定义）：
 * 1. 单篇 250 字左右，允许浮动，但**句子必须完整**——不能从半句话开始，也不能断在半句；
 * 2. 题目 3 道：一道细节、一道推断、一道词义，都只能靠读懂文章回答；
 * 3. 出处要留痕，家长看得见这段文字从哪来。
 */
data class Article(
    val id: String,
    val title: String,
    val text: String,
    val questions: List<Question>,
    val source: String = "内置样例",
)

data class Question(
    val stem: String,
    val options: List<String>,
    val answer: Int,
    val explain: String,
)

/**
 * 把长文本按**句子边界**切成 250 字左右的段落。
 *
 * 为什么不能按字数硬切：一段读完是半句话，孩子的理解会被打断，
 * 速度也算不准（读到半句就停，等于白读）。
 * 所以策略是：先切句，再贪心累加，超出目标就收尾；单句本身超长时保持原样。
 */
object SentenceSplitter {

    private const val TARGET = 250
    private const val MIN = 180
    private const val MAX = 340

    private val SENTENCE_END = charArrayOf('。', '！', '？', '…', '」', '』', '"', '”')

    /**
     * 把「被 PDF 换行折断的段落」接回去。
     *
     * 排版好的书，一段话在 PDF 里被拆成七八行；旧版分段会把每一行都当段落，
     * 于是读起来是一截一截的。这里按「上一行有没有收尾标点」判断这是不是硬换行：
     * 没结束、下一行也没缩进，就是把句子拆断的软换行，接回去。
     * 已经按段落分好的文本进来，结果不变。
     */
    fun unwrapLines(text: String): String {
        if (!text.contains('\n')) return text
        val raw = text.split('\n')
        val sb = StringBuilder()
        for (line in raw) {
            if (line.isBlank()) continue
            if (sb.isNotEmpty()) {
                val prev = sb[sb.length - 1]
                // 只有句末标点才算真的收尾；逗号、顿号、分号、冒号、右括号后面
                // 出现换行一定是 PDF 折行，不是段落结束。
                val prevEnds = prev in "。！？…!?」』\u201D\u0022"
                val startsNew = line.startsWith("「") || line.startsWith("\u201c") ||
                    line.startsWith("\u3000") || line.startsWith("  ")
                if (prevEnds || startsNew) sb.append('\n')
            }
            sb.append(line.trim())
        }
        return sb.toString()
    }

    fun sentences(text: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            sb.append(ch)
            if (ch in SENTENCE_END) {
                // 连续的收尾符号（。」）一并吞掉
                while (i + 1 < text.length && text[i + 1] in SENTENCE_END) {
                    i++
                    sb.append(text[i])
                }
                val s = sb.toString().trim()
                if (s.isNotEmpty()) out.add(s)
                sb.setLength(0)
            }
            i++
        }
        val rest = sb.toString().trim()
        if (rest.isNotEmpty()) out.add(rest)
        return out
    }

    /**
     * 保留源文本的段落边界：返回 (句子, 段号)。
     *
     * 为什么要保留：切段只能动「在哪里断开」，不能把书里原本的段落揉平。
     * 之前只传 List<String> 句子，段落信息在切片时就丢了，后面再按「每 4 句一段」
     * 人工补，等于用机械规则替换了书本身的编排——这就是阅读页「不成段落」的根源。
     */
    fun paragraphSentences(text: String): List<Pair<String, Int>> {
        val out = ArrayList<Pair<String, Int>>()
        var para = 0
        text.split('\n').forEach { block ->
            val trimmed = block.trim()
            if (trimmed.isNotEmpty()) {
                sentences(trimmed).forEach { out.add(it to para) }
                para++
            }
        }
        return out
    }

    /**
     * 没有段落信息时的兜底分段。
     *
     * 旧书（导入时还没保留段落）在库里存的是一整串文字，没有换行；
     * AI 分段不可用时也会走到这里。按句子攒到一定长度就断开，
     * 遇到对话另起一段——至少让阅读页「有段落」，而不是整块文字。
     */
    fun autoParagraph(text: String, maxChars: Int = 110): String {
        if (text.contains('\n')) return text
        val sents = sentences(text)
        if (sents.size <= 1) return text
        val sb = StringBuilder()
        var cur = 0
        var count = 0
        for (s in sents) {
            val dialogue = s.startsWith("「") || s.startsWith("\u201c") || s.startsWith("\"")
            if (count > 0 && (dialogue || cur + s.length > maxChars || count >= 4)) {
                sb.append('\n')
                cur = 0
                count = 0
            }
            sb.append(s)
            cur += s.length
            count++
        }
        return sb.toString()
    }

    /**
     * 段首缩进两个汉字。
     *
     * 用两个全角空格（U+3000）而不是 LeadingMarginSpan：span 在部分 ROM 的
     * StaticLayout 上不生效（实测两台机器都不缩），而全角空格是真实字符，
     * 排版、断行、两端对齐全都按普通字处理，任何设备都不会失效。
     */
    fun indentParagraphs(text: String): String {
        if (text.isEmpty()) return text
        return text.split('\n').joinToString("\n") { line ->
            val t = line.trim()
            if (t.isEmpty()) "" else "\u3000\u3000$t"
        }
    }

    /** 返回若干篇，每篇尽量接近 TARGET 字，且首尾都是完整句子。 */
    fun split(text: String, target: Int = TARGET): List<String> {
        val parts = sentences(text.replace(Regex("[ \\t\\u00A0]+"), " "))
        if (parts.isEmpty()) return emptyList()
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var count = 0
        for (s in parts) {
            val c = ai.readflow.spike.core.TextMetrics.countReadableChars(s)
            if (count > 0 && count + c > target + 40) {
                out.add(sb.toString().trim())
                sb.setLength(0)
                count = 0
            }
            sb.append(s)
            count += c
            if (count >= target && count <= MAX) {
                out.add(sb.toString().trim())
                sb.setLength(0)
                count = 0
            }
        }
        val tail = sb.toString().trim()
        if (tail.isNotEmpty()) {
            if (out.isNotEmpty() && ai.readflow.spike.core.TextMetrics.countReadableChars(tail) < MIN) {
                // 尾巴太短，并回上一段，避免出现「一句话的文章」
                out[out.size - 1] = out.last() + tail
            } else {
                out.add(tail)
            }
        }
        return out
    }
}
