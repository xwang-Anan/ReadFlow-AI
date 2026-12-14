package ai.readflow.spike.dict

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.File

/**
 * 离线字典。
 *
 * 数据来源两个，都是 MIT：
 *  - mapull/chinese-dictionary：词语 32 万条（含拼音）、成语 4.9 万条；
 *  - 汉字沿用 chinese-xinhua 的 1.48 万条字条（含部首、笔画）。
 *
 * 数据库放在 assets 里，第一次查词时拷到私有目录再用——assets 里的文件
 * 不能直接当 SQLite 打开（Android 只给只读的 AssetFileDescriptor）。
 */
object Dictionary {

    private const val ASSET = "cidian.db"
    private const val NAME = "cidian.db"

    /** 数据版本。换了 assets 里的库就加一，装过旧版的机器才会重新拷贝。 */
    private const val VERSION = 4
    private const val PREF = "readflow_dict"

    private var db: SQLiteDatabase? = null

    fun open(context: Context): SQLiteDatabase? {
        db?.let { if (it.isOpen) return it }
        val file = File(context.filesDir, NAME)
        val prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val installed = prefs.getInt("version", 0)
        if (!file.exists() || file.length() < 1024 || installed != VERSION) {
            runCatching {
                context.assets.open(ASSET).use { input ->
                    file.outputStream().use { out -> input.copyTo(out) }
                }
                prefs.edit().putInt("version", VERSION).apply()
            }
        }
        val opened = runCatching {
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
        }.getOrNull()
        db = opened
        return opened
    }

    data class Entry(
        val word: String,
        val pinyin: String,
        val explain: String,
        val radical: String = "",
        val strokes: String = "",
    ) {
        val isWord: Boolean get() = word.length > 1
    }

    /** 单字。 */
    fun char(context: Context, c: String): Entry? {
        val d = open(context) ?: return null
        return runCatching {
            d.rawQuery(
                "SELECT w, pinyin, explain, radical, strokes FROM chars WHERE w = ? LIMIT 1",
                arrayOf(c),
            ).use { cur ->
                if (!cur.moveToFirst()) return@runCatching null
                Entry(
                    word = cur.getString(0),
                    pinyin = cur.getString(1) ?: "",
                    explain = cur.getString(2) ?: "",
                    radical = cur.getString(3) ?: "",
                    strokes = cur.getString(4) ?: "",
                )
            }
        }.getOrNull()
    }

    /** 词语（新库自带拼音，直接用）。 */
    fun word(context: Context, w: String): Entry? {
        val d = open(context) ?: return null
        return runCatching {
            d.rawQuery(
                "SELECT w, pinyin, explain FROM words WHERE w = ? LIMIT 1",
                arrayOf(w),
            ).use { cur ->
                if (!cur.moveToFirst()) return@runCatching null
                Entry(
                    word = cur.getString(0),
                    pinyin = cur.getString(1) ?: "",
                    explain = cur.getString(2) ?: "",
                )
            }
        }.getOrNull()
    }

    /** 词语没有拼音时的兜底：用单字拼音拼出来。 */
    fun pinyinFor(context: Context, aWord: String): String {
        val parts = ArrayList<String>()
        for (ch in aWord) {
            if (!ch.isLetterOrDigit()) continue
            val e = char(context, ch.toString()) ?: return ""
            val py = e.pinyin.split(',', '/', '，').firstOrNull()?.trim().orEmpty()
            if (py.isEmpty()) return ""
            parts.add(py)
        }
        return parts.joinToString(" ")
    }

    private fun isCjk(ch: Char): Boolean = ch.code in 0x4E00..0x9FFF

    /**
     * 「书中这个词」：在正文里找含这个字的两字词，且词典收录。
     *
     * 这是查字面板下面那行例词。早先的做法是「以这个字开头的词按长度取前 8 个」，
     * 新库里有大量生僻、古籍、方言词，结果「果」后面排出来的是「果位 / 果侠 / 果勇」——
     * 又生僻又不是这本书里的词。改成从当前正文里找，既贴近阅读，也不会冒出怪词。
     */
    fun wordsInText(context: Context, text: String, term: String, limit: Int = 8): List<String> {
        if (term.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        val clean = text.replace("\n", "").replace("\u3000", "")
        var i = 0
        while (i + 1 < clean.length && out.size < limit) {
            val a = clean[i]
            val b = clean[i + 1]
            if (isCjk(a) && isCjk(b)) {
                val cand = "$a$b"
                if (cand.indexOf(term[0]) >= 0 && cand != term && word(context, cand) != null) {
                    out.add(cand)
                }
            }
            i++
        }
        // 只在正文里找。不去词典里捞「可能的词」——那会捞出「果位 / 果侠 / 张果 / 雨果」这种
        // 又生僻又不相干的东西，孩子看了只会更糊涂。正文里没有就不显示。
        return out.take(limit).toList()
    }

    /**
     * 含这个字的两字词，按释义长度倒序。
     * 释义长的通常是正常词条，短的往往是生僻字组合或只有词条名。
     */
    /**
     * 从 index 开始、能在词库里查到的最长词长（2..maxLen）。查不到返回 1（就当单字）。
     * 长按选词靠它：原来一按就整句选中，手柄跑到句子两头，根本没法微调。
     */
    fun longestWordAt(context: Context, text: String, index: Int, maxLen: Int = 4): Int {
        if (index < 0 || index >= text.length) return 1
        val db = open(context) ?: return 1
        val limit = minOf(maxLen, text.length - index)
        for (len in limit downTo 2) {
            val w = text.substring(index, index + len)
            if (w.any { !isCjk(it) }) continue
            db.rawQuery("SELECT 1 FROM words WHERE w = ? LIMIT 1", arrayOf(w)).use {
                if (it.moveToFirst()) return len
            }
        }
        return 1
    }

    fun wordsWithChar(context: Context, c: String, limit: Int = 6): List<String> {
        val d = open(context) ?: return emptyList()
        return runCatching {
            d.rawQuery(
                "SELECT w FROM words WHERE w LIKE ? AND length(w) = 2 " +
                    "ORDER BY length(trim(explain)) DESC LIMIT ?",
                arrayOf("%$c%", limit.toString()),
            ).use { cur ->
                val out = ArrayList<String>()
                while (cur.moveToNext()) out.add(cur.getString(0))
                out
            }
        }.getOrDefault(emptyList())
    }
}
