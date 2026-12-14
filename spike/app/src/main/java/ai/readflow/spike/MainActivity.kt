package ai.readflow.spike

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import ai.readflow.spike.core.Metrics
import ai.readflow.spike.ui.SpikeApp
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 记录上一次的崩溃，便于在没有 logcat 的情况下定位
        val crashFile = File(filesDir, "last_crash.txt")
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                crashFile.writeText(
                    "time=${System.currentTimeMillis()}\n" +
                        "thread=${thread.name}\n" +
                        throwable.stackTraceToString(),
                )
            }
            previousHandler?.uncaughtException(thread, throwable)
        }

        Metrics.init(this)
        if (crashFile.exists()) {
            runCatching {
                val text = crashFile.readText()
                Metrics.record("上次崩溃", text.take(1500).replace("\n", " | "))
            }
        }

        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Color(0xFF0B4F8A),
                    onPrimary = Color.White,
                    background = Color(0xFFFAFAF7),
                    surface = Color(0xFFFAFAF7),
                    onBackground = Color(0xFF1A1A1A),
                    onSurface = Color(0xFF1A1A1A),
                ),
            ) {
                Surface(color = Color(0xFFFAFAF7)) {
                    SpikeApp()
                }
            }
        }
    }
}
