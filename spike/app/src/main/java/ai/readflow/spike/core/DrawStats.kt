package ai.readflow.spike.core

/**
 * 绘制耗时统计。draw 发生在绘制线程，不能直接写 Compose 状态（会触发再次重组），
 * 所以这里用普通字段 + 监听器，由界面用定时器轮询刷新。
 */
class DrawStats {
    @Volatile
    var lastDrawMs: Double = 0.0
        private set

    @Volatile
    var drawCount: Int = 0
        private set

    private val listeners = mutableListOf<(Long) -> Unit>()

    fun record(durationMs: Double) {
        lastDrawMs = durationMs
        drawCount += 1
        val now = System.currentTimeMillis()
        val snapshot = synchronized(listeners) { listeners.toList() }
        snapshot.forEach { it(now) }
    }

    fun addListener(listener: (Long) -> Unit) {
        synchronized(listeners) { listeners.add(listener) }
    }

    fun removeListener(listener: (Long) -> Unit) {
        synchronized(listeners) { listeners.remove(listener) }
    }

    fun reset() {
        lastDrawMs = 0.0
        drawCount = 0
    }
}
