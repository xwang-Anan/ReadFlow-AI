package ai.readflow.spike.core

/**
 * 全工程唯一的一处字数口径。
 *
 * 只计「可读字符」：汉字（CJK 统一表意文字 + 扩展 A）、拉丁字母、数字。
 * 不计标点、空白、emoji、控制符、零宽字符。
 * 口径一旦上线就不许再改——历史数据的可比性全靠它。
 */
object TextMetrics {

    private val COUNTED = Regex(
        "[\\u4E00-\\u9FFF\\u3400-\\u4DBF]" +   // 汉字基本区 + 扩展 A
            "|[a-zA-Z]" +                      // 拉丁字母
            "|[0-9]",                          // 数字
    )

    fun countReadableChars(text: String): Int = COUNTED.findAll(text).count()

    fun countAllChars(text: String): Int = text.codePointCount(0, text.length)

    /** 阅读速度：字/分钟。activeMs 不含暂停时间。 */
    fun speedCpm(countedChars: Int, activeMs: Long): Double =
        if (activeMs <= 0L) 0.0 else countedChars * 60_000.0 / activeMs
}
