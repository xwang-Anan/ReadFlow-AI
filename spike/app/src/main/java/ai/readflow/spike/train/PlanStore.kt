package ai.readflow.spike.train

import android.content.Context

/**
 * 家长定的训练计划。
 *
 * 这三个数不是摆设，各自都有明确的去处：
 * - `daysPerWeek` / `unitsPerDay`：家长概览里算「本周完成度」，书架顶部算「今天还差几段」。
 * - `charsPerUnit`：导入 PDF 时的默认单段字数（孩子那边仍可临时改）。
 *
 * 用 SharedPreferences 而不是塞进 Library：它是「家长的一次决定」，
 * 不是孩子读出来的数据，混在一起会让导出/清空数据时的手感很奇怪。
 */
data class TrainingPlan(
    val daysPerWeek: Int = 5,
    val unitsPerDay: Int = 2,
    val charsPerUnit: Int = 500,
)

object PlanStore {

    private const val FILE = "readflow_plan"
    private const val K_DAYS = "days_per_week"
    private const val K_UNITS = "units_per_day"
    private const val K_CHARS = "chars_per_unit"

    fun load(context: Context): TrainingPlan {
        val sp = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return TrainingPlan(
            daysPerWeek = sp.getInt(K_DAYS, 5).coerceIn(1, 7),
            unitsPerDay = sp.getInt(K_UNITS, 2).coerceIn(1, 6),
            charsPerUnit = sp.getInt(K_CHARS, 500).coerceIn(250, 1500),
        )
    }

    fun save(context: Context, plan: TrainingPlan) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putInt(K_DAYS, plan.daysPerWeek.coerceIn(1, 7))
            .putInt(K_UNITS, plan.unitsPerDay.coerceIn(1, 6))
            .putInt(K_CHARS, plan.charsPerUnit.coerceIn(250, 1500))
            .apply()
    }
}
