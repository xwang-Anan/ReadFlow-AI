package ai.readflow.spike.ui
import ai.readflow.spike.ai.AiErrors
import ai.readflow.spike.library.Book
import ai.readflow.spike.library.BookUnit
import ai.readflow.spike.library.Importer
import ai.readflow.spike.library.Library
import ai.readflow.spike.library.UnitScore
import ai.readflow.spike.train.PlanStore
import ai.readflow.spike.train.SessionStore
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch


private val INK = Rf.ink
private val PAPER = Rf.paper
private val MUTED = Rf.muted
private val BLUE = Rf.accent
private val CARD = Color(0xFFF3F6F9)
private val LINE_C = Color(0xFFE2DED4)

/**
 * 书架。唯一的入口是「继续读」，不是「选书」——
 * 孩子每天打开只应该看到一件事：今天从哪一段接着读。
 */
@Composable
fun ShelfScreen(
    onOpenBook: (Book) -> Unit,
    onVocab: () -> Unit,
    onParent: () -> Unit,
    onProgress: () -> Unit,
    onSettings: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var books by remember { mutableStateOf(Library.load(context)) }
    var importing by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<Book?>(null) }
    // 默认单段字数取家长在「计划」里定的值；导入时仍可临时改
    var target by remember { mutableIntStateOf(PlanStore.load(context).charsPerUnit) }
    var askTarget by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            importing = "准备中…"
            val name = displayName(context, uri) ?: "导入的书.pdf"
            val result = try {
                Importer.import(context, uri, name, target) { p ->
                    importing = p.message
                }
            } catch (t: Throwable) {
                Result.failure(t)
            } finally {
                importing = null
            }
            result.onSuccess { book ->
                Library.upsert(context, book)
                books = Library.load(context)
            }.onFailure { error = AiErrors.human(it) }
        }
    }

    Box(Modifier.fillMaxSize().background(PAPER)) {
        Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 18.dp)) {
            val todayUnits = SessionStore.all(context).count { it.day == java.time.LocalDate.now() }
            val plan = remember { PlanStore.load(context) }
            PageHeader(
                title = "书架",
                subtitle = "${books.size} 本 · 已读 ${books.sumOf { it.finishedCount }} 段 · 今日 $todayUnits/${plan.unitsPerDay} 段",
                actions = {
                    Button(
                        onClick = { askTarget = true },
                        colors = ButtonDefaults.buttonColors(containerColor = Rf.accent),
                    ) { Text("导入书籍", fontSize = 15.sp) }
                },
            )

            Spacer(Modifier.height(14.dp))
            TodayTaskCard(
                books = books,
                onOpen = onOpenBook,
            )
            Spacer(Modifier.height(16.dp))

            LazyVerticalGrid(
                modifier = Modifier.weight(1f),
                columns = GridCells.Adaptive(minSize = 170.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                items(books, key = { it.id }) { book ->
                    BookCard(book, onOpen = { onOpenBook(book) }, onDelete = { pendingDelete = book })
                }
            }

            // 工具入口放到底部：它们不是主路径，放在标题右边会把「导入书籍」挤成配角
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Rf.line))
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FooterLink("生字本", onVocab)
                FooterLink("成长", onProgress)
                FooterLink("家长", onParent)
                Spacer(Modifier.weight(1f))
                FooterLink("设置", onSettings)
            }
        }

        importing?.let { msg ->
            Box(
                Modifier.fillMaxSize().background(Color(0xF2FFFFFE)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(40.dp)) {
                    Text("正在导入", fontSize = 22.sp, color = INK)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        msg,
                        fontSize = 15.sp,
                        color = MUTED,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(16.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth(0.6f))
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "第一次导入要逐页提取文字，一本书大概 30 秒。只有这一次。",
                        fontSize = 13.sp,
                        color = MUTED,
                    )
                    TextButton(onClick = { importing = null }) {
                        Text("关闭", fontSize = 15.sp, color = MUTED)
                    }
                }
            }
        }

        if (askTarget) {
            AlertDialog(
                onDismissRequest = { askTarget = false },
                title = { Text("每次读多少字", fontSize = 22.sp) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("按这个字数切段。章不会被切开。", fontSize = 15.sp, color = MUTED)
                        listOf(500, 800, 1100, 1500).forEach { n ->
                            val picked = target == n
                            Card(
                                onClick = { target = n },
                                colors = CardDefaults.cardColors(
                                    containerColor = if (picked) Color(0xFF1B4D3E) else Color(0xFFF2F2EE),
                                ),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "$n 字",
                                        fontSize = 19.sp,
                                        color = if (picked) Color.White else INK,
                                    )
                                    Text(
                                        "约 ${(n / 180) + 1} 分钟",
                                        fontSize = 14.sp,
                                        color = if (picked) Color(0xFFD8E8DF) else MUTED,
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            askTarget = false
                            picker.launch(arrayOf("application/pdf"))
                        },
                    ) { Text("选文件", fontSize = 16.sp) }
                },
                dismissButton = {
                    TextButton(onClick = { askTarget = false }) { Text("取消", fontSize = 16.sp) }
                },
            )
        }

        LaunchedEffect(error) {
            if (error != null) {
                delay(10_000)
                error = null
            }
        }
        error?.let { msg ->
            Box(Modifier.fillMaxSize().background(Color(0xF2FFFFFE)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(40.dp)) {
                    Text("导入失败", fontSize = 22.sp, color = Color(0xFFA82A1E))
                    Spacer(Modifier.height(10.dp))
                    Text(
                        msg,
                        fontSize = 15.sp,
                        color = INK,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(20.dp))
                    Button(onClick = { error = null }) { Text("知道了") }
                }
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除这本书？", fontSize = 24.sp) },
            text = {
                Text(
                    "《${target.title}》的阅读进度和成绩会一起删除。\nPDF 原文件不会被删。",
                    fontSize = 18.sp,
                    lineHeight = 28.sp,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        Library.remove(context, target.id)
                        books = Library.load(context)
                        pendingDelete = null
                    },
                ) { Text("删除", fontSize = 18.sp, color = Color(0xFFA82A1E)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消", fontSize = 18.sp) }
            },
        )
    }
}

@Composable
private fun BookCard(book: Book, onOpen: () -> Unit, onDelete: () -> Unit) {
    val cover: ImageBitmap? = remember(book.coverPath) {
        book.coverPath?.let { p -> runCatching { File(p) }.getOrNull()?.takeIf { it.exists() }
            ?.let { android.graphics.BitmapFactory.decodeFile(it.absolutePath)?.asImageBitmap() } }
    }
    Column {
        Card(
            onClick = onOpen,
            shape = RoundedCornerShape(10.dp),
            colors = CardDefaults.cardColors(containerColor = CARD),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.72f)
                    .background(if (cover == null) Color(0xFFDCE6EF) else Color.White),
            ) {
                if (cover != null) {
                    Image(
                        bitmap = cover,
                        contentDescription = book.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Column(
                        Modifier.fillMaxSize().padding(16.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            book.title,
                            fontSize = 20.sp,
                            color = INK,
                            fontWeight = FontWeight.Medium,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text("${book.unitCount} 段", fontSize = 15.sp, color = MUTED)
                    }
                }
                if (book.finishedCount > 0) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .background(Color(0xE61E6B3A), RoundedCornerShape(20.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text("${book.finishedCount}/${book.unitCount}", fontSize = 11.sp, color = Color.White)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            book.title,
            fontSize = 16.sp,
            color = INK,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                progressLine(book),
                fontSize = 13.sp,
                color = MUTED,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            // 墨水屏上长按不稳，删除做成明确的小按钮
            TextButton(
                onClick = onDelete,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
            ) {
                Text("删除", fontSize = 14.sp, color = Color(0xFFA82A1E))
            }
        }
    }
}

private fun progressLine(book: Book): String {
    val next = book.nextUnit
    val done = book.finishedCount
    return when {
        done == 0 -> "还没开始 · 共 ${book.unitCount} 段"
        done >= book.unitCount -> "全部读完 · 共 ${book.unitCount} 段"
        else -> "读到第 ${next + 1} 段 / 共 ${book.unitCount} 段"
    }
}

/**
 * 一本书的目录。两层：
 *   第一层是「章」（没有目录的书会退化成一层直接列段落）；
 *   点进章之后才是段落列表。
 * 这样孩子读的是「这一章」，而不是「第 37 段」。
 */
@Composable
fun BookScreen(
    book: Book,
    chapterIdx: Int,
    onChapterIdx: (Int) -> Unit,
    onRead: (Int) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var askConfirm by remember { mutableStateOf(false) }
    val fresh = remember(book.id, refresh) {
        Library.load(context).firstOrNull { it.id == book.id } ?: book
    }
    val next = fresh.nextUnit
    val inChapter = chapterIdx in fresh.chapters.indices

    Column(Modifier.fillMaxSize().background(PAPER).padding(horizontal = 24.dp, vertical = 18.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(fresh.title, fontSize = 26.sp, color = INK, fontWeight = FontWeight.Medium)
                Text(
                    buildString {
                        if (fresh.hasChapters) append("${fresh.chapterCount} 章 · ")
                        append("${fresh.unitCount} 段 · 每段约 ${fresh.target} 字 · ")
                        append("已读完 ${fresh.finishedCount} 段")
                    },
                    fontSize = 14.sp,
                    color = MUTED,
                )
            }
            TextButton(onClick = { askConfirm = true }, enabled = !busy) {
                Text("重新分段", fontSize = 15.sp, color = BLUE)
            }
            TextButton(onClick = onBack) { Text("书架", fontSize = 15.sp, color = MUTED) }
        }

        Spacer(Modifier.height(14.dp))
        Button(
            onClick = { onRead(next) },
            modifier = Modifier.fillMaxWidth().height(58.dp),
            colors = ButtonDefaults.buttonColors(containerColor = BLUE),
        ) {
            Text(
                if (fresh.finishedCount >= fresh.unitCount) "再读一遍最后一段"
                else if (fresh.hasChapters) "继续读 · ${fresh.chapterOfUnit(next).let { if (it >= 0) "第 ${it + 1} 章 · " else "" }}第 ${next + 1} 段"
                else "继续读第 ${next + 1} 段",
                fontSize = 18.sp,
            )
        }

        if (note.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(note, fontSize = 14.sp, color = MUTED)
        }

        Spacer(Modifier.height(16.dp))

        if (inChapter) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { onChapterIdx(-1) }) {
                    Text("← 目录", fontSize = 16.sp, color = BLUE)
                }
                Text(
                    "第 ${chapterIdx + 1} 章 · ${fresh.chapters[chapterIdx].title}",
                    fontSize = 17.sp,
                    color = INK,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(8.dp))
            UnitList(fresh, fresh.unitsIn(chapterIdx), onRead)
        } else if (fresh.hasChapters) {
            ChapterList(fresh, onEnter = { onChapterIdx(it) }, onRead = onRead)
        } else {
            UnitList(fresh, fresh.units, onRead)
        }
    }

    if (askConfirm) {
        AlertDialog(
            onDismissRequest = { askConfirm = false },
            title = { Text("重新分段？", fontSize = 22.sp) },
            text = {
                Text(
                    "会重新读目录、重新切章切段，段落数量和位置都会变，\n" +
                        "这本书的阅读进度、成绩会一起清空。\n" +
                        "已经导入过的原文不受影响，不用重新选文件。",
                    fontSize = 16.sp,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        askConfirm = false
                        busy = true
                        note = "正在重新分段…"
                        val fullText = fresh.units.joinToString("\n") { it.text }
                        scope.launch {
                            runCatching {
                                Importer.resegment(context, fullText, fresh.target) { pr -> note = pr.message }
                            }.onSuccess { (units, chapters) ->
                                Library.replaceUnits(context, fresh.id, units, chapters)
                                onChapterIdx(-1)
                                refresh++
                                note = "已重新切成 ${units.size} 段"
                            }.onFailure {
                                note = "重新分段失败。" + AiErrors.human(it)
                            }
                            busy = false
                        }
                    },
                ) { Text("开始重新分段", fontSize = 16.sp) }
            },
            dismissButton = {
                TextButton(onClick = { askConfirm = false }) { Text("取消", fontSize = 16.sp) }
            },
        )
    }
}

@Composable
private fun ChapterList(book: Book, onEnter: (Int) -> Unit, onRead: (Int) -> Unit) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(book.chapters) { i, c ->
            val done = book.finishedIn(i)
            Card(
                onClick = { onEnter(i) },
                colors = CardDefaults.cardColors(
                    containerColor = if (done >= c.count && c.count > 0) Color(0xFFEDF6EF) else CARD,
                ),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 15.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${i + 1}",
                        fontSize = 17.sp,
                        color = MUTED,
                        modifier = Modifier.padding(end = 14.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(c.title, fontSize = 20.sp, color = INK)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            "${c.count} 段 · 已读 $done 段",
                            fontSize = 15.sp,
                            color = MUTED,
                        )
                    }
                    Text(if (done >= c.count && c.count > 0) "✓" else "›", fontSize = 20.sp, color = MUTED)
                }
            }
        }
    }
}

@Composable
private fun UnitList(book: Book, units: List<BookUnit>, onRead: (Int) -> Unit) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(units, key = { it.index }) { u ->
            val score = book.scores[u.index]
            val status = score?.status ?: 0
            Card(
                onClick = { onRead(u.index) },
                colors = CardDefaults.cardColors(
                    containerColor = when (status) {
                        2 -> Color(0xFFEDF6EF)
                        1 -> Color(0xFFFBF4E8)
                        else -> CARD
                    },
                ),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${u.index + 1}",
                        fontSize = 18.sp,
                        color = MUTED,
                        modifier = Modifier.padding(end = 12.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(u.title, fontSize = 19.sp, color = INK)
                            if (status == 2) {
                                Text(
                                    "✓",
                                    fontSize = 26.sp,
                                    color = Color(0xFF1E6B3A),
                                    modifier = Modifier.padding(start = 8.dp),
                                )
                            } else if (status == 1) {
                                Text(
                                    "·",
                                    fontSize = 28.sp,
                                    color = Color(0xFFB8860B),
                                    modifier = Modifier.padding(start = 8.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            buildString {
                                append("${u.charCount} 字")
                                if (u.questions.isNotEmpty()) append(" · ${u.questions.size} 题")
                                if (score != null && score.speedCpm > 0) {
                                    append(" · ")
                                    append(String.format(Locale.US, "%.0f", score.speedCpm))
                                    append(" 字/分")
                                }
                                if (score != null && score.total > 0) {
                                    append(" · 答对 ${score.correct}/${score.total}")
                                }
                            },
                            fontSize = 16.sp,
                            color = MUTED,
                        )
                    }
                }
            }
        }
    }
}

private fun displayName(context: android.content.Context, uri: Uri): String? =
    runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (i >= 0 && c.moveToFirst()) c.getString(i) else null
        }
    }.getOrNull()
/**
 * 今日任务。
 *
 * 计划书里这一页写的是「1 个主任务卡 + 2 个次任务 + 连续天数」，单屏无滚动。
 * 主任务只做一件事：把「上次读到哪儿」变成一次点击——孩子不该在书架里找书。
 * 没有读过的书时不显示，免得上架第一天就空着一个大框。
 */
@Composable
private fun TodayTaskCard(books: List<Book>, onOpen: (Book) -> Unit) {
    val context = LocalContext.current
    val records = remember(books) { SessionStore.all(context) }
    val plan = remember(books) { PlanStore.load(context) }
    val last = records.lastOrNull() ?: return
    val book = books.firstOrNull { it.id == last.bookId } ?: return
    val next = book.units.indexOfFirst { (book.scores[it.index]?.status ?: 0) < 2 }
    val index = if (next >= 0) next else 0
    val done = next < 0
    val todayUnits = records.count { it.day == java.time.LocalDate.now() }
    val streak = SessionStore.streakDays(context)

    Box(
        Modifier
            .fillMaxWidth()
            .background(Color.White, androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
            .border(1.dp, LINE_C, androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (done) "这本书读完了 · 换一本？" else "接着读：${book.title}",
                    fontSize = 19.sp,
                    color = INK,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    if (done) "挑一本新的，或者重读某一段"
                    else "第 ${index + 1} 段 · ${book.units.getOrNull(index)?.title ?: ""}",
                    fontSize = 14.sp,
                    color = MUTED,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "今日 $todayUnits/${plan.unitsPerDay} 段 · 连续 $streak 天",
                    fontSize = 14.sp,
                    color = if (todayUnits >= plan.unitsPerDay) GREEN_ISH else MUTED,
                )
            }
            if (!done) {
                Button(
                    onClick = { onOpen(book) },
                    colors = ButtonDefaults.buttonColors(containerColor = BLUE),
                ) { Text("继续读", fontSize = 16.sp) }
            }
        }
    }
}

private val GREEN_ISH = Color(0xFF2E7D32)
@Composable
private fun FooterLink(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text(text, fontSize = 15.sp, color = Rf.accent) }
}