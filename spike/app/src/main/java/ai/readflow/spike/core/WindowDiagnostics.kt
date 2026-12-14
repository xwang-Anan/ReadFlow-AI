package ai.readflow.spike.core

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.hardware.display.DisplayManager
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager

fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * 「应用窗口到底有多大」的诊断。
 *
 * 之所以需要它：在 Tab10C Pro 上出现过内容被挤到左下角、每页只剩 300 多字的情况，
 * 而真实屏幕是 2480×1860。这种差异只能来自「应用窗口 ≠ 屏幕」——
 * 要么是系统把应用放进了兼容小窗，要么是多窗口/分屏状态。
 */
object WindowDiagnostics {

    data class Report(
        val realWidthPx: Int,
        val realHeightPx: Int,
        val windowWidthPx: Int,
        val windowHeightPx: Int,
        val windowWidthDp: Int,
        val windowHeightDp: Int,
        val inMultiWindow: Boolean,
        val density: Float,
        val displayName: String,
    ) {
        val widthRatio: Float
            get() = if (realWidthPx == 0) 0f else windowWidthPx.toFloat() / realWidthPx

        val heightRatio: Float
            get() = if (realHeightPx == 0) 0f else windowHeightPx.toFloat() / realHeightPx

        val isFullScreen: Boolean get() = widthRatio > 0.92f && heightRatio > 0.92f

        val verdict: String
            get() = when {
                isFullScreen -> "窗口占满屏幕，正常"
                widthRatio < 0.6f || heightRatio < 0.6f ->
                    "应用窗口只有屏幕的 ${(widthRatio * 100).toInt()}% × ${(heightRatio * 100).toInt()}%，" +
                        "内容会被挤在一角——这是窗口问题，不是布局问题"
                else -> "应用窗口略小于屏幕（${(widthRatio * 100).toInt()}% × ${(heightRatio * 100).toInt()}%），可能是系统栏或多窗口"
            }
    }

    fun inspect(activity: Activity): Report {
        val wm = activity.getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val real = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(real)

        val windowWidth: Int
        val windowHeight: Int
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            windowWidth = bounds.width()
            windowHeight = bounds.height()
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getMetrics(metrics)
            windowWidth = metrics.widthPixels
            windowHeight = metrics.heightPixels
        }

        val density = activity.resources.displayMetrics.density
        val displayName = runCatching {
            val dm = activity.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            dm.displays.firstOrNull()?.name ?: "default"
        }.getOrDefault("default")

        return Report(
            realWidthPx = real.widthPixels,
            realHeightPx = real.heightPixels,
            windowWidthPx = windowWidth,
            windowHeightPx = windowHeight,
            windowWidthDp = (windowWidth / density).toInt(),
            windowHeightDp = (windowHeight / density).toInt(),
            inMultiWindow = activity.isInMultiWindowMode,
            density = density,
            displayName = displayName,
        )
    }
}
