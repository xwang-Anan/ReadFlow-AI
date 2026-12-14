package ai.readflow.spike.train

/**
 * 从 PDF 页面「转成今天的阅读材料」的交接点。
 *
 * 为什么用全局对象而不是回调参数：PDF 页与分析面板在很深的位置，
 * 把文本一路透传会污染所有中间层。这里只放一个待消费的一次性槽位。
 */
object PendingArticle {

    private var text: String? = null
    private var title: String? = null

    fun set(body: String, source: String) {
        text = body
        title = source
    }

    /** 取一次就清空，避免「再读一篇」时又跳回同一段。 */
    fun take(): Pair<String, String>? {
        val t = text ?: return null
        val s = title ?: "PDF 选段"
        text = null
        title = null
        return t to s
    }
}
