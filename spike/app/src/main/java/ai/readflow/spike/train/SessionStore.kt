package ai.readflow.spike.train

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 训练记录。这一版只追加、不改写，存 SharedPreferences 里的 JSON 数组。
 *
 * 用文件而不是 Room 是刻意的：现在只有一种记录、几个字段，
 * 上 Room 只会让「先让孩子用起来」这件事变慢。等字段稳定了再迁。
 */
data class ReadingRecord(
    val at: Long,
    val bookId: String,
    val bookTitle: String,
    val unitIndex: Int,
    val unitTitle: String,
    val chapter: Int,
    val activeMs: Long,
    val charCount: Int,
    /** 词汇测试答对题数；-1 表示这一段没做词汇测试 */
    val vocabRight: Int,
    val vocabTotal: Int,
    /** 阅读理解答对题数；-1 表示没做 */
    val quizRight: Int,
    val quizTotal: Int,
) {
    val speedCpm: Double
        get() = if (activeMs <= 0L) 0.0 else charCount * 60_000.0 / activeMs

    val hasQuiz: Boolean
        get() = quizTotal > 0 && quizRight >= 0

    val quizRate: Double
        get() = if (quizTotal <= 0) -1.0 else quizRight * 1.0 / quizTotal

    /** 这一天的本地日期，用于按天聚合 */
    val day: java.time.LocalDate
        get() = java.time.Instant.ofEpochMilli(at)
            .atZone(java.time.ZoneId.systemDefault())
            .toLocalDate()
}

/**
 * 阅读记录。
 *
 * 只追加、不改写，存 SharedPreferences 里的 JSON 数组。
 * 一次「读完一段」就是一条，没做测试的也记（vocab/quiz 记 -1），
 * 因为「今天读了多少字」不该因为没做题而丢失。
 */
object SessionStore {

    private const val PREF = "readflow_train"
    private const val KEY = "sessions"

    fun all(context: Context): List<ReadingRecord> {
        val raw = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                ReadingRecord(
                    at = o.optLong("at", 0L),
                    bookId = o.optString("bookId", ""),
                    bookTitle = o.optString("bookTitle", ""),
                    unitIndex = o.optInt("unitIndex", -1),
                    unitTitle = o.optString("unitTitle", ""),
                    chapter = o.optInt("chapter", 0),
                    activeMs = o.optLong("activeMs", 0L),
                    charCount = o.optInt("charCount", 0),
                    vocabRight = o.optInt("vocabRight", -1),
                    vocabTotal = o.optInt("vocabTotal", 0),
                    quizRight = o.optInt("quizRight", -1),
                    quizTotal = o.optInt("quizTotal", 0),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun add(context: Context, r: ReadingRecord) {
        val list = all(context).toMutableList()
        // 同一天、同一段只保留最后一条：重做测试不该让「今天读了 2 段」变成 2 段
        list.removeAll { it.bookId == r.bookId && it.unitIndex == r.unitIndex && it.day == r.day }
        list.add(r)
        save(context, list)
    }

    private fun save(context: Context, list: List<ReadingRecord>) {
        val arr = JSONArray()
        list.takeLast(2000).forEach { r ->
            arr.put(
                JSONObject()
                    .put("at", r.at)
                    .put("bookId", r.bookId)
                    .put("bookTitle", r.bookTitle)
                    .put("unitIndex", r.unitIndex)
                    .put("unitTitle", r.unitTitle)
                    .put("chapter", r.chapter)
                    .put("activeMs", r.activeMs)
                    .put("charCount", r.charCount)
                    .put("vocabRight", r.vocabRight)
                    .put("vocabTotal", r.vocabTotal)
                    .put("quizRight", r.quizRight)
                    .put("quizTotal", r.quizTotal),
            )
        }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString(KEY, arr.toString())
            .apply()
    }

    /** 连续阅读天数：今天没读就从昨天开始算 */
    /** 清空全部阅读记录。书和生字本不在这里，不会被碰到。 */
    fun clear(context: Context) {
        save(context, emptyList())
    }

    fun streakDays(context: Context): Int {
        val days = all(context).map { it.day }.toSortedSet().toList()
        if (days.isEmpty()) return 0
        val today = java.time.LocalDate.now()
        val last = days.last()
        if (java.time.temporal.ChronoUnit.DAYS.between(last, today) > 1) return 0
        var streak = 1
        var i = days.size - 1
        while (i > 0 && java.time.temporal.ChronoUnit.DAYS.between(days[i - 1], days[i]) == 1L) {
            streak++
            i--
        }
        return streak
    }

    /** 最近 n 天，每天的阅读字数（下标 0 是 n-1 天前） */
    fun dailyChars(context: Context, n: Int = 7): List<Pair<java.time.LocalDate, Int>> {
        val today = java.time.LocalDate.now()
        val byDay = all(context).groupBy { it.day }.mapValues { e -> e.value.sumOf { it.charCount } }
        return (n - 1 downTo 0).map { back ->
            val d = today.minusDays(back.toLong())
            d to (byDay[d] ?: 0)
        }
    }
}
