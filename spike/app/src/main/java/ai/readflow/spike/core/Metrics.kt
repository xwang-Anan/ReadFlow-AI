package ai.readflow.spike.core

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Metric(val key: String, val value: String, val at: Long = System.currentTimeMillis())

/**
 * 极简的实测记录仓库：内存态 + SharedPreferences 持久化，可导出 Markdown。
 * 只服务于验证工程，不做任何业务抽象。
 */
object Metrics {
    private val _items = mutableStateListOf<Metric>()
    val items: List<Metric> get() = _items
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("spike_metrics", Context.MODE_PRIVATE)
        prefs = p
        _items.clear()
        val raw = p.getString("json", null) ?: return
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                _items.add(Metric(o.getString("k"), o.getString("v"), o.optLong("t")))
            }
        }
    }

    fun record(key: String, value: String) {
        val index = _items.indexOfFirst { it.key == key }
        if (index >= 0) {
            _items[index] = Metric(key, value)
        } else {
            _items.add(Metric(key, value))
        }
        persist()
    }

    fun clear() {
        _items.clear()
        persist()
    }

    private fun persist() {
        val p = prefs ?: return
        val arr = JSONArray()
        _items.forEach { arr.put(JSONObject().put("k", it.key).put("v", it.value).put("t", it.at)) }
        p.edit().putString("json", arr.toString()).apply()
    }

    fun toMarkdown(title: String): String {
        val sb = StringBuilder()
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        sb.append("# ").append(title).append("\n\n")
        sb.append("- 生成时间：").append(now).append("\n")
        sb.append("- 设备：").append(android.os.Build.MANUFACTURER).append(' ')
            .append(android.os.Build.MODEL).append(" / Android ")
            .append(android.os.Build.VERSION.RELEASE).append("\n\n")
        _items.forEach { sb.append("- **").append(it.key).append("**：").append(it.value).append("\n") }
        return sb.toString()
    }
}
