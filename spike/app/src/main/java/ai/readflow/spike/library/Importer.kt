package ai.readflow.spike.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import ai.readflow.spike.ai.AiSettings
import ai.readflow.spike.ai.AiStudio
import ai.readflow.spike.core.TextMetrics
import ai.readflow.spike.pdf.MupdfBook
import ai.readflow.spike.pdf.TocEntry
import ai.readflow.spike.train.SentenceSplitter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * 导入一本书。做四件事：
 *   1) 把 PDF 复制进私有目录（原来的 Uri 可能很快失效）
 *   2) 渲染首页当封面
 *   3) 读目录，把全书切成「章」
 *   4) 每章内部按句子切成 250 字左右的「段落」
 *
 * 为什么先分章再分段：250 字是阅读量，不是阅读单位。孩子读的是一个故事，
 * 断在故事中间就是破碎的。章决定「读什么」，段决定「每次读多少」。
 */
object Importer {

    data class Progress(val done: Int, val total: Int, val message: String)

    /** 进度回调必须回到主线程，界面状态才会安全地刷新。 */
    private suspend fun report(onProgress: (Progress) -> Unit, p: Progress) {
        withContext(Dispatchers.Main) { onProgress(p) }
    }

    suspend fun import(
        context: Context,
        uri: Uri,
        fileName: String,
        target: Int = 500,
        onProgress: (Progress) -> Unit,
    ): Result<Book> = withContext(Dispatchers.IO) {
        runCatching {
            val id = UUID.randomUUID().toString().take(8)
            val dir = File(context.filesDir, "books").apply { mkdirs() }
            val pdf = File(dir, "$id.pdf")

            report(onProgress, Progress(0, 0, "正在复制文件…"))
            context.contentResolver.openInputStream(uri)?.use { input ->
                pdf.outputStream().use { output -> input.copyTo(output) }
            } ?: error("读不到这个文件")

            report(onProgress, Progress(0, 0, "正在生成封面…"))
            val cover = renderCover(context, pdf, id)

            val mupdf = MupdfBook.open(pdf.absolutePath)
                ?: error("MuPDF 打不开这个文件（可能是加密或损坏）")
            val pageCount = mupdf.pageCount

            report(onProgress, Progress(0, 0, "正在读目录…"))
            val (toc, lastToc) = runCatching { mupdf.tocEntries() }
                .getOrDefault(emptyList<TocEntry>() to -1)
            val anchor = if (toc.isEmpty()) null else runCatching {
                mupdf.anchorOffset(toc, lastToc + 1)
            }.getOrNull()

            val pages = ArrayList<String>(pageCount)
            try {
                for (i in 0 until pageCount) {
                    report(onProgress, Progress(i, pageCount, "正在提取正文 $i / $pageCount"))
                    pages += runCatching { mupdf.analyze(i, withInk = false) }
                        .getOrNull()?.bodyText?.trim().orEmpty()
                }
            } finally {
                runCatching { mupdf.close() }
            }

            val ranges = chapterRanges(toc, anchor, pageCount)
            report(
                onProgress,
                Progress(0, ranges.size, "分成 ${ranges.size} 章，正在按章切分段落…"),
            )
            val (units, chapters) = segmentChapters(context, pages, ranges, target, onProgress)
            require(units.isNotEmpty()) { "这本书没有可提取的文字（可能是扫描件，需要 OCR）" }

            val title = fileName.substringBeforeLast('.').ifBlank { "未命名" }
            Book(
                id = id,
                title = title,
                source = fileName,
                coverPath = cover?.absolutePath,
                units = units,
                scores = emptyMap(),
                addedAt = System.currentTimeMillis(),
                chapters = chapters,
                target = target,
            )
        }
    }

    /**
     * 目录条目 + 页码偏移 → 每章的 [起始页, 结束页)。
     * 没有目录就整本一章；目录定位失败也整本一章（宁可多切几段，不能切错位置）。
     */
    private fun chapterRanges(
        toc: List<TocEntry>,
        anchor: Pair<Int, Int>?,
        pageCount: Int,
    ): List<Pair<String, IntRange>> {
        val offset = anchor?.second
        val marks: List<Pair<Int, String>> = if (offset == null) {
            emptyList()
        } else {
            toc.mapNotNull { e ->
                val idx = e.printedPage - 1 + offset
                if (idx in 0 until pageCount) idx to e.title else null
            }.sortedBy { it.first }.distinctBy { it.first }
        }
        if (marks.isEmpty()) return listOf("全文" to (0 until pageCount))

        val out = ArrayList<Pair<String, IntRange>>()
        for (k in marks.indices) {
            val start = marks[k].first
            val end = if (k + 1 < marks.size) marks[k + 1].first else pageCount
            if (end > start) out += marks[k].second to (start until end)
        }
        // 封面到第一章之间是目录、前言、序 —— 按设计跳过
        return out.ifEmpty { listOf("全文" to (0 until pageCount)) }
    }

    /**
     * 逐章切段。章内按句子边界切，绝不跨章——
     * 章的完整性由目录保证，段的长度由 target 保证，两个目标分开解决。
     */
    private suspend fun segmentChapters(
        context: Context,
        pages: List<String>,
        ranges: List<Pair<String, IntRange>>,
        target: Int,
        onProgress: (Progress) -> Unit,
    ): Pair<List<BookUnit>, List<Chapter>> {
        val cfg = AiSettings.load(context)
        val units = ArrayList<BookUnit>()
        val chapters = ArrayList<Chapter>()

        ranges.forEachIndexed { ci, (title, range) ->
            val text = range.asSequence()
                .mapNotNull { pages.getOrNull(it) }
                .filter { it.isNotBlank() }
                .joinToString("\n")
            if (text.isBlank()) return@forEachIndexed

            report(onProgress, Progress(ci, ranges.size, "正在切分：$title"))
            val items = SentenceSplitter.paragraphSentences(text)
            val sentences = items.map { it.first }
            val paras = items.map { it.second }

            // 先把「本章字数 / 目标」算成实际每段目标，保证每段都不少于目标
            val chapterChars = TextMetrics.countReadableChars(text)
            val even = AiStudio.plan(chapterChars, target).second
            val raw = if (cfg.configured && sentences.size > 1) {
                runCatching { AiStudio.segment(cfg, sentences, even, paras) }.getOrNull()
                    ?: AiStudio.ruleSplit(sentences, even, paras)
            } else {
                AiStudio.ruleSplit(sentences, even, paras)
            }
            val parts = AiStudio.enforce(raw, target)

            val from = units.size
            var n = 0
            parts.forEach { seg ->
                n++
                units += BookUnit(
                    index = units.size,
                    title = "第 $n 段",
                    text = seg.text,
                    pageFrom = range.first,
                    charCount = TextMetrics.countReadableChars(seg.text),
                    chapter = ci,
                )
            }
            if (units.size > from) {
                chapters += Chapter(title = title, from = from, to = units.size)
            }
        }
        return units to chapters
    }

    /** 书已经导入过，只想按新规则重新切段的入口（没有原文分页信息，整本一章）。 */
    suspend fun resegment(
        context: Context,
        text: String,
        target: Int = 500,
        onProgress: (Progress) -> Unit,
    ): Pair<List<BookUnit>, List<Chapter>> = withContext(Dispatchers.IO) {
        val cfg = AiSettings.load(context)
        val items = SentenceSplitter.paragraphSentences(text)
        val sentences = items.map { it.first }
        val paras = items.map { it.second }
        val totalChars = TextMetrics.countReadableChars(text)
        val even = AiStudio.plan(totalChars, target).second
        val raw = if (cfg.configured && sentences.size > 1) {
            runCatching { AiStudio.segment(cfg, sentences, even, paras) }.getOrNull()
                ?: AiStudio.ruleSplit(sentences, even, paras)
        } else {
            AiStudio.ruleSplit(sentences, even, paras)
        }
        val parts = AiStudio.enforce(raw, target)
        val units = parts.mapIndexed { i, seg ->
            BookUnit(
                index = i,
                title = "第 ${i + 1} 段",
                text = seg.text,
                pageFrom = 0,
                charCount = TextMetrics.countReadableChars(seg.text),
            )
        }
        units to listOf(Chapter("全文", 0, units.size))
    }

    private fun renderCover(context: Context, pdf: File, id: String): File? {
        return runCatching {
            ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (renderer.pageCount <= 0) return null
                    renderer.openPage(0).use { page ->
                        val w = 480
                        val h = (w.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val dir = File(context.filesDir, "covers").apply { mkdirs() }
                        val out = File(dir, "$id.png")
                        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
                        bmp.recycle()
                        out
                    }
                }
            }
        }.getOrNull()
    }
}
