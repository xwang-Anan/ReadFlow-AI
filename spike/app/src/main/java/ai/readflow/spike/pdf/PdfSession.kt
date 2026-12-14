package ai.readflow.spike.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.Closeable

/** 归一化的裁剪框（0～1，相对页面宽高）。整本统一，逐页算会导致每页大小不一、翻页跳动。 */
data class CropBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val widthRatio: Float get() = (right - left).coerceIn(0.05f, 1f)
    val heightRatio: Float get() = (bottom - top).coerceIn(0.05f, 1f)
}

/** 页边批注的竖线：xNorm 是归一化位置，keepLeft 表示正文在竖线左侧。 */
data class MarginRule(val xNorm: Float, val keepLeft: Boolean, val xPoints: Float)

data class RenderedPage(
    val index: Int,
    val bitmap: Bitmap,
    val renderMs: Long,
    val processMs: Long,
    val sourceWidth: Int,
    val sourceHeight: Int,
    val cropped: Boolean,
    val enhanced: Boolean,
) {
    val bitmapBytes: Int get() = bitmap.byteCount
}

class PdfSession private constructor(
    private val context: Context,
    private val uri: Uri,
    private val pfd: ParcelFileDescriptor,
    val renderer: PdfRenderer,
) : Closeable {

    /**
     * PdfRenderer 不是线程安全的：同一时刻只能有一个 Page 打开。
     *
     * 阅读页的渲染发生在 LaunchedEffect 里，排版完成会重算目标宽度并重启这个协程，
     * 而旧的 `page.render()` 是阻塞调用、取消不会立刻中断，于是新旧两个协程会同时
     * 开页 → 抛 IllegalStateException。表现就是「先闪一下渲染失败，再显示正常内容」。
     * 所有碰 renderer 的方法都串行化到这一把锁上。
     */
    private val io = Any()

    var document: PDDocument? = null
        private set

    var textLayerError: String? = null
        private set

    var textLayerLoaded: Boolean = false
        private set

    val pageCount: Int get() = renderer.pageCount

    fun aspectOf(index: Int): Float = synchronized(io) {
        val page = renderer.openPage(index)
        try {
            if (page.height == 0) 0.707f else page.width.toFloat() / page.height.toFloat()
        } finally {
            page.close()
        }
    }

    fun loadTextLayer() {
        if (textLayerLoaded) return
        textLayerLoaded = true
        runCatching {
            PDFBoxResourceLoader.init(context.applicationContext)
            context.contentResolver.openInputStream(uri)?.use { input ->
                document = PDDocument.load(input)
            }
        }.onFailure {
            textLayerError = "${it.javaClass.simpleName}: ${it.message}"
        }
    }

    /**
     * 采样若干页，用「墨量百分位」求裁剪框，而不是绝对包围盒。
     *
     * 原因：大多数教材每页都有页眉页脚，绝对包围盒会被它们撑到接近整页，结果就是「裁不裁一个样」。
     * 百分位裁剪会削掉占墨量不到 2% 的稀疏元素（页眉、页码、页脚），但保留正文。
     */
    fun computeCropBox(sampleCount: Int = 8, trim: Float = 0.02f): CropBox? = synchronized(io) {
        if (pageCount <= 0) return null
        val step = (pageCount / sampleCount).coerceAtLeast(1)
        var minX = 1f
        var minY = 1f
        var maxX = 0f
        var maxY = 0f
        var found = false

        var index = 0
        while (index < pageCount) {
            val page = renderer.openPage(index)
            try {
                val thumbWidth = 320
                val ratio = thumbWidth.toFloat() / page.width
                val thumbHeight = (page.height * ratio).toInt().coerceAtLeast(1)
                val thumb = Bitmap.createBitmap(thumbWidth, thumbHeight, Bitmap.Config.ARGB_8888)
                thumb.eraseColor(Color.WHITE)
                page.render(thumb, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                val bounds = percentileBounds(thumb, trim)
                thumb.recycle()
                if (bounds != null) {
                    found = true
                    if (bounds[0] < minX) minX = bounds[0]
                    if (bounds[1] < minY) minY = bounds[1]
                    if (bounds[2] > maxX) maxX = bounds[2]
                    if (bounds[3] > maxY) maxY = bounds[3]
                }
            } catch (_: Throwable) {
                // 单页失败不影响整体
            } finally {
                page.close()
            }
            index += step
        }

        if (!found) return null
        val margin = 0.008f
        val l = (minX - margin).coerceAtLeast(0f)
        val t = (minY - margin).coerceAtLeast(0f)
        val r = (maxX + margin).coerceAtMost(1f)
        val b = (maxY + margin).coerceAtMost(1f)
        // 裁得太狠（<40%）不启用；裁剪幅度 <1.5% 视为没有白边，也不启用
        if (r - l < 0.40f || b - t < 0.40f) return null
        if (r - l > 0.985f && b - t > 0.985f) return null
        return CropBox(l, t, r, b)
    }

    /**
     * 检测页边批注的竖线，并判断正文在哪一侧（墨量多的一侧）。
     * 只扫第一页：同一本书的版式通常一致。
     */
    fun detectMarginRule(): MarginRule? = synchronized(io) {
        if (pageCount <= 0) return null
        val page = renderer.openPage(0)
        return try {
            val width = 400
            val ratio = width.toFloat() / page.width
            val height = (page.height * ratio).toInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            bitmap.recycle()

            val columnDark = IntArray(width)
            var totalDark = 0
            for (y in 0 until height) {
                val row = y * width
                for (x in 0 until width) {
                    val p = pixels[row + x]
                    val r = (p shr 16) and 0xFF
                    val g = (p shr 8) and 0xFF
                    val b = p and 0xFF
                    if (r < 120 && g < 120 && b < 120) {
                        columnDark[x]++
                        totalDark++
                    }
                }
            }
            if (totalDark == 0) return null

            // 竖线：一列里 70% 以上是深色，且不在最外侧 6%
            var ruleX = -1
            var best = 0
            val from = (width * 0.06f).toInt()
            val to = (width * 0.94f).toInt()
            for (x in from until to) {
                if (columnDark[x] > height * 0.70f && columnDark[x] > best) {
                    ruleX = x
                    best = columnDark[x]
                }
            }
            if (ruleX < 0) return null

            var leftInk = 0
            var rightInk = 0
            for (x in 0 until width) {
                if (x < ruleX) leftInk += columnDark[x] else rightInk += columnDark[x]
            }
            // 两侧墨量太接近，说明不是「正文 + 批注」结构，不处理
            val ratioLR = if (leftInk + rightInk == 0) 1f else minOf(leftInk, rightInk).toFloat() / (leftInk + rightInk)
            if (ratioLR > 0.42f) return null

            val keepLeft = leftInk > rightInk
            MarginRule(
                xNorm = ruleX.toFloat() / width,
                keepLeft = keepLeft,
                xPoints = ruleX.toFloat() / width * page.width,
            )
        } catch (_: Throwable) {
            null
        } finally {
            page.close()
        }
    }

    fun render(
        index: Int,
        targetWidthPx: Int,
        crop: CropBox? = null,
        enhanceInk: Boolean = false,
    ): RenderedPage = synchronized(io) {
        val page = renderer.openPage(index)
        try {
            val cropWidthRatio = crop?.widthRatio ?: 1f
            val scale = targetWidthPx.toFloat() / (page.width * cropWidthRatio)
            val fullWidth = (page.width * scale).toInt().coerceAtLeast(1)
            val fullHeight = (page.height * scale).toInt().coerceAtLeast(1)

            var bitmap = Bitmap.createBitmap(fullWidth, fullHeight, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)

            val renderStarted = System.nanoTime()
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
            val renderMs = (System.nanoTime() - renderStarted) / 1_000_000

            val processStarted = System.nanoTime()
            var cropped = false
            if (crop != null) {
                val x = (crop.left * fullWidth).toInt().coerceIn(0, fullWidth - 1)
                val y = (crop.top * fullHeight).toInt().coerceIn(0, fullHeight - 1)
                val width = (crop.widthRatio * fullWidth).toInt().coerceIn(1, fullWidth - x)
                val height = (crop.heightRatio * fullHeight).toInt().coerceIn(1, fullHeight - y)
                val sub = Bitmap.createBitmap(bitmap, x, y, width, height)
                if (sub !== bitmap) {
                    bitmap.recycle()
                    bitmap = sub
                    cropped = true
                }
            }
            if (enhanceInk) {
                bitmap = enhance(bitmap)
            }
            val processMs = (System.nanoTime() - processStarted) / 1_000_000

            RenderedPage(
                index = index,
                bitmap = bitmap,
                renderMs = renderMs,
                processMs = processMs,
                sourceWidth = page.width,
                sourceHeight = page.height,
                cropped = cropped,
                enhanced = enhanceInk,
            )
        } finally {
            page.close()
        }
    }

    fun textOf(index: Int): String {
        val doc = document ?: return ""
        return runCatching {
            val stripper = PDFTextStripper()
            stripper.sortByPosition = true
            stripper.startPage = index + 1
            stripper.endPage = index + 1
            stripper.getText(doc)
        }.getOrDefault("")
    }

    /**
     * 整本文本。传入 rule 时按 x 坐标丢掉页边批注栏。
     * 过滤依赖 PDFBox 的 TextPosition 坐标，原理上可靠，但对多栏/表格有误伤风险，
     * 所以做成开关、默认关闭，先用真机确认效果。
     */
    fun allText(rule: MarginRule? = null): String {
        val doc = document ?: return ""
        return runCatching {
            if (rule == null) {
                val stripper = PDFTextStripper()
                stripper.sortByPosition = true
                stripper.getText(doc)
            } else {
                val stripper = MarginStripper(rule)
                stripper.sortByPosition = true
                stripper.getText(doc)
                stripper.collected()
            }
        }.getOrDefault("")
    }

    override fun close() {
        synchronized(io) {
            runCatching { renderer.close() }
            runCatching { pfd.close() }
            runCatching { document?.close() }
        }
    }

    /** 按 x 坐标过滤掉批注栏的文本，其余照常按行输出。 */
    private class MarginStripper(private val rule: MarginRule) : PDFTextStripper() {
        private val builder = StringBuilder()

        override fun writeString(text: String?, positions: MutableList<TextPosition>?) {
            if (positions.isNullOrEmpty()) return
            val x = positions.minOf { it.xDirAdj }
            val inside = if (rule.keepLeft) x < rule.xPoints else x > rule.xPoints
            if (!inside) return
            if (!text.isNullOrBlank()) builder.append(text).append('\n')
        }

        fun collected(): String = builder.toString()
    }

    companion object {
        fun open(context: Context, uri: Uri): PdfSession {
            val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                ?: error("无法打开文件描述符")
            val renderer = PdfRenderer(pfd)
            return PdfSession(context.applicationContext, uri, pfd, renderer)
        }

        /**
         * 墨量百分位包围盒：按行/列的墨量累计，各削掉两端 trim 比例。
         * 这样页眉页脚这类稀疏元素会被自然排除，而正文不会被切掉。
         */
        private fun percentileBounds(bitmap: Bitmap, trim: Float): FloatArray? {
            val w = bitmap.width
            val h = bitmap.height
            if (w <= 0 || h <= 0) return null
            val pixels = IntArray(w * h)
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

            val colInk = IntArray(w)
            val rowInk = IntArray(h)
            var total = 0
            for (y in 0 until h) {
                val row = y * w
                for (x in 0 until w) {
                    val p = pixels[row + x]
                    val r = (p shr 16) and 0xFF
                    val g = (p shr 8) and 0xFF
                    val b = p and 0xFF
                    if (r < 235 || g < 235 || b < 235) {
                        colInk[x]++
                        rowInk[y]++
                        total++
                    }
                }
            }
            if (total == 0) return null

            fun span(profile: IntArray): Pair<Int, Int>? {
                val sum = profile.sum()
                if (sum == 0) return null
                val cut = (sum * trim).toInt().coerceAtLeast(1)
                var acc = 0
                var lo = 0
                for (i in profile.indices) {
                    acc += profile[i]
                    if (acc >= cut) {
                        lo = i
                        break
                    }
                }
                acc = 0
                var hi = profile.size - 1
                for (i in profile.indices.reversed()) {
                    acc += profile[i]
                    if (acc >= cut) {
                        hi = i
                        break
                    }
                }
                if (hi <= lo) return null
                return lo to hi
            }

            val xs = span(colInk) ?: return null
            val ys = span(rowInk) ?: return null
            return floatArrayOf(
                xs.first.toFloat() / w,
                ys.first.toFloat() / h,
                (xs.second + 1).toFloat() / w,
                (ys.second + 1).toFloat() / h,
            )
        }

        private fun enhance(source: Bitmap): Bitmap {
            val w = source.width
            val h = source.height
            val pixels = IntArray(w * h)
            source.getPixels(pixels, 0, w, 0, 0, w, h)
            for (i in pixels.indices) {
                val p = pixels[i]
                val a = (p ushr 24) and 0xFF
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val nr = if (r >= 248) 255 else r * 76 / 100
                val ng = if (g >= 248) 255 else g * 76 / 100
                val nb = if (b >= 248) 255 else b * 76 / 100
                pixels[i] = (a shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
            val output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            output.setPixels(pixels, 0, w, 0, 0, w, h)
            source.recycle()
            return output
        }
    }
}
