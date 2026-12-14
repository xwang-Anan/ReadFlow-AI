package ai.readflow.spike.library

import android.content.Context
import ai.readflow.spike.train.Question
import ai.readflow.spike.train.SampleArticles
import ai.readflow.spike.core.TextMetrics
import ai.readflow.spike.train.SentenceSplitter
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 书架的数据模型。
 *
 * 关键决定：**书不是 PDF，书是「单元」的集合**。
 * PDF 只是导入格式；进度、成绩、题目全部挂在 Unit 上。
 * 这样即使以后重新导入、重新去批注、改版心，孩子的进度也不会丢。
 */
data class BookUnit(
    val index: Int,
    val title: String,
    val text: String,
    val pageFrom: Int,
    val charCount: Int,
    val questions: List<Question> = emptyList(),
    val vocab: List<VocabItem> = emptyList(),
    /** 模型按语义分好段的版本，仅供阅读页排版用；为空时退回 text。 */
    val display: String = "",
    /** 属于第几章（chapters 的下标）。 */
    val chapter: Int = 0,
)

/** 一章：units[from, to)。from/to 是书内单元的全局下标。 */
data class Chapter(
    val title: String,
    val from: Int,
    val to: Int,
) {
    val count: Int get() = (to - from).coerceAtLeast(0)
}

/** 一个词的四选一：正确释义 + 3 个干扰释义。 */
data class VocabItem(
    val word: String,
    val pinyin: String,
    val meaning: String,
    val distractors: List<String>,
)

/** status: 0 未读 / 1 读完未测 / 2 已测 */
data class UnitScore(
    val index: Int,
    val status: Int,
    val speedCpm: Double,
    val correct: Int,
    val total: Int,
    val at: Long,
)

data class Book(
    val id: String,
    val title: String,
    val source: String,
    val coverPath: String?,
    val units: List<BookUnit>,
    val scores: Map<Int, UnitScore>,
    val addedAt: Long,
    val builtIn: Boolean = false,
    /** 每段读到第几个字符，用于书签续读。页码会变，字符位置不会。 */
    val positions: Map<Int, Int> = emptyMap(),
    /** 章节目录。老数据或没有目录的书为空，界面按「整本一章」显示。 */
    val chapters: List<Chapter> = emptyList(),
    /** 每次读多少字：导入时选，重新分段时沿用。 */
    val target: Int = 500,
) {
    val unitCount: Int get() = units.size

    val finishedCount: Int get() = scores.values.count { it.status == 2 }

    /** 下一个该读的单元：第一段「还没测」的；全测完就停在最后一段。 */
    val nextUnit: Int
        get() {
            val idx = units.indexOfFirst { scores[it.index]?.status != 2 }
            return if (idx >= 0) idx else (units.size - 1).coerceAtLeast(0)
        }

    val totalChars: Int get() = units.sumOf { it.charCount }

    val chapterCount: Int get() = chapters.size

    /** 某章范围内的单元。chapter 越界时退回全书。 */
    fun unitsIn(chapterIndex: Int): List<BookUnit> {
        val c = chapters.getOrNull(chapterIndex) ?: return units
        return units.subList(c.from.coerceIn(0, units.size), c.to.coerceIn(0, units.size))
    }

    fun finishedIn(chapterIndex: Int): Int =
        unitsIn(chapterIndex).count { scores[it.index]?.status == 2 }

    fun chapterOfUnit(unitIndex: Int): Int =
        chapters.indexOfFirst { unitIndex >= it.from && unitIndex < it.to }.let { if (it < 0) 0 else it }

    /** 该书第一段属于第几章（判断「整本一章」还是真目录）。 */
    val hasChapters: Boolean get() = chapters.size > 1

    fun resumeOffset(unitIndex: Int): Int = positions[unitIndex] ?: 0
}

object Library {

    private const val FILE = "library.json"

    fun builtIn(): Book {
        val units = SampleArticles.all.mapIndexed { i, a ->
            BookUnit(
                index = i,
                title = a.title,
                text = a.text,
                pageFrom = 0,
                charCount = TextMetrics.countReadableChars(a.text),
                questions = a.questions,
            )
        }
        return Book(
            id = "builtin-grade3",
            title = "三年级样例集",
            source = "内置",
            coverPath = null,
            units = units,
            scores = emptyMap(),
            addedAt = 0L,
            builtIn = true,
        )
    }

    /** 把一段纯文本做成一本「书」：PDF 选段、家长粘贴都能走这里。 */
    fun buildTextBook(title: String, text: String, unitTarget: Int = 250): Book {
        val parts = SentenceSplitter.split(text, unitTarget)
        val units = parts.mapIndexed { i, part ->
            BookUnit(
                index = i,
                title = "${i + 1}. " + part.take(12).replace("\n", " ") + "…",
                text = part,
                pageFrom = 0,
                charCount = TextMetrics.countReadableChars(part),
            )
        }
        return Book(
            id = "text-" + System.currentTimeMillis(),
            title = title,
            source = "PDF 选段",
            coverPath = null,
            units = units,
            scores = emptyMap(),
            addedAt = System.currentTimeMillis(),
        )
    }

    /** 从书架删掉一本书：连同它的封面文件一起清掉，内置书不允许删。 */
    fun remove(context: Context, bookId: String) {
        val all = load(context)
        val target = all.firstOrNull { it.id == bookId } ?: return
        if (target.builtIn) return
        target.coverPath?.let { p -> runCatching { File(p).delete() } }
        save(context, all.filterNot { it.id == bookId }.toMutableList())
    }

    /** 只更新某一段的排版文本，不动进度和成绩。 */
    fun saveUnitDisplay(context: Context, bookId: String, unitIndex: Int, display: String) {
        val all = load(context).toMutableList()
        val i = all.indexOfFirst { it.id == bookId }
        if (i < 0) return
        val units = all[i].units.toMutableList()
        if (unitIndex !in units.indices) return
        units[unitIndex] = units[unitIndex].copy(display = display)
        all[i] = all[i].copy(units = units)
        save(context, all)
    }

    private fun file(context: Context) = File(context.filesDir, FILE)

    fun load(context: Context): MutableList<Book> {
        val f = file(context)
        val books = ArrayList<Book>()
        // 内置书永远排队首，且进度从文件里恢复
        val stored = runCatching {
            if (f.exists()) JSONArray(f.readText()) else JSONArray()
        }.getOrDefault(JSONArray())

        val storedBooks = ArrayList<Book>()
        for (i in 0 until stored.length()) {
            runCatching { decode(stored.getJSONObject(i)) }.getOrNull()?.let { storedBooks.add(it) }
        }

        val builtIn = storedBooks.firstOrNull { it.builtIn } ?: builtIn()
        books.add(builtIn)
        books.addAll(storedBooks.filter { !it.builtIn })
        return books
    }

    fun save(context: Context, books: List<Book>) {
        val arr = JSONArray()
        books.forEach { arr.put(encode(it)) }
        runCatching { file(context).writeText(arr.toString()) }
    }

    fun upsert(context: Context, book: Book) {
        val all = load(context)
        val i = all.indexOfFirst { it.id == book.id }
        if (i >= 0) all[i] = book else all.add(book)
        save(context, all)
    }

    fun record(context: Context, bookId: String, score: UnitScore) {
        val all = load(context)
        val i = all.indexOfFirst { it.id == bookId }
        if (i < 0) return
        val book = all[i]
        val scores = book.scores.toMutableMap()
        val prev = scores[score.index]
        // 同一段重读：保留更高的速度与更高的正确数
        scores[score.index] = if (prev == null) score else UnitScore(
            index = score.index,
            status = maxOf(prev.status, score.status),
            speedCpm = maxOf(prev.speedCpm, score.speedCpm),
            correct = maxOf(prev.correct, score.correct),
            total = maxOf(prev.total, score.total),
            at = score.at,
        )
        all[i] = book.copy(scores = scores)
        save(context, all)
    }

    fun rename(book: Book, title: String) = book.copy(title = title)

    fun setPosition(context: Context, bookId: String, unitIndex: Int, offset: Int) {
        val all = load(context)
        val i = all.indexOfFirst { it.id == bookId }
        if (i < 0) return
        val book = all[i]
        all[i] = book.copy(positions = book.positions + (unitIndex to offset))
        save(context, all)
    }

    fun replaceUnits(
        context: Context,
        bookId: String,
        units: List<BookUnit>,
        chapters: List<Chapter>? = null,
    ) {
        val all = load(context)
        val i = all.indexOfFirst { it.id == bookId }
        if (i < 0) return
        // 段落下标全变了，旧的分数与阅读位置必须一起清掉，否则会错位。
        // chapters 传 null 表示「只更新单元内容，章节保持不动」——
        // 阅读时把题目写回单元会走这条路，之前默认空列表，把章节表整个抹掉了。
        all[i] = all[i].copy(
            units = units,
            chapters = chapters ?: all[i].chapters,
            scores = emptyMap(),
            positions = emptyMap(),
        )
        save(context, all)
    }

    // ---------------------------------------------------------------- JSON

    private fun encode(b: Book): JSONObject {
        val units = JSONArray()
        b.units.forEach { u ->
            val qs = JSONArray()
            u.questions.forEach { q ->
                qs.put(
                    JSONObject()
                        .put("stem", q.stem)
                        .put("options", JSONArray(q.options))
                        .put("answer", q.answer)
                        .put("explain", q.explain),
                )
            }
            val vs = JSONArray()
            u.vocab.forEach { v ->
                vs.put(
                    JSONObject()
                        .put("word", v.word)
                        .put("pinyin", v.pinyin)
                        .put("meaning", v.meaning)
                        .put("distractors", JSONArray(v.distractors)),
                )
            }
            units.put(
                JSONObject()
                    .put("index", u.index)
                    .put("title", u.title)
                    .put("text", u.text)
                    .put("pageFrom", u.pageFrom)
                    .put("charCount", u.charCount)
                    .put("questions", qs)
                    .put("vocab", vs)
                    .put("ch", u.chapter)
                    .put("d", u.display),
            )
        }
        val scores = JSONArray()
        b.scores.values.forEach { s ->
            scores.put(
                JSONObject()
                    .put("index", s.index)
                    .put("status", s.status)
                    .put("speed", s.speedCpm)
                    .put("correct", s.correct)
                    .put("total", s.total)
                    .put("at", s.at),
            )
        }
        val positions = JSONObject()
        val chapters = JSONArray()
        b.chapters.forEach { c ->
            chapters.put(JSONObject().put("t", c.title).put("f", c.from).put("to", c.to))
        }
        b.positions.forEach { (k, v) -> positions.put(k.toString(), v) }
        return JSONObject()
            .put("id", b.id)
            .put("title", b.title)
            .put("source", b.source)
            .put("cover", b.coverPath)
            .put("units", units)
            .put("scores", scores)
            .put("addedAt", b.addedAt)
            .put("builtIn", b.builtIn)
            .put("positions", positions)
            .put("chapters", chapters)
        .put("tg", b.target)
    }

    private fun decode(o: JSONObject): Book {
        val units = ArrayList<BookUnit>()
        val ua = o.optJSONArray("units") ?: JSONArray()
        for (i in 0 until ua.length()) {
            val u = ua.getJSONObject(i)
            val qs = ArrayList<Question>()
            val qa = u.optJSONArray("questions") ?: JSONArray()
            for (j in 0 until qa.length()) {
                val q = qa.getJSONObject(j)
                val opts = ArrayList<String>()
                val oa = q.optJSONArray("options") ?: JSONArray()
                for (k in 0 until oa.length()) opts.add(oa.getString(k))
                qs.add(Question(q.getString("stem"), opts, q.getInt("answer"), q.optString("explain")))
            }
            val vo = ArrayList<VocabItem>()
            val va = u.optJSONArray("vocab") ?: JSONArray()
            for (j in 0 until va.length()) {
                val v = va.getJSONObject(j)
                val ds = ArrayList<String>()
                val da = v.optJSONArray("distractors") ?: JSONArray()
                for (k in 0 until da.length()) ds.add(da.getString(k))
                vo.add(
                    VocabItem(
                        word = v.getString("word"),
                        pinyin = v.optString("pinyin"),
                        meaning = v.getString("meaning"),
                        distractors = ds,
                    ),
                )
            }
            units.add(
                BookUnit(
                    index = u.getInt("index"),
                    title = u.optString("title"),
                    text = u.getString("text"),
                    pageFrom = u.optInt("pageFrom"),
                    charCount = u.optInt("charCount"),
                    questions = qs,
                    vocab = vo,
                    display = u.optString("d", ""),
                    chapter = u.optInt("ch", 0),
                ),
            )
        }
        val scores = HashMap<Int, UnitScore>()
        val sa = o.optJSONArray("scores") ?: JSONArray()
        for (i in 0 until sa.length()) {
            val s = sa.getJSONObject(i)
            val score = UnitScore(
                index = s.getInt("index"),
                status = s.getInt("status"),
                speedCpm = s.getDouble("speed"),
                correct = s.getInt("correct"),
                total = s.getInt("total"),
                at = s.getLong("at"),
            )
            scores[score.index] = score
        }
        val chapters = ArrayList<Chapter>()
        o.optJSONArray("chapters")?.let { arr ->
            for (i in 0 until arr.length()) {
                val c = arr.getJSONObject(i)
                chapters.add(Chapter(c.getString("t"), c.getInt("f"), c.getInt("to")))
            }
        }
        return Book(
            id = o.getString("id"),
            title = o.getString("title"),
            source = o.optString("source"),
            coverPath = o.optString("cover").takeIf { it.isNotBlank() && it != "null" },
            units = units,
            scores = scores,
            addedAt = o.optLong("addedAt"),
            builtIn = o.optBoolean("builtIn"),
            chapters = chapters,
            target = o.optInt("tg", 500),
        )
    }

    /** 把整本书的正文切成单元：规则切句，不是 AI 切。 */
    fun unitsFromText(text: String): List<BookUnit> {
        val parts = SentenceSplitter.split(text, target = 300)
        return parts.mapIndexed { i, t ->
            BookUnit(
                index = i,
                title = "第 ${i + 1} 段",
                text = t,
                pageFrom = 0,
                charCount = TextMetrics.countReadableChars(t),
            )
        }
    }
}
