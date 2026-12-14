package ai.readflow.spike.ai

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI

/**
 * 环境自检。
 *
 * 「连不上」有很多种原因：没权限、没网、DNS 挂了、端口被拦、Key 不对、路径不对。
 * 逐个试一遍并把每一步的结果写成人话，比让用户截一张「失败」有用得多。
 */
object AiSelfTest {

    private const val HOST_FALLBACK = "api.deepseek.com"

    suspend fun run(context: Context, cfg: AiSettings.Config): List<String> = withContext(Dispatchers.IO) {
        val lines = mutableListOf<String>()

        // 1) 联网权限
        val granted = context.checkSelfPermission(android.Manifest.permission.INTERNET) ==
            PackageManager.PERMISSION_GRANTED
        lines += if (granted) "① 联网权限：有" else "① 联网权限：**没有**（安装包缺 INTERNET 权限）"

        // 2) 网络状态
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        val internet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val wifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        lines += when {
            caps == null -> "② 网络：没有任何可用网络"
            !internet -> "② 网络：有连接但没有互联网能力"
            !validated -> "② 网络：连着（${if (wifi) "WiFi" else "移动网络"}），系统还没验证通外网"
            else -> "② 网络：正常（${if (wifi) "WiFi" else "移动网络"}）"
        }

        // 3) 域名解析
        val host = requestHost(cfg.baseUrl) ?: HOST_FALLBACK
        val addresses = runCatching { java.net.InetAddress.getAllByName(host) }.getOrNull()
        lines += if (addresses.isNullOrEmpty()) {
            "③ 域名解析：$host 解析失败（DNS 被拦或没网）"
        } else {
            "③ 域名解析：$host → ${addresses.first().hostAddress}"
        }

        // 4) 443 端口
        val t0 = System.currentTimeMillis()
        val portOpen = runCatching {
            Socket().use { it.connect(InetSocketAddress(host, 443), 8_000) }
        }.isSuccess
        val cost = System.currentTimeMillis() - t0
        lines += if (portOpen) {
            "④ 端口：$host:443 可连（${cost}ms）"
        } else {
            "④ 端口：$host:443 连不上（8 秒超时或被拦）"
        }

        // 5) 完整请求
        if (!cfg.configured) {
            lines += "⑤ 接口：还没填 Base URL / 模型名 / Key"
        } else {
            val r = runCatching {
                AiClient.chat(
                    cfg,
                    system = "只回复两个字：正常",
                    user = "连接测试",
                    maxTokens = 16,
                    jsonMode = false,
                )
            }
            lines += r.fold(
                onSuccess = { "⑤ 接口：正常，模型回复「${it.trim().take(20)}」" },
                onFailure = { "⑤ 接口：失败 · ${it.message}" },
            )
        }

        lines += "⑥ 实际请求：${AiClient.endpointFor(cfg.baseUrl)}"
        lines
    }

    private fun requestHost(base: String): String? {
        val raw = base.trim()
        val withScheme = if (raw.startsWith("http://") || raw.startsWith("https://")) raw else "https://$raw"
        return runCatching { URI(withScheme).host }.getOrNull()
    }
}
