package ai.readflow.spike.core

import android.view.View
import java.lang.reflect.Modifier

/**
 * 探测设备上是否存在 Onyx 墨水屏 SDK，并尝试触发一次全屏刷新。
 *
 * 全部通过反射完成：验证工程不引入厂商依赖，先回答「能不能用」这个问题。
 * 如果这里能成功，正式工程再决定是否显式依赖 onyxsdk-device。
 */
object OnyxProbe {

    private val knownClasses = listOf(
        "com.onyx.android.sdk.api.device.epd.EpdController",
        "com.onyx.android.sdk.api.device.epd.UpdateOption",
        "com.onyx.android.sdk.api.device.Device",
    )

    val isPresent: Boolean
        get() = runCatching { Class.forName(knownClasses[0]) }.isSuccess

    fun report(): String {
        val sb = StringBuilder()
        knownClasses.forEach { name ->
            val cls = runCatching { Class.forName(name) }.getOrNull()
            if (cls == null) {
                sb.append("× ").append(name).append("（未找到）\n")
                return@forEach
            }
            sb.append("√ ").append(name).append('\n')
            val methods = cls.declaredMethods
                .filter {
                    it.name.contains("nvalidate", ignoreCase = true) ||
                        it.name.contains("refresh", ignoreCase = true) ||
                        it.name.contains("UpdateMode", ignoreCase = true)
                }
                .map { it.name }
                .distinct()
                .sorted()
            if (methods.isNotEmpty()) {
                sb.append("    方法：").append(methods.joinToString("、")).append('\n')
            }
            val fields = cls.declaredFields
                .filter { Modifier.isStatic(it.modifiers) }
                .map { it.name }
                .sorted()
            if (fields.isNotEmpty()) {
                sb.append("    常量：").append(fields.joinToString("、")).append('\n')
            }
        }
        return sb.toString().trimEnd()
    }

    /** 尝试调用 EpdController.invalidate(view, mode) 触发一次高质量全刷。 */
    fun tryFullRefresh(view: View): String {
        val cls = runCatching {
            Class.forName("com.onyx.android.sdk.api.device.epd.EpdController")
        }.getOrNull() ?: return "未找到 EpdController（设备可能未内置 Onyx SDK）"

        val optionValue = runCatching {
            val optionCls = Class.forName("com.onyx.android.sdk.api.device.epd.UpdateOption")
            val preferred = listOf("GC", "FULL", "FULL_UPDATE", "QUALITY", "DEFAULT", "ANIMATION_NONE")
            preferred.firstNotNullOfOrNull { name ->
                runCatching { optionCls.getField(name).get(null) }.getOrNull()
            } ?: optionCls.declaredFields.firstNotNullOfOrNull { field ->
                if (field.type == Int::class.javaPrimitiveType) {
                    runCatching { field.getInt(null) }.getOrNull()
                } else {
                    null
                }
            }
        }.getOrNull()

        val attempts = mutableListOf<String>()
        cls.declaredMethods
            .filter { it.name.equals("invalidate", ignoreCase = true) }
            .forEach { method ->
                val params = method.parameterTypes
                if (params.isEmpty() || params[0] != View::class.java) return@forEach
                val args = arrayOfNulls<Any?>(params.size)
                args[0] = view
                for (i in 1 until params.size) {
                    args[i] = if (params[i] == Int::class.javaPrimitiveType) {
                        optionValue ?: 0
                    } else if (params[i] == Boolean::class.javaPrimitiveType) {
                        true
                    } else {
                        null
                    }
                }
                val ok = runCatching {
                    method.isAccessible = true
                    method.invoke(null, *args)
                    true
                }.getOrDefault(false)
                attempts.add(
                    "invalidate(${params.joinToString(", ") { it.simpleName }}) → ${if (ok) "成功" else "失败"}"
                )
            }

        return when {
            attempts.isNotEmpty() -> attempts.joinToString("\n")
            optionValue == null -> "找到 EpdController，但取不到 UpdateOption 常量；未调用"
            else -> "找到 EpdController，但没有 invalidate(View, …) 方法；未调用"
        }
    }
}
