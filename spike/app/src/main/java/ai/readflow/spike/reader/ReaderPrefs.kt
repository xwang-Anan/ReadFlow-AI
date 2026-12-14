package ai.readflow.spike.reader

import android.content.Context

/**
 * 阅读界面的个人偏好。
 *
 * 只存字号这一项，用最简单的 SharedPreferences —— 它不需要后台线程、
 * 也不会像 DataStore 那样引入协程与依赖。墨水屏上一次打开读一次就够。
 */
object ReaderPrefs {

    private const val FILE = "reader"
    private const val KEY_FONT = "fontSp"

    /** 默认 30sp：比早期的 26sp 大一档，孩子看得更省力。 */
    const val DEFAULT = 30
    const val MIN = 22
    const val MAX = 40

    /** 设置页里提供的几档，直接用字号数字当标签，家长一看就懂。 */
    val CHOICES = listOf(24, 28, 32, 36)

    fun fontSp(context: Context): Int =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getInt(KEY_FONT, DEFAULT)
            .coerceIn(MIN, MAX)

    fun setFontSp(context: Context, value: Int) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_FONT, value.coerceIn(MIN, MAX))
            .apply()
    }
}
