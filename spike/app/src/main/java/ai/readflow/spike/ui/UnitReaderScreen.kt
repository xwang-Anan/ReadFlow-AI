package ai.readflow.spike.ui
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import ai.readflow.spike.ai.AiSettings
import ai.readflow.spike.ai.AiStudio
import ai.readflow.spike.core.Metrics
import ai.readflow.spike.core.TextMetrics
import ai.readflow.spike.dict.Dictionary
import ai.readflow.spike.dict.VocabBook
import ai.readflow.spike.library.Book
import ai.readflow.spike.library.BookUnit
import ai.readflow.spike.library.Library
import ai.readflow.spike.train.Question
import ai.readflow.spike.train.ReadingRecord
import ai.readflow.spike.train.SessionStore
import ai.readflow.spike.train.SentenceSplitter
import ai.readflow.spike.library.UnitScore
import ai.readflow.spike.library.VocabItem
import ai.readflow.spike.reader.Paginator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private val R_INK = Rf.ink
private val R_PAPER = Rf.paper
private val R_MUTED = Rf.muted
private val R_BLUE = Rf.accent

/** 拖动选区上限。长按会先选整句，所以要比查词上限宽得多。 */
private const val MAX_SELECT = 40

/** 超过这个字数就查不到词了（词典里最长的词也没这么长）。 */
private const val MAX_WORD = 8
private val R_GREEN = Color(0xFF1E6B3A)
private val R_RED = Color(0xFFA82A1E)

private enum class Stage { HOME, READ, DATA, WORDS, QUIZ, REVIEW_WORDS, REVIEW_QUIZ }

/**
 * 一段的完整流程，照 Kids A-Z 的组织方式：
 *
 *   段落封面 →〔文章阅读 / 词汇测试 / 阅读理解〕三个入口
 *   读 → 阅读数据（用时、速度）→ 再选测试
 *   测 → 结果（正确率 + 逐题回顾）→ 可重做错题
 *
 * 计时只算「真正在读」的时间；切后台自动暂停。段落内的进度按字符位置存。
 */
@Composable
fun UnitReaderScreen(
    book: Book,
    unitIndex: Int,
    onAdvance: (Int) -> Unit,
    onProgress: () -> Unit = {},
) {
    val context = LocalContext.current
    var bookState by remember { mutableStateOf(book) }
    var stage by remember { mutableStateOf(Stage.HOME) }
    var activeMs by remember { mutableLongStateOf(0L) }
    var readDone by remember(unitIndex) { mutableStateOf(book.scores[unitIndex] != null) }
    var vocabPicked by remember { mutableStateOf<List<Int>>(emptyList()) }
    var quizPicked by remember { mutableStateOf<List<Int>>(emptyList()) }
    var prep by remember { mutableStateOf(Prep()) }

    val unit = bookState.units.getOrNull(unitIndex) ?: bookState.units.firstOrNull()
    if (unit == null) {
        LaunchedEffect(Unit) { onAdvance(-1) }
        return
    }

    var rich by remember(unit.index) { mutableStateOf(unit.display) }


    // 进入这一段时准备题目与词语；已有就跳过（懒生成 + 永久缓存）
    LaunchedEffect(book.id, unitIndex) {
        val cfg = AiSettings.load(context)
        if (unit.questions.isNotEmpty() && unit.vocab.isNotEmpty()) {
            prep = Prep(ready = true)
        } else if (!cfg.configured) {
            prep = Prep(ready = true, note = "没有配置模型接口，这一段没有题目。")
        } else {
            prep = Prep(ready = false, note = "正在为这一段准备词语和题目…")
            val quiz = if (unit.questions.isEmpty()) {
                withContext(Dispatchers.IO) { runCatching { AiStudio.quiz(cfg, unit.text) }.getOrDefault(emptyList()) }
            } else unit.questions
            val words = if (unit.vocab.isEmpty()) {
                withContext(Dispatchers.IO) { runCatching { AiStudio.vocab(cfg, unit.text) }.getOrDefault(emptyList()) }
            } else unit.vocab

            val units = bookState.units.toMutableList()
            units[unitIndex] = unit.copy(questions = quiz, vocab = words)
            bookState = bookState.copy(units = units)
            Library.replaceUnits(context, book.id, units)

            prep = Prep(
                ready = true,
                note = when {
                    quiz.isEmpty() && words.isEmpty() -> "没连上模型，这一段只记录阅读速度。到「模型接口」里测一下连接。"
                    quiz.isEmpty() -> "这一段只生成了词语题。"
                    words.isEmpty() -> "这一段只生成了理解题。"
                    else -> ""
                },
            )
        }

        // 排版：只有源文本完全没有段落（切段时没保住换行）才让模型补一遍。
        if (rich.isBlank() && cfg.configured && !unit.text.contains('\n')) {
            val para = withContext(Dispatchers.IO) {
                runCatching {
                    AiStudio.paragraphize(cfg, unit.text, SentenceSplitter.sentences(unit.text))
                }.getOrDefault("")
            }
            if (para.isNotBlank()) {
                rich = para
                Library.saveUnitDisplay(context, book.id, unit.index, para)
            }
        }
    }

    val words = remember(unit.vocab) {
        unit.vocab.map { w ->
            val opts = (w.distractors + w.meaning).shuffled(java.util.Random(w.word.hashCode().toLong()))
            TestItem(
                stem = w.word,
                hint = w.pinyin,
                options = opts,
                answer = opts.indexOf(w.meaning),
                explain = w.meaning,
            )
        }
    }
    val quiz = remember(unit.questions) {
        unit.questions.map { q -> TestItem(q.stem, "", q.options, q.answer, q.explain) }
    }

    // 每读完一段就落一条记录。没做测试的也记（-1），否则「今天读了多少」会漏。
    fun record(vocabPickedNow: List<Int>, quizPickedNow: List<Int>) {
        val vr = if (vocabPickedNow.isEmpty()) -1
        else vocabPickedNow.indices.count { vocabPickedNow[it] == words.getOrNull(it)?.answer }
        val qr = if (quizPickedNow.isEmpty()) -1
        else quizPickedNow.indices.count { quizPickedNow[it] == quiz.getOrNull(it)?.answer }
        SessionStore.add(
            context,
            ReadingRecord(
                at = System.currentTimeMillis(),
                bookId = book.id,
                bookTitle = bookState.title,
                unitIndex = unit.index,
                unitTitle = unit.title,
                chapter = unit.chapter,
                activeMs = activeMs,
                charCount = unit.charCount,
                vocabRight = vr,
                vocabTotal = if (vocabPickedNow.isEmpty()) 0 else words.size,
                quizRight = qr,
                quizTotal = if (quizPickedNow.isEmpty()) 0 else quiz.size,
            ),
        )
    }

    when (stage) {
        Stage.HOME -> HomeStage(
            unit = unit,
            book = bookState,
            unitIndex = unitIndex,
            prep = prep,
            readDone = readDone,
            onRead = { stage = Stage.READ },
            onWords = { stage = Stage.WORDS },
            onQuiz = { stage = Stage.QUIZ },
            onExit = { onAdvance(-1) },
        )

        Stage.READ -> ReadStage(
            unit = unit,
            rich = rich,
            autoStart = true,
            bookTitle = bookState.title,
            resumeOffset = bookState.resumeOffset(unitIndex),
            onProgress = { offset -> Library.setPosition(context, book.id, unitIndex, offset) },
            onFinish = { ms ->
                activeMs = ms
                readDone = true
                stage = Stage.DATA
            },
            onExit = { onAdvance(-1) },
        )

        Stage.DATA -> DataStage(
            unit = unit,
            activeMs = activeMs,
            onWords = { stage = Stage.WORDS },
            onQuiz = { stage = Stage.QUIZ },
            onHome = {
                record(vocabPicked, quizPicked)
                stage = Stage.HOME
            },
            onGrowth = onProgress,
        )

        Stage.WORDS -> TestStage(
            title = "词汇测试",
            items = words,
            initial = vocabPicked,
            onFinish = { picked ->
                vocabPicked = picked
                stage = Stage.REVIEW_WORDS
            },
            onExit = { stage = Stage.HOME },
        )

        Stage.QUIZ -> TestStage(
            title = "阅读理解",
            items = quiz,
            initial = quizPicked,
            onFinish = { picked ->
                quizPicked = picked
                val right = picked.indices.count { picked[it] == unit.questions[it].answer }
                val score = UnitScore(
                    index = unit.index,
                    status = 2,
                    speedCpm = TextMetrics.speedCpm(unit.charCount, activeMs),
                    correct = right,
                    total = unit.questions.size,
                    at = System.currentTimeMillis(),
                )
                Library.record(context, book.id, score)
                record(vocabPicked, picked)
                Metrics.record(
                    "阅读-最近一段",
                    "${bookState.title} ${unit.title} · ${String.format(Locale.US, "%.0f", score.speedCpm)} 字/分 · 理解 $right/${score.total}",
                )
                stage = Stage.REVIEW_QUIZ
            },
            onExit = { stage = Stage.HOME },
        )

        Stage.REVIEW_WORDS -> ReviewStage(
            title = "词汇测试结果",
            items = words,
            picked = vocabPicked,
            activeMs = activeMs,
            chars = unit.charCount,
            onRedo = { stage = Stage.WORDS },
            onBack = { stage = Stage.HOME },
            onNext = { stage = Stage.QUIZ },
            nextEnabled = quiz.isNotEmpty(),
            nextLabel = "接着做阅读理解",
            finalLabel = "回到段落",
        )

        Stage.REVIEW_QUIZ -> ReviewStage(
            title = "阅读理解结果",
            items = quiz,
            picked = quizPicked,
            activeMs = activeMs,
            chars = unit.charCount,
            onRedo = { stage = Stage.QUIZ },
            onBack = { stage = Stage.HOME },
            onNext = {
                val next = unitIndex + 1
                onAdvance(if (next < bookState.units.size) next else -1)
            },
            nextEnabled = true,
            nextLabel = if (unitIndex + 1 < bookState.units.size) "下一段" else "今天到这里",
            finalLabel = "回到段落",
        )
    }
}

private data class Prep(val ready: Boolean = false, val note: String = "")

private data class TestItem(
    val stem: String,
    val hint: String,
    val options: List<String>,
    val answer: Int,
    val explain: String,
)

// ------------------------------------------------------------------ 段落封面

@Composable
private fun HomeStage(
    unit: BookUnit,
    book: Book,
    unitIndex: Int,
    prep: Prep,
    readDone: Boolean,
    onRead: () -> Unit,
    onWords: () -> Unit,
    onQuiz: () -> Unit,
    onExit: () -> Unit,
) {
    val done = book.scores[unit.index]
    val hasWords = unit.vocab.isNotEmpty()
    val hasQuiz = unit.questions.isNotEmpty()

    Column(
        Modifier.fillMaxSize().background(R_PAPER).padding(horizontal = 36.dp, vertical = 26.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                buildString {
                    if (book.hasChapters) {
                        val ci = book.chapterOfUnit(unitIndex)
                        if (ci >= 0) append("第 ${ci + 1} 章 · ${book.chapters[ci].title} · ")
                    }
                    append("第 ${unitIndex + 1} 段 / 共 ${book.units.size} 段")
                },
                fontSize = 16.sp,
                color = R_MUTED,
            )
            TextButton(onClick = onExit) { Text("回到目录", fontSize = 16.sp, color = R_MUTED) }
        }
        Spacer(Modifier.height(18.dp))
        Text(unit.title, fontSize = 32.sp, color = R_INK, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(10.dp))
        Text(
            "${unit.charCount} 字 · 约 ${estimateMinutes(unit.charCount)} 分钟",
            fontSize = 16.sp,
            color = R_MUTED,
        )
        if (done != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                "上次：${String.format(Locale.US, "%.0f", done.speedCpm)} 字/分 · 理解 ${done.correct}/${done.total}",
                fontSize = 17.sp,
                color = R_MUTED,
            )
        }
        if (prep.note.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(prep.note, fontSize = 16.sp, color = R_MUTED)
        }

        Spacer(Modifier.height(30.dp))

        EntryButton("文章阅读", if (readDone) "已经读完，可以再读一遍" else "从上次停下的地方继续", true, onRead)
        Spacer(Modifier.height(14.dp))
        EntryButton(
            "词汇测试",
            when {
                !hasWords -> "这一段的词语题还没准备好"
                !readDone -> "先读完这一段再来"
                else -> "${unit.vocab.size} 个词，选出正确的意思"
            },
            hasWords && readDone && prep.ready,
            onWords,
        )
        Spacer(Modifier.height(14.dp))
        EntryButton(
            "阅读理解",
            when {
                !hasQuiz -> "这一段的题目还没准备好"
                !readDone -> "先读完这一段再来"
                else -> "${unit.questions.size} 道题，读完才能答对"
            },
            hasQuiz && readDone && prep.ready,
            onQuiz,
        )

        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                if (readDone) "已读完" else "还没读",
                fontSize = 16.sp,
                color = if (readDone) R_GREEN else R_MUTED,
            )
            Text("${book.finishedCount} / ${book.units.size} 段已完成", fontSize = 16.sp, color = R_MUTED)
        }
    }
}

@Composable
private fun EntryButton(title: String, note: String, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().height(84.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = R_BLUE,
            contentColor = Color(0xFFFFFFFF),
            disabledContainerColor = Color(0xFFE2E2DB),
            disabledContentColor = Color(0xFF8A8A84),
        ),
        shape = RoundedCornerShape(4.dp),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Text(title, fontSize = 24.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(3.dp))
            Text(note, fontSize = 15.sp)
        }
    }
}

private fun estimateMinutes(chars: Int): Int {
    val cpm = if (chars < 200) 120.0 else 180.0
    return ((chars / cpm) + 0.5).toInt().coerceAtLeast(1)
}

// ------------------------------------------------------------------ 阅读数据

@Composable
private fun DataStage(
    unit: BookUnit,
    activeMs: Long,
    onWords: () -> Unit,
    onQuiz: () -> Unit,
    onHome: () -> Unit,
    onGrowth: () -> Unit = {},
) {
    val speed = TextMetrics.speedCpm(unit.charCount, activeMs)
    Column(
        Modifier.fillMaxSize().background(R_PAPER).padding(horizontal = 36.dp, vertical = 30.dp),
    ) {
        Text("读完了", fontSize = 36.sp, color = R_GREEN, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        Text(unit.title, fontSize = 20.sp, color = R_MUTED)

        Spacer(Modifier.height(34.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            DataColumn("用时", fmt(activeMs))
            DataColumn("速度", "${String.format(Locale.US, "%.0f", speed)}", "字/分")
        }
        Spacer(Modifier.height(26.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            DataColumn("字数", "${unit.charCount}")
            DataColumn("生词", "${unit.vocab.size}", "个")
        }

        Spacer(Modifier.weight(1f))
        if (unit.vocab.isNotEmpty()) {
            Button(
                onClick = onWords,
                modifier = Modifier.fillMaxWidth().height(64.dp),
                colors = ButtonDefaults.buttonColors(containerColor = R_BLUE),
            ) { Text("做词汇测试（${unit.vocab.size} 题）", fontSize = 21.sp) }
            Spacer(Modifier.height(12.dp))
        }
        if (unit.questions.isNotEmpty()) {
            Button(
                onClick = onQuiz,
                modifier = Modifier.fillMaxWidth().height(64.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (unit.vocab.isEmpty()) R_BLUE else Color(0xFF3F3F3C),
                ),
            ) { Text("做阅读理解（${unit.questions.size} 题）", fontSize = 21.sp) }
            Spacer(Modifier.height(12.dp))
        }
        TextButton(onClick = onHome, modifier = Modifier.fillMaxWidth()) {
            Text("先不测试，回到段落", fontSize = 19.sp, color = R_MUTED)
        }
        TextButton(onClick = onGrowth, modifier = Modifier.fillMaxWidth()) {
            Text("看进步", fontSize = 17.sp, color = R_BLUE)
        }
    }
}

@Composable
private fun DataColumn(label: String, value: String, unit: String = "") {
    Column {
        Text(label, fontSize = 17.sp, color = R_MUTED)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, fontSize = 46.sp, color = R_INK, fontWeight = FontWeight.Medium)
            if (unit.isNotEmpty()) {
                Spacer(Modifier.width(4.dp))
                Text(unit, fontSize = 18.sp, color = R_MUTED, modifier = Modifier.padding(bottom = 8.dp))
            }
        }
    }
}

// ------------------------------------------------------------------ 阅读

@Composable
private fun ReadStage(
    unit: BookUnit,
    rich: String,
    autoStart: Boolean,
    bookTitle: String,
    resumeOffset: Int,
    onProgress: (Int) -> Unit,
    onFinish: (Long) -> Unit,
    onExit: () -> Unit,
) {
    val density = LocalDensity.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    // autoStart：上一页已经点过「开始阅读」，进来就计时，不要让人再点一次
    var started by remember { mutableStateOf(autoStart) }
    var running by remember { mutableStateOf(autoStart) }
    var pausedBySystem by remember { mutableStateOf(false) }
    val watch = remember { Watch() }

    // autoStart 时秒表必须真的走起来。
    // 之前只把 started/running 置成 true，watch.start() 还留在「开始阅读」按钮的回调里，
    // 于是进来不计时，读完永远是 0 秒——这是用户报的「没有计时」的根因。
    LaunchedEffect(Unit) {
        if (autoStart) {
            watch.start()
            running = true
        }
    }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_STOP || e == Lifecycle.Event.ON_PAUSE) {
                if (running) {
                    watch.pause()
                    running = false
                    pausedBySystem = true
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(R_PAPER)) {
        val padH = 30.dp
        val padV = 20.dp
        val barH = 66.dp
        val wPx = with(density) { (maxWidth - padH * 2).toPx() }.toInt().coerceAtLeast(1)
        val hPx = with(density) { (maxHeight - padV * 2 - barH - 26.dp).toPx() }.toInt().coerceAtLeast(1)
        val fontSp = remember { ai.readflow.spike.reader.ReaderPrefs.fontSp(context) }
        val textPx = with(density) { fontSp.sp.toPx() }
        val bodyText = remember(rich, unit.text) {
            SentenceSplitter.indentParagraphs(
                SentenceSplitter.autoParagraph(
                    SentenceSplitter.unwrapLines(rich.ifBlank { unit.text }),
                ),
            )
        }
        val paginator = remember(unit.index, wPx, hPx, textPx, bodyText) {
            Paginator(bodyText, wPx, hPx, textPx)
        }
        val pages = paginator.pageCount
        var lookup by remember { mutableStateOf<Dictionary.Entry?>(null) }
        var lookupWords by remember { mutableStateOf<List<String>>(emptyList()) }
        // 整句选中时不查「整句」这个词（词典里没有），改为列出句中的词
        var sentenceWords by remember { mutableStateOf<List<Triple<String, String, Int>>>(emptyList()) }
        var lookupBusy by remember { mutableStateOf(false) }
        var inVocab by remember { mutableStateOf(false) }
        var lookupInDict by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        var selFrom by remember { mutableIntStateOf(-1) }
        var selTo by remember { mutableIntStateOf(-1) }
        // 划词松手的那一次抬手会同时落到 tap 手势上，会把页翻掉。
        // 记一个时间戳，400ms 内的抬手不算翻页。
        var lastSelectAt by remember { mutableStateOf(0L) }
        var page by remember(paginator) {
            mutableIntStateOf(
                (0 until pages).lastOrNull { paginator.startChar(it) <= resumeOffset } ?: 0,
            )
        }

        // 首次查字要把 29MB 字典从 assets 拷到私有目录，放在进页面时就做掉，
        // 否则第一次长按会等好几秒，看起来像「没反应」。
        LaunchedEffect(Unit) {
            withContext(Dispatchers.IO) { runCatching { Dictionary.open(context) } }
        }

        // 面板要躲开手指：选中的字在屏幕下半 → 面板放顶部；在上半 → 放底部。
        // 用选区中点那一行的 top 换算成屏幕坐标，拖手柄时也会跟着变。
        val padVPx = with(density) { padV.toPx() }
        val headPx = with(density) { 26.dp.toPx() }
        val halfScreen = with(density) { maxHeight.toPx() } * 0.5f
        val selAnchor = remember(page, selFrom, selTo, paginator, padVPx, headPx) {
            val a = minOf(selFrom, selTo)
            val b = maxOf(selFrom, selTo)
            if (a < 0 || b < 0) {
                null
            } else {
                val r = paginator.rectOf(page, (a + b) / 2)
                if (r == null) null
                else (r.top - paginator.topOf(page) + padVPx + headPx) to r.centerX()
            }
        }
        val selMidY = selAnchor?.first ?: -1f
        val selCenterX = selAnchor?.second ?: -1f
        val panelAtTop = selMidY >= 0f && selMidY > halfScreen
        val screenHeightDp = LocalConfiguration.current.screenHeightDp
        // 弹窗最多占屏幕 40%，超出的部分在里面滚动，正文永远露得出来
        val maxPanelHeight = (screenHeightDp * 0.40f).dp

        LaunchedEffect(page) {
            onProgress(paginator.startChar(page))
            selFrom = -1
            selTo = -1
            lookup = null
        }
        // 松手后按选区查：一个字查字，多个字查词（查不到就提示缩小范围）。
        // 词语拼音是单字拼音拼出来的，界面标「拼读」，免得被当成词典标注的读音。
        val lookupRange: (Int, Int) -> Unit = { a, b ->
            val from = a.coerceIn(0, (bodyText.length - 1).coerceAtLeast(0))
            val to = (b + 1).coerceIn(from + 1, bodyText.length)
            val raw = bodyText.substring(from, to).replace("\n", "").replace("\u3000", "").trim()
            if (raw.isEmpty()) {
                lookup = null
            } else {
                lookupBusy = true
                lookup = null
                sentenceWords = emptyList()
                scope.launch {
                    if (raw.length > MAX_WORD) {
                        // 长按选了整句：把句子里的词找出来，每个词给一句释义
                        val found = withContext(Dispatchers.IO) {
                            val seen = LinkedHashSet<String>()
                            var i = 0
                            while (i + 1 < raw.length && seen.size < 6) {
                                val cand = raw.substring(i, i + 2)
                                if (Dictionary.word(context, cand) != null) seen.add(cand)
                                i++
                            }
                            // 找出每个词在句中的起点，点一下就能查它
                            seen.mapNotNull { w ->
                                val at = raw.indexOf(w)
                                if (at < 0) null
                                else Triple(w, Dictionary.word(context, w)?.explain ?: "", from + at)
                            }
                        }
                        sentenceWords = found
                        lookupBusy = false
                        return@launch
                    }
                    if (raw.length == 1) {
                        val entry = withContext(Dispatchers.IO) { Dictionary.char(context, raw) }
                        val words = withContext(Dispatchers.IO) {
                            Dictionary.wordsInText(context, bodyText, raw, 8)
                        }
                        // 不自动收录：查是查，记是记，由用户自己决定
                        lookupInDict = entry != null
                        inVocab = withContext(Dispatchers.IO) {
                            VocabBook.has(context, raw)
                        }
                        lookupWords = words
                        lookup = entry ?: Dictionary.Entry(
                            word = raw,
                            pinyin = "",
                            explain = "字典里没有收录这个字。",
                        )
                    } else {
                        val entry = withContext(Dispatchers.IO) { Dictionary.word(context, raw) }
                        // 新库自带拼音；老库没有时再按单字拼（界面标「拼读」）
                        val py = entry?.pinyin?.takeIf { it.isNotBlank() }
                            ?: withContext(Dispatchers.IO) { Dictionary.pinyinFor(context, raw) }
                        val words = withContext(Dispatchers.IO) {
                            Dictionary.wordsInText(context, bodyText, raw.take(1), 6)
                        }
                        lookupInDict = entry != null
                        inVocab = false
                        lookupWords = words.filter { it != raw }
                        lookup = entry?.copy(pinyin = py) ?: Dictionary.Entry(
                            word = raw,
                            pinyin = py,
                            explain = "词典里没有收录「" + raw + "」这个词。请只拖过一到四个字再松手：「连续长按拖动」可以调整范围。",
                        )
                    }
                    lookupBusy = false
                }
            }
        }



        Box(Modifier.fillMaxSize().padding(top = 8.dp)) {
            Canvas(Modifier.fillMaxSize()) {

                val top = paginator.topOf(page).toFloat()
                translate(left = padH.toPx(), top = padV.toPx() - top) {
                    clipRect(left = 0f, top = top, right = wPx.toFloat(), bottom = top + hPx) {
                        if (selFrom >= 0 && selTo >= 0) {
                            val a = minOf(selFrom, selTo)
                            val b = maxOf(selFrom, selTo)
                            // 底色先铺，文字压在上面；比原来的浅蓝重得多——墨水屏上浅色等于看不见
                            paginator.selectionRects(page, a, b + 1).forEach { r ->
                                drawRect(
                                    color = Color(0xFF9FC4E4),
                                    topLeft = Offset(r.left, r.top),
                                    size = Size(r.width(), r.height()),
                                )
                            }
                        }
                        paginator.drawLines(drawContext.canvas.nativeCanvas, page)
                        if (selFrom >= 0 && selTo >= 0) {
                            val a = minOf(selFrom, selTo)
                            val b = maxOf(selFrom, selTo)
                            // 首尾手柄：一上一下两个实心圆 + 贯穿竖线，压在最上层
                            val handleColor = Rf.accent
                            val radius = 7.dp.toPx()
                            val gap = 3.dp.toPx()
                            val stem = 3.dp.toPx()
                            fun drawHandle(x: Float, r: android.graphics.RectF) {
                                val top = r.top - gap - radius
                                val bottom = r.bottom + gap + radius
                                drawLine(
                                    color = handleColor,
                                    start = Offset(x, top),
                                    end = Offset(x, bottom),
                                    strokeWidth = stem,
                                )
                                drawCircle(handleColor, radius, Offset(x, top))
                                drawCircle(handleColor, radius, Offset(x, bottom))
                            }
                            paginator.rectOf(page, a)?.let { drawHandle(it.left + stem / 2f, it) }
                            paginator.rectOf(page, b)?.let { drawHandle(it.right - stem / 2f, it) }
                        }
                    }
                }

            }
        }

        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(pages, page, started) {
                    detectTapGestures(
                        onTap = { offset ->
                            if (!started) return@detectTapGestures
                            if (System.currentTimeMillis() - lastSelectAt < 400L) {
                                return@detectTapGestures
                            }
                            // 选区还留着时，点一下先收起选区（不翻页）
                            if (selFrom >= 0 || lookup != null) {
                                selFrom = -1
                                selTo = -1
                                lookup = null
                                return@detectTapGestures
                            }
                            val w = size.width
                            when {
                                offset.x < w / 3f -> if (page > 0) page--
                                offset.x > w * 2f / 3f -> if (page < pages - 1) page++
                            }
                        },
                    )
                }
                .pointerInput(bodyText, page, started) {
                    val padHPx = padH.toPx()
                    val padVPx = padV.toPx()
                    val headPx = 26.dp.toPx()
                    detectDragGesturesAfterLongPress(
                        onDragStart = { offset ->
                            if (!started) return@detectDragGesturesAfterLongPress
                            val xt = offset.x - padHPx
                            val yt = offset.y - headPx - padVPx + paginator.topOf(page)
                            // 手指压在手柄附近时让路，否则按住手柄会先被当成整句长按
                            if (selFrom >= 0 && selTo >= 0) {
                                val a0 = minOf(selFrom, selTo)
                                val b0 = maxOf(selFrom, selTo)
                                val gx = 64.dp.toPx()
                                val gy = paginator.lineHeight() * 1.6f
                                val r0 = paginator.rectOf(page, a0)
                                val r1 = paginator.rectOf(page, b0)
                                val onStart = r0 != null &&
                                    kotlin.math.abs(xt - r0.left) < gx &&
                                    yt > r0.top - gy && yt < r0.bottom + gy
                                val onEnd = r1 != null &&
                                    kotlin.math.abs(xt - r1.right) < gx &&
                                    yt > r1.top - gy && yt < r1.bottom + gy
                                if (onStart || onEnd) return@detectDragGesturesAfterLongPress
                            }
                            val idx = paginator.charAt(page, xt, yt)
                            if (idx < 0 || idx >= bodyText.length) {
                                selFrom = -1
                                selTo = -1
                            } else {
                                // 长按只选手指下面这个词（最多 4 字），不再整句选中
                                val len = Dictionary.longestWordAt(context, bodyText, idx)
                                selFrom = idx
                                selTo = (idx + len - 1).coerceAtMost(bodyText.length - 1)
                            }
                            lookup = null
                            sentenceWords = emptyList()
                        },
                        onDrag = { change, _ ->
                            if (selFrom < 0) return@detectDragGesturesAfterLongPress
                            val idx = paginator.charAt(
                                page,
                                change.position.x - padHPx,
                                change.position.y - headPx - padVPx + paginator.topOf(page),
                            )
                            if (idx >= 0 && idx < bodyText.length) {
                                val anchorIdx = selFrom
                                selTo = when {
                                    idx - anchorIdx >= MAX_SELECT -> anchorIdx + MAX_SELECT - 1
                                    anchorIdx - idx >= MAX_SELECT -> anchorIdx - MAX_SELECT + 1
                                    else -> idx
                                }.coerceIn(0, bodyText.length - 1)
                            }
                        },
                        onDragEnd = {
                            // 关键：松手后不清选区，让它像手机那样停住
                            val from = selFrom
                            val to = selTo
                            if (from >= 0 && to >= 0) {
                                lastSelectAt = System.currentTimeMillis()
                                lookupRange(minOf(from, to), maxOf(from, to))
                            }
                        },
                        onDragCancel = { },
                    )
                }
        )

        // 手柄拖动层压在所有手势层之上。
        // 之前把「抓手柄」和「点击 / 长按」放进同一批 pointerInput，事件总是先被
        // 点击和长按吃掉，所以按住手柄再拖完全没有反应。
        if (selFrom >= 0 && selTo >= 0) {
            val a0 = minOf(selFrom, selTo)
            val b0 = maxOf(selFrom, selTo)
            val topPx = paginator.topOf(page).toFloat()
            val r0 = paginator.rectOf(page, a0)
            val r1 = paginator.rectOf(page, b0)
            val density = androidx.compose.ui.platform.LocalDensity.current
            val padHPx = with(density) { padH.toPx() }
            val padVPx = with(density) { padV.toPx() }
            val headPx = with(density) { 26.dp.toPx() }
            val stemPx = with(density) { 1.5.dp.toPx() }
            fun textX(sx: Float) = sx - padHPx
            fun textY(sy: Float) = sy - headPx - padVPx + topPx
            if (r0 != null) {
                HandleDragTarget(
                    cx = padHPx + r0.left + stemPx,
                    cy = headPx + padVPx - topPx + (r0.top + r0.bottom) / 2f,
                    sizeDp = 72.dp,
                    onDragTo = { sx, sy ->
                        val line = paginator.lineIndexAt(page, textY(sy))
                        val idx = paginator.charInLine(line, textX(sx))
                        if (idx >= 0 && idx < bodyText.length) {
                            selFrom = minOf(idx, selTo)
                        }
                    },
                    onRelease = {
                        lastSelectAt = System.currentTimeMillis()
                        val f = minOf(selFrom, selTo)
                        val t = maxOf(selFrom, selTo)
                        if (f >= 0 && t >= 0) lookupRange(f, t)
                    },
                )
            }
            if (r1 != null) {
                HandleDragTarget(
                    cx = padHPx + r1.right - stemPx,
                    cy = headPx + padVPx - topPx + (r1.top + r1.bottom) / 2f,
                    sizeDp = 72.dp,
                    onDragTo = { sx, sy ->
                        val line = paginator.lineIndexAt(page, textY(sy))
                        val idx = paginator.charInLine(line, textX(sx))
                        if (idx >= 0 && idx < bodyText.length) {
                            selTo = maxOf(idx, selFrom)
                        }
                    },
                    onRelease = {
                        lastSelectAt = System.currentTimeMillis()
                        val f = minOf(selFrom, selTo)
                        val t = maxOf(selFrom, selTo)
                        if (f >= 0 && t >= 0) lookupRange(f, t)
                    },
                )
            }
        }

        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(barH)
                .padding(horizontal = 34.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(if (started) "${page + 1} / $pages" else "", fontSize = 16.sp, color = R_MUTED)
            if (started) {
                Button(
                    onClick = {
                        watch.pause()
                        running = false
                        onFinish(watch.elapsed())
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = R_BLUE),
                    modifier = Modifier.height(50.dp),
                ) { Text("我读完了", fontSize = 18.sp) }
            }
        }

        if (lookupBusy || lookup != null) {
            // 点面板外面任何地方都收起。挡板放在面板下面一层，面板自己吃掉点击。
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures {
                            selFrom = -1
                            selTo = -1
                            lookup = null
                        }
                    },
            )
            // 气泡尖角对准选中的那个字
            val screenWPx = with(density) { maxWidth.toPx() }
            val sidePadPx = with(density) { 16.dp.toPx() }
            val bubbleWPx = (screenWPx * 0.94f - sidePadPx * 2f).coerceAtLeast(1f)
            val tailX = if (selCenterX < 0f) {
                0.5f
            } else {
                ((selCenterX - sidePadPx) / bubbleWPx).coerceIn(0.10f, 0.90f)
            }
            Card(
                Modifier
                    .align(if (panelAtTop) Alignment.TopCenter else Alignment.BottomCenter)
                    .fillMaxWidth(0.94f)
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        top = if (panelAtTop) 70.dp else 0.dp,
                        bottom = if (panelAtTop) 0.dp else 70.dp,
                    )
                    .heightIn(max = maxPanelHeight)
                    .pointerInput(Unit) { detectTapGestures { } },
                shape = BubbleShape(
                    tailUp = !panelAtTop,
                    tailX = tailX,
                    corner = with(density) { 18.dp.toPx() },
                    tailSize = with(density) { 13.dp.toPx() },
                ),
                border = BorderStroke(1.6.dp, Color(0xFF2B2B2B)),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFFFBFBF6)),
            ) {
                Column(
                    Modifier
                        .padding(
                            start = 18.dp,
                            end = 18.dp,
                            top = if (panelAtTop) 18.dp else 30.dp,
                            bottom = if (panelAtTop) 30.dp else 18.dp,
                        )
                        .verticalScroll(rememberScrollState()),
                ) {
                    if (sentenceWords.isNotEmpty()) {
                        Text("这一句里的词", fontSize = 13.sp, color = R_MUTED)
                        Spacer(Modifier.height(6.dp))
                        sentenceWords.forEach { tri ->
                            val word = tri.first
                            val at = tri.third
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp)
                                    .clickable {
                                        selFrom = at
                                        selTo = (at + word.length - 1).coerceAtMost(bodyText.length - 1)
                                        lookupRange(selFrom, selTo)
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(word, fontSize = 22.sp, color = R_BLUE)
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    tri.second.take(40).ifBlank { "（这个词没有释义）" },
                                    fontSize = 17.sp,
                                    color = R_MUTED,
                                    lineHeight = 25.sp,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "点上面的词直接查；拖两端手柄可改范围",
                            fontSize = 13.sp,
                            color = R_MUTED,
                        )
                    } else if (lookupBusy) {
                        Text("正在查…", fontSize = 16.sp, color = R_MUTED)
                    } else {
                        val e = lookup!!
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                e.word,
                                fontSize = when {
                                    e.word.length <= 1 -> 40.sp
                                    e.word.length <= 3 -> 30.sp
                                    else -> 24.sp
                                },
                                color = R_INK,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                if (e.pinyin.isBlank()) {
                                    ""
                                } else if (e.isWord) {
                                    e.pinyin + "（拼读）"
                                } else {
                                    e.pinyin
                                },
                                fontSize = 25.sp,
                                color = R_INK,
                            )
                            Spacer(Modifier.weight(1f))
                            if (e.radical.isNotBlank()) {
                                Text(
                                    "部首 ${e.radical}" + if (e.strokes.isNotBlank()) " · ${e.strokes} 画" else "",
                                    fontSize = 13.sp,
                                    color = R_MUTED,
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            e.explain.ifBlank { "（这个字没有收录释义）" },
                            fontSize = 21.sp,
                            color = R_INK,
                            lineHeight = 31.sp,
                        )
                        if (lookupWords.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Text("这一段里的词", fontSize = 13.sp, color = R_MUTED)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                lookupWords.joinToString("  "),
                                fontSize = 20.sp,
                                color = R_INK,
                                lineHeight = 30.sp,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!lookupInDict) {
                                Text("未收录", fontSize = 13.sp, color = R_MUTED)
                            } else if (inVocab) {
                                Text("已加入生字本", fontSize = 13.sp, color = Color(0xFF1E6B3A))
                            } else {
                                TextButton(
                                    onClick = {
                                        inVocab = true
                                        scope.launch {
                                            withContext(Dispatchers.IO) {
                                                VocabBook.record(context, e, bookTitle, unit.index)
                                            }
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 4.dp),
                                ) {
                                    Text("加入生字本", fontSize = 16.sp, color = R_BLUE)
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { lookup = null }) {
                                Text("知道了", fontSize = 16.sp, color = R_BLUE)
                            }
                        }
                    }
                }
            }
        }

        if (!started) {
            Box(Modifier.fillMaxSize().background(Color(0xF7FFFFFE)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(44.dp)) {
                    Text(unit.title, fontSize = 28.sp, color = R_INK, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(10.dp))
                    Text("${unit.charCount} 字 · 读完点下面的按钮", fontSize = 19.sp, color = R_MUTED)
                    Spacer(Modifier.height(26.dp))
                    Button(
                        onClick = {
                            started = true
                            watch.start()
                            running = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = R_BLUE),
                        modifier = Modifier.height(56.dp).width(220.dp),
                    ) { Text("开始阅读", fontSize = 21.sp) }
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = onExit) { Text("退出", fontSize = 16.sp, color = R_MUTED) }
                }
            }
        }

        if (pausedBySystem) {
            Box(Modifier.fillMaxSize().background(Color(0xF2FFFFFE)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("已经暂停", fontSize = 22.sp, color = R_INK)
                    Spacer(Modifier.height(8.dp))
                    Text("你离开了这个页面，这段时间没有算进去。", fontSize = 17.sp, color = R_MUTED)
                    Spacer(Modifier.height(18.dp))
                    Button(
                        onClick = {
                            pausedBySystem = false
                            watch.start()
                            running = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = R_BLUE),
                        modifier = Modifier.height(52.dp),
                    ) { Text("继续读", fontSize = 19.sp) }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ 测试（词汇 / 理解共用）

@Composable
private fun TestStage(
    title: String,
    items: List<TestItem>,
    initial: List<Int>,
    onFinish: (List<Int>) -> Unit,
    onExit: () -> Unit,
) {
    if (items.isEmpty()) {
        LaunchedEffect(Unit) { onFinish(emptyList()) }
        return
    }
    val n = items.size
    // 上一次的作答保留下来：答对的锁住，答错的留红、可以当场改。
    val picked = remember(items) {
        mutableStateListOf<Int>().apply { repeat(n) { add(initial.getOrElse(it) { -1 }) } }
    }
    var index by remember(items) { mutableIntStateOf(0) }

    val item = items[index]
    val chosen = picked[index]
    val correct = chosen == item.answer
    val answered = picked.count { it >= 0 }

    Column(Modifier.fillMaxSize().background(R_PAPER).padding(horizontal = 26.dp, vertical = 18.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("$title · ${index + 1} / $n", fontSize = 18.sp, color = R_MUTED)
            // 返回做成描边按钮：灰字太轻，孩子找不到，也容易当成标题的一部分
            Button(
                onClick = onExit,
                modifier = Modifier.height(48.dp),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.8.dp, R_BLUE),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.Transparent,
                    contentColor = R_BLUE,
                ),
                contentPadding = PaddingValues(horizontal = 16.dp),
                elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
            ) {
                Text("← 返回段落", fontSize = 20.sp, color = R_BLUE)
            }
        }

        Spacer(Modifier.height(8.dp))
        NumberBar(n, index, picked, items.map { it.answer }) { index = it }

        Spacer(Modifier.height(18.dp))
        Text(item.stem, fontSize = if (item.hint.isEmpty()) 30.sp else 48.sp, color = R_INK, lineHeight = 42.sp)
        if (item.hint.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(item.hint, fontSize = 20.sp, color = R_MUTED)
            Spacer(Modifier.height(14.dp))
            Text("它在这段话里的意思是：", fontSize = 20.sp, color = R_MUTED)
        }
        Spacer(Modifier.height(16.dp))

        item.options.forEachIndexed { i, opt ->
            val isPicked = picked[index] == i
            val bg = when {
                !isPicked -> Color(0xFFF2F2EE)
                correct -> R_GREEN
                else -> R_RED
            }
            val fg = if (isPicked) Color(0xFFFFFFFF) else R_INK
            Button(
                onClick = {
                    // 答对的锁住；答错的不锁，可以当场订正。
                    if (picked[index] == item.answer) return@Button
                    picked[index] = i
                },
                modifier = Modifier.fillMaxWidth().padding(bottom = 11.dp).heightIn(min = 66.dp),
                colors = ButtonDefaults.buttonColors(containerColor = bg, contentColor = fg),
                border = BorderStroke(if (isPicked) 3.dp else 1.dp, if (isPicked) R_INK else Color(0xFF9A9A94)),
                shape = RoundedCornerShape(4.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("${'A' + i}.", fontSize = 24.sp, color = if (isPicked) fg else R_BLUE)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        opt,
                        fontSize = 27.sp,
                        lineHeight = 38.sp,
                        textAlign = TextAlign.Start,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (index > 0) {
                TextButton(onClick = { index-- }) { Text("上一题", fontSize = 19.sp, color = R_MUTED) }
            }
            Button(
                onClick = {
                    if (index + 1 < n) {
                        index++
                    } else {
                        onFinish(picked.toList())
                    }
                },
                modifier = Modifier.weight(1f).height(60.dp),
                colors = ButtonDefaults.buttonColors(containerColor = R_BLUE),
            ) {
                Text(
                    if (index + 1 < n) "下一题（已答 $answered / $n）" else "看结果（已答 $answered / $n）",
                    fontSize = 21.sp,
                )
            }
        }
    }
}

@Composable
private fun NumberBar(n: Int, current: Int, picked: List<Int>, answers: List<Int>, onJump: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (i in 0 until n) {
            val p = picked.getOrElse(i) { -1 }
            val done = p >= 0
            val ok = done && p == answers[i]
            val bg = when {
                i == current -> R_INK
                ok -> R_GREEN
                done -> R_RED
                else -> Color(0xFFEFEFE9)
            }
            val fg = if (i == current || done) Color(0xFFFFFFFF) else R_MUTED
            Box(
                Modifier
                    .weight(1f)
                    .height(48.dp)
                    .background(bg, RoundedCornerShape(3.dp))
                    .pointerInput(i) { detectTapGestures { onJump(i) } },
                contentAlignment = Alignment.Center,
            ) {
                Text("${i + 1}", fontSize = 20.sp, color = fg)
            }
        }
    }
}

// ------------------------------------------------------------------ 结果

@Composable
private fun ReviewStage(
    title: String,
    items: List<TestItem>,
    picked: List<Int>,
    activeMs: Long,
    chars: Int,
    onRedo: () -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
    nextEnabled: Boolean,
    nextLabel: String,
    finalLabel: String,
) {
    val right = items.indices.count { picked.getOrElse(it) { -1 } == items[it].answer }
    val total = items.size.coerceAtLeast(1)
    val percent = right * 100 / total
    val wrong = items.indices.filter { picked.getOrElse(it) { -1 } != items[it].answer }

    Column(
        Modifier.fillMaxSize().background(R_PAPER).verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp, vertical = 24.dp),
    ) {
        Text(title, fontSize = 22.sp, color = R_MUTED)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text("$percent", fontSize = 58.sp, color = if (percent >= 80) R_GREEN else R_INK, fontWeight = FontWeight.Medium)
            Text("%", fontSize = 26.sp, color = R_INK, modifier = Modifier.padding(bottom = 10.dp))
            Spacer(Modifier.width(14.dp))
            Text(
                "答对 $right / $total\n${String.format(Locale.US, "%.0f", TextMetrics.speedCpm(chars, activeMs))} 字/分 · ${fmt(activeMs)}",
                fontSize = 16.sp,
                color = R_MUTED,
                lineHeight = 24.sp,
                modifier = Modifier.padding(bottom = 10.dp),
            )
        }

        Spacer(Modifier.height(20.dp))
        Text("题目回顾", fontSize = 24.sp, color = R_INK, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(4.dp))
        Text("答错的题没有显示正确答案，可以点「重做错题」自己改。", fontSize = 17.sp, color = R_MUTED)

        Spacer(Modifier.height(12.dp))
        items.forEachIndexed { i, item ->
            val p = picked.getOrElse(i) { -1 }
            val ok = p == item.answer
            Card(
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (ok) Color(0xFFEDF6EF) else Color(0xFFFBEEEB),
                ),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("${i + 1}. ${item.stem}", fontSize = 22.sp, color = R_INK, lineHeight = 33.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "你选的：" + (item.options.getOrNull(p) ?: "没有作答"),
                        fontSize = 21.sp,
                        color = if (ok) R_GREEN else R_RED,
                        lineHeight = 31.sp,
                    )
                    if (item.explain.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text("解析：${item.explain}", fontSize = 21.sp, lineHeight = 32.sp, color = R_INK)
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        if (wrong.isNotEmpty()) {
            Button(
                onClick = onRedo,
                modifier = Modifier.fillMaxWidth().height(58.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3F3F3C)),
            ) { Text("重做错题（${wrong.size} 题）", fontSize = 21.sp) }
            Spacer(Modifier.height(10.dp))
        }
        Button(
            onClick = onNext,
            enabled = nextEnabled,
            modifier = Modifier.fillMaxWidth().height(58.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = R_BLUE,
                disabledContainerColor = Color(0xFFDDDDD6),
            ),
        ) { Text(nextLabel, fontSize = 22.sp) }
        if (finalLabel.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
                Text(finalLabel, fontSize = 20.sp, color = R_MUTED)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

private fun fmt(ms: Long): String {
    if (ms <= 0L) return "—"
    val s = (ms + 500) / 1000
    return if (s >= 60) "${s / 60}分${s % 60}秒" else "${s}秒"
}

private class Watch {
    private var acc = 0L
    private var mark = 0L
    var running = false
        private set

    fun start() {
        if (!running) {
            mark = SystemClock.elapsedRealtime()
            running = true
        }
    }

    fun pause() {
        if (running) {
            acc += SystemClock.elapsedRealtime() - mark
            running = false
        }
    }

    fun elapsed(): Long = acc + if (running) SystemClock.elapsedRealtime() - mark else 0L
}

/**
 * 查词气泡：圆角矩形 + 一个指向选中文字的尖角。
 *
 * 墨水屏没有阴影可用（阴影会变成灰糊），边界只能靠 1.6dp 描边画出来，
 * 所以形状要自己算：tailUp = 尖角朝上（气泡在文字下方）。
 */
private class BubbleShape(
    private val tailUp: Boolean,
    private val tailX: Float,
    private val corner: Float,
    private val tailSize: Float,
) : Shape {

    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val r = minOf(corner, minOf(size.width, size.height) / 2f)
        val bodyTop = if (tailUp) tailSize else 0f
        val bodyBottom = if (tailUp) size.height else size.height - tailSize

        val path = Path()
        path.addRoundRect(
            RoundRect(
                left = 0f,
                top = bodyTop,
                right = size.width,
                bottom = bodyBottom,
                radiusX = r,
                radiusY = r,
            ),
        )

        val cx = (size.width * tailX).coerceIn(r + tailSize, size.width - r - tailSize)
        val edge = if (tailUp) bodyTop + 1f else bodyBottom - 1f
        val tip = if (tailUp) 0f else size.height
        path.moveTo(cx - tailSize, edge)
        path.lineTo(cx, tip)
        path.lineTo(cx + tailSize, edge)
        path.close()
        return Outline.Generic(path)
    }
}

/**
 * 从某个字向两侧扩到句子边界。
 *
 * 只认真正的句末标点（句号/问号/叹号/分号/换行/收引号），逗号不算——
 * 但一句话超过 24 字时退回按逗号切，否则一句话太长，选中以后整屏都是蓝的。
 */
private fun sentenceBounds(text: String, index: Int): Pair<Int, Int> {
    if (text.isEmpty()) return 0 to 0
    val i = index.coerceIn(0, text.length - 1)
    val stops = "。！？…；!?;」』\u201D\u0022\n"

    var s = i
    while (s > 0 && text[s - 1] !in stops) s--
    var e = i
    while (e < text.length - 1 && text[e] !in stops) e++

    if (e - s + 1 > 24) {
        val soft = "，、,:："
        var s2 = i
        while (s2 > s && text[s2 - 1] !in soft) s2--
        var e2 = i
        while (e2 < e && text[e2] !in soft) e2++
        if (e2 > s2) return s2 to e2
    }
    return s to e
}

/**
 * 手柄的触摸靶子：一个透明的 72dp 方块，用 [detectDragGestures] 直接把手指位移
 * 换算成绝对坐标回传。单独占一层，不再跟点击/长按抢同一串指针事件。
 */
@Composable
private fun HandleDragTarget(
    cx: Float,
    cy: Float,
    sizeDp: Dp,
    onDragTo: (Float, Float) -> Unit,
    onRelease: () -> Unit,
) {
    val density = LocalDensity.current
    val side = with(density) { sizeDp.toPx() }
    val half = side / 2f
    val origin by rememberUpdatedState(androidx.compose.ui.geometry.Offset(cx, cy))
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(
        Modifier
            .offset {
                val o = origin
                IntOffset((o.x - half).roundToInt(), (o.y - half).roundToInt())
            }
            .size(sizeDp)
            // 吞掉点击：否则点在手柄上会被下层当成「收起选区」
            .clickable(interactionSource = interaction, indication = null) { }
            .pointerInput(Unit) {
                var acc = androidx.compose.ui.geometry.Offset.Zero
                var base = androidx.compose.ui.geometry.Offset.Zero
                detectDragGestures(
                    onDragStart = { p ->
                        acc = p
                        val o = origin
                        base = androidx.compose.ui.geometry.Offset(o.x - half, o.y - half)
                    },
                    onDrag = { change, delta ->
                        acc += delta
                        onDragTo(base.x + acc.x, base.y + acc.y)
                    },
                    onDragEnd = { onRelease() },
                    onDragCancel = { onRelease() },
                )
            },
    )
}
