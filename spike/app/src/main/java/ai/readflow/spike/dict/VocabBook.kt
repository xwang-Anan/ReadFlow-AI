package ai.readflow.spike.dict

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 生字本。
 *
 * 规则：查过的字自动记下来，同一个字只留一条，次数累加。
 * 记的东西刻意很少——字、拼音、一行释义、第一次在哪本书哪一段遇到的。
 * 以后要加的东西（按遗忘曲线复习、自动出题、导出）都从这里长出来，
 * 所以「出处」必须存：孩子复习时要能回到那句话。
 */
object VocabBook {

    data class Item(
        val word: String,
        val pinyin: String,
        val explain: String,
        val bookTitle: String = "",
        val unitIndex: Int = -1,
        val firstAt: Long = 0L,
        val count: Int = 1,
    )

    private fun file(context: Context) = File(context.filesDir, "vocab.json")

    fun all(context: Context): List<Item> = runCatching {
        val f = file(context)
        if (!f.exists()) return emptyList()
        val arr = JSONArray(f.readText())
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                add(
                    Item(
                        word = o.optString("w"),
                        pinyin = o.optString("p"),
                        explain = o.optString("e"),
                        bookTitle = o.optString("b"),
                        unitIndex = o.optInt("u", -1),
                        firstAt = o.optLong("t"),
                        count = o.optInt("c", 1),
                    ),
                )
            }
        }
    }.getOrDefault(emptyList())

    private fun save(context: Context, items: List<Item>) {
        val arr = JSONArray()
        items.forEach { it ->
            arr.put(
                JSONObject()
                    .put("w", it.word)
                    .put("p", it.pinyin)
                    .put("e", it.explain)
                    .put("b", it.bookTitle)
                    .put("u", it.unitIndex)
                    .put("t", it.firstAt)
                    .put("c", it.count),
            )
        }
        runCatching { file(context).writeText(arr.toString()) }
    }

    /** 记录一次查询；同一个字只累加次数，不改「出处」和第一次的时间。 */
    fun record(
        context: Context,
        entry: Dictionary.Entry,
        bookTitle: String,
        unitIndex: Int,
    ): Item {
        val items = all(context).toMutableList()
        val i = items.indexOfFirst { it.word == entry.word }
        val now = System.currentTimeMillis()
        val item = if (i >= 0) {
            items[i].copy(count = items[i].count + 1)
        } else {
            Item(
                word = entry.word,
                pinyin = entry.pinyin,
                explain = entry.explain,
                bookTitle = bookTitle,
                unitIndex = unitIndex,
                firstAt = now,
                count = 1,
            )
        }
        if (i >= 0) items[i] = item else items.add(0, item)
        save(context, items)
        return item
    }

    fun remove(context: Context, word: String) {
        save(context, all(context).filterNot { it.word == word })
    }

    fun has(context: Context, word: String): Boolean = all(context).any { it.word == word }
}
