package ai.readflow.spike.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * 一个尽量小的 OpenAI 兼容客户端。
 *
 * 只做一件事：给 system + user 两段文字，拿回一段文字。
 * 不引入 OkHttp/Retrofit——这里只有 3 个固定调用点，多一个依赖不值得。
 */
object AiClient {

    class AiException(message: String) : IOException(message)

    suspend fun chat(
        cfg: AiSettings.Config,
        system: String,
        user: String,
        maxTokens: Int = 2600,
        temperature: Double = 0.2,
        jsonMode: Boolean = true,
    ): String = withContext(Dispatchers.IO) {
        if (!cfg.configured) throw AiException("还没有配置模型接口")

        val endpoint = endpointOf(cfg.baseUrl)
        val body = JSONObject()
            .put("model", cfg.model)
            .put("temperature", temperature)
            .put("max_tokens", maxTokens)
            .put(
                "messages",
                JSONArray()
                    .put(JSONObject().put("role", "system").put("content", system))
                    .put(JSONObject().put("role", "user").put("content", user)),
            )
        if (jsonMode) {
            // DeepSeek 与多数兼容端点都认这个；不认的会忽略
            body.put("response_format", JSONObject().put("type", "json_object"))
        }
        // DeepSeek 新模型默认开「思考模式」，出题这种结构化任务不需要，关掉省时省钱；
        // 其他厂商的兼容端点不认这个字段，所以只在 DeepSeek 域名下加。
        if (endpoint.contains("deepseek")) {
            body.put("thinking", JSONObject().put("type", "disabled"))
        }

        fun send(bodyText: String): Pair<Int, String> {
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 120_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Authorization", "Bearer ${cfg.key}")
                setRequestProperty("Accept", "application/json")
            }
            try {
                conn.outputStream.use { it.write(bodyText.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                return code to text
            } catch (e: SecurityException) {
                throw AiException("没有联网权限（$endpoint）：${e.javaClass.simpleName} ${e.message}")
            } catch (e: Exception) {
                throw AiException("连不上 $endpoint：${e.javaClass.simpleName} ${e.message ?: ""}")
            } finally {
                conn.disconnect()
            }
        }

        var (code, text) = send(body.toString())
        // 有的兼容端点不认 response_format / thinking，直接 400 打回来；摘掉再来一次。
        for (field in listOf("response_format", "thinking")) {
            if (code == 400 && text.contains(field) && body.has(field)) {
                body.remove(field)
                val again = send(body.toString())
                code = again.first
                text = again.second
            }
        }
        if (code !in 200..299) {
            val hint = when (code) {
                401, 403 -> "（Key 可能不对，或这个 Base URL 不接受该 Key）"
                400 -> "（模型名或参数不对。DeepSeek 现在用 deepseek-flash 或 deepseek-v4-pro；deepseek-chat 已下线）"
                404 -> "（路径不对：Base URL 填 https://api.deepseek.com，不要带 /chat/completions）"
                429 -> "（限流或额度用完）"
                else -> ""
            }
            throw AiException("接口返回 $code$hint：${text.take(600)}")
        }
        val content = runCatching {
            JSONObject(text)
                .getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content")
        }.getOrElse { throw AiException("看不懂的返回：${text.take(600)}") }
        content
    }

    /** 给设置页显示用：把用户填的 Base URL 解析成真正会请求的地址。 */
    fun endpointFor(base: String): String = endpointOf(base)

    /** 允许用户填 `https://api.deepseek.com`、`.../v1`、或整条 `.../chat/completions`。 */
    private fun endpointOf(base: String): String {
        // 用户很可能只填 api.deepseek.com（没有协议头），这里补上，否则 URL() 直接抛 MalformedURLException
        val raw = base.trim().trimEnd('/')
        val b = if (raw.startsWith("http://") || raw.startsWith("https://")) raw else "https://$raw"
        return when {
            b.endsWith("/chat/completions") -> b
            b.endsWith("/v1") -> "$b/chat/completions"
            else -> "$b/chat/completions"
        }
    }
}
