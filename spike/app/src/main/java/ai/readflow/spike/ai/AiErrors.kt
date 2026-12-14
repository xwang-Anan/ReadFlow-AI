package ai.readflow.spike.ai

import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * 把网络异常翻译成一句人话。
 *
 * 原始异常长这样：「连不上 http://10.0.2.2:11434/chat/completions：
 * ConnectException Failed to connect to /10.0.2.2:11434」——
 * 一行放不下、看了也不知道该改什么。界面上只显示一句话，细节留给自检页。
 */
object AiErrors {

    const val LINE = "没连上模型。检查手机和电脑是否在同一个 WiFi，地址和端口是否写对。"

    /** 10.0.2.2 是安卓模拟器里指代「宿主机」的地址，真机上永远连不上。 */
    private const val EMULATOR_HOST = "10.0.2.2"

    fun human(t: Throwable, endpoint: String = ""): String {
        val raw = t.message.orEmpty()
        val hint = when {
            raw.contains(EMULATOR_HOST) || endpoint.contains(EMULATOR_HOST) ->
                "地址里的 10.0.2.2 只在模拟器里有效。真机要填电脑的局域网地址，比如 http://192.168.1.20:11434。"
            t is UnknownHostException -> "解析不到这个域名，检查地址有没有拼错。"
            t is SocketTimeoutException -> "连接超时，可能是网络不通，或者对方服务没启动。"
            t is ConnectException || raw.contains("Failed to connect") ->
                "目标端口没有服务在监听。如果连的是电脑上的 Ollama，先确认它已经启动并允许局域网访问。"
            raw.contains("没有联网权限") -> "App 缺少联网权限，请更新到最新版本。"
            else -> LINE
        }
        return hint
    }

    /** 给设置页/自检用的短句：保留端点和异常类型，方便排查。 */
    fun detail(t: Throwable, endpoint: String): String =
        "${human(t, endpoint)}\n\n端点：$endpoint\n${t.javaClass.simpleName}: ${t.message.orEmpty()}".trim()
}
