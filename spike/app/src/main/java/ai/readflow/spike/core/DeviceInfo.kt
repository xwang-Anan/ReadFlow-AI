package ai.readflow.spike.core

import android.content.Context
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager

data class InfoLine(val label: String, val value: String)

object DeviceInfo {

    fun lines(context: Context): List<InfoLine> {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        val widthDp = (metrics.widthPixels / metrics.density).toInt()
        val heightDp = (metrics.heightPixels / metrics.density).toInt()
        val refresh = runCatching {
            @Suppress("DEPRECATION")
            wm.defaultDisplay.refreshRate
        }.getOrDefault(0f)

        return listOf(
            InfoLine("厂商", Build.MANUFACTURER),
            InfoLine("型号", Build.MODEL),
            InfoLine("品牌", Build.BRAND),
            InfoLine("设备代号", Build.DEVICE),
            InfoLine("Android 版本", Build.VERSION.RELEASE),
            InfoLine("SDK", Build.VERSION.SDK_INT.toString()),
            InfoLine("物理分辨率", "${metrics.widthPixels} × ${metrics.heightPixels} px"),
            InfoLine("密度", "${metrics.densityDpi} dpi / ${String.format("%.2f", metrics.density)}x"),
            InfoLine("逻辑尺寸", "$widthDp × $heightDp dp"),
            InfoLine("刷新率", "${String.format("%.1f", refresh)} Hz"),
            InfoLine("Onyx 版本属性", SystemProps.get("ro.onyx.build.version").ifBlank { "（空）" }),
            InfoLine("Onyx 设备属性", SystemProps.get("ro.onyx.device").ifBlank { "（空）" }),
            InfoLine("产品名", SystemProps.get("ro.product.name")),
        )
    }
}

/** 通过反射读取 android.os.SystemProperties，用来判断是不是 Onyx 设备。 */
object SystemProps {
    fun get(key: String): String = runCatching {
        val cls = Class.forName("android.os.SystemProperties")
        val method = cls.getMethod("get", String::class.java)
        (method.invoke(null, key) as? String).orEmpty()
    }.getOrDefault("")
}
