package ai.readflow.spike.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import ai.readflow.spike.library.Book

/** 应用里真实存在的页面。技术验证期的那些 Demo 已经全部下线。 */
enum class Screen { SHELF, BOOK, READER, VOCAB, PROGRESS, PARENT, SETTINGS }

@Composable
fun SpikeApp() {
    var screen by remember { mutableStateOf(Screen.SHELF) }
    var book by remember { mutableStateOf<Book?>(null) }
    var unitIndex by remember { mutableIntStateOf(0) }
    // 章节位置要留在这一层：读完整段回来还得落在原来那一章，否则等于每次都被踢回章目录
    var chapterIdx by remember { mutableIntStateOf(-1) }

    // 全局字号放大：整块界面统一 ×1.12，比逐个改字号可靠，也不会漏掉某个页面
    val base = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(density = base.density, fontScale = base.fontScale * 1.12f),
    ) {
        Surface(Modifier.fillMaxSize(), color = Rf.paper) {
            Box(Modifier.fillMaxSize()) {
                when (screen) {
                    Screen.SHELF -> ShelfScreen(
                        onOpenBook = { b ->
                            book = b
                            unitIndex = 0
                            chapterIdx = -1
                            screen = Screen.BOOK
                        },
                        onVocab = { screen = Screen.VOCAB },
                        onParent = { screen = Screen.PARENT },
                        onProgress = { screen = Screen.PROGRESS },
                        onSettings = { screen = Screen.SETTINGS },
                    )
                    Screen.BOOK -> {
                        val b = book
                        if (b == null) {
                            LaunchedEffect(Unit) { screen = Screen.SHELF }
                        } else {
                            BookScreen(
                                book = b,
                                chapterIdx = chapterIdx,
                                onChapterIdx = { chapterIdx = it },
                                onRead = { idx -> unitIndex = idx; screen = Screen.READER },
                                onBack = { screen = Screen.SHELF },
                            )
                        }
                    }
                    Screen.READER -> {
                        val b = book
                        if (b == null) {
                            LaunchedEffect(Unit) { screen = Screen.SHELF }
                        } else {
                            key(unitIndex) {
                                UnitReaderScreen(
                                    book = b,
                                    unitIndex = unitIndex,
                                    onProgress = { screen = Screen.PROGRESS },
                                    onAdvance = { next ->
                                        if (next >= 0 && next < b.units.size) unitIndex = next
                                        else screen = Screen.BOOK
                                    },
                                )
                            }
                        }
                    }
                    Screen.VOCAB -> VocabScreen(onBack = { screen = Screen.SHELF })
                    Screen.PROGRESS -> ProgressScreen(
                        onBack = { screen = if (book != null) Screen.BOOK else Screen.SHELF },
                    )
                    Screen.PARENT -> ParentScreen(onBack = { screen = Screen.SHELF })
                    Screen.SETTINGS -> SettingsScreen(onExit = { screen = Screen.SHELF })
                }
            }
        }
    }
}
