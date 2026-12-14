package ai.readflow.spike.reader

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint

/**
 * 用 StaticLayout 一次性排版全文，再按「版心高度」切成页。
 *
 * 这样做的原因：墨水屏上不能反复重排（每次重排都会触发整屏重绘），
 * 而 StaticLayout 的页边界是确定的，翻页时只需平移画布 + clipRect，一次绘制完成。
 * 这是正式工程「分页引擎可预测」的验证。页码、字符区间都由此稳定推导。
 *
 * 排版按中文读物的规矩来：段首缩进两个字、段间留一点空、行距不挤。
 * 之前那版把整段文字挤成一块，孩子看着累，也是「排列难看」的主要原因。
 */
class Paginator(
    val text: String,
    private val widthPx: Int,
    heightPx: Int,
    textSizePx: Float,
    lineSpacingMultiplier: Float = 1.42f,
    typeface: Typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL),
) {
    val paint: TextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        this.textSize = textSizePx
        color = 0xFF1A1A1A.toInt()
        this.typeface = typeface
    }

    val layout: StaticLayout = run {
        StaticLayout.Builder
            .obtain(text, 0, text.length, paint, widthPx.coerceAtLeast(1))
            .setLineSpacing(0f, lineSpacingMultiplier)
            .setIncludePad(false)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .build()
    }

    private val tops = ArrayList<Int>()
    private val bottoms = ArrayList<Int>()
    private val starts = ArrayList<Int>()
    private val ends = ArrayList<Int>()

    init {
        if (layout.lineCount <= 0) {
            tops.add(0)
            bottoms.add(0)
            starts.add(0)
            ends.add(0)
        } else {
            // 页底留半行余量：CSS/字体度量与实际绘制有 1~3px 的差，正好卡在边界会把最后一行切掉一半
            val slack = if (layout.lineCount > 1) {
                (layout.getLineTop(1) - layout.getLineTop(0)) / 2
            } else 0
            val limit = heightPx - slack
            var pageTop = 0
            var startLine = 0
            for (line in 0 until layout.lineCount) {
                val bottom = layout.getLineBottom(line)
                if (bottom - pageTop > limit && line > startLine) {
                    tops.add(pageTop)
                    bottoms.add(layout.getLineBottom(line - 1))
                    starts.add(layout.getLineStart(startLine))
                    ends.add(layout.getLineEnd(line - 1))
                    pageTop = layout.getLineTop(line)
                    startLine = line
                }
            }
            tops.add(pageTop)
            bottoms.add(layout.getLineBottom(layout.lineCount - 1))
            starts.add(layout.getLineStart(startLine))
            ends.add(layout.getLineEnd(layout.lineCount - 1))
        }
    }

    val pageCount: Int get() = tops.size

    fun topOf(page: Int): Int = tops[page.coerceIn(0, pageCount - 1)]

    fun bottomOf(page: Int): Int = bottoms[page.coerceIn(0, pageCount - 1)]

    fun startChar(page: Int): Int = starts[page.coerceIn(0, pageCount - 1)]

    fun endChar(page: Int): Int = ends[page.coerceIn(0, pageCount - 1)]

    fun charCount(page: Int): Int = (endChar(page) - startChar(page)).coerceAtLeast(0)

    /** 平均每页字数，用于核对版心参数。 */
    fun averageCharsPerPage(): Double {
        var total = 0
        for (p in 0 until pageCount) total += charCount(p)
        return if (pageCount == 0) 0.0 else total.toDouble() / pageCount
    }

    /**
     * 两端对齐自绘。
     *
     * Android 13 上中文没法用系统的两端对齐（JUSTIFICATION_MODE_INTER_WORD 只处理空格，
     * INTER_CHARACTER 要 API 35），结果每行右边缘参差，看起来"长长短短"。
     * 这里按行取出字符区间，把「可用宽度 - 自然宽度」均摊到字间，逐字绘制，右边缘即齐平。
     * 段末行不拉伸（那本来就是一行没写满的地方），符合中文书籍的排版习惯。
     */
    fun drawLines(canvas: Canvas, page: Int) {
        val top = topOf(page)
        val bottom = bottomOf(page)
        val cs = layout.text ?: return
        for (line in 0 until layout.lineCount) {
            val lineTop = layout.getLineTop(line)
            if (lineTop < top) continue
            if (lineTop > bottom) break
            drawLine(canvas, cs, line)
        }
    }

    /**
     * 单个字符在页面上的矩形。画选区手柄用（首尾各一个「圆—竖线—圆」）。
     * 字距仍按 drawLine 的两端对齐算法算，不然手柄会偏。
     */
    fun rectOf(page: Int, index: Int): android.graphics.RectF? {
        val cs = layout.text ?: return null
        if (index < 0 || index >= cs.length) return null
        val top = topOf(page)
        val bottom = bottomOf(page)
        for (line in 0 until layout.lineCount) {
            val lineTop = layout.getLineTop(line)
            if (lineTop < top) continue
            if (lineTop > bottom) break
            val start = layout.getLineStart(line)
            var end = layout.getLineEnd(line)
            var paraEnd = false
            while (end > start) {
                val ch = cs[end - 1]
                if (ch == '\n') { paraEnd = true; end--; continue }
                if (ch == ' ') { end--; continue }
                break
            }
            if (index < start || index >= end) continue
            val left = layout.getLineLeft(line).toFloat()
            val count = end - start
            val natural = paint.measureText(cs, start, end)
            val canJustify = !paraEnd && line < layout.lineCount - 1 && count > 1
            val extra = if (canJustify) {
                ((widthPx - left - natural) / (count - 1)).coerceAtLeast(0f)
            } else {
                0f
            }
            var cx = left
            for (i in start until end) {
                val w = paint.measureText(cs, i, i + 1) + extra
                if (i == index) {
                    return android.graphics.RectF(
                        cx,
                        lineTop.toFloat() + 3f,
                        cx + w,
                        layout.getLineBottom(line).toFloat() - 3f,
                    )
                }
                cx += w
            }
        }
        return null
    }

    /**
     * 选区高亮：把 [from, to) 这段字符在页面上占的矩形算出来（每行一个）。
     *
     * 同样必须复刻 drawLine 的字距计算，否则高亮框会和字错开。
     */
    fun selectionRects(page: Int, from: Int, to: Int): List<android.graphics.RectF> {
        val out = ArrayList<android.graphics.RectF>()
        val cs = layout.text ?: return out
        val top = topOf(page)
        val bottom = bottomOf(page)
        if (from >= to) return out
        for (line in 0 until layout.lineCount) {
            val lineTop = layout.getLineTop(line)
            if (lineTop < top) continue
            if (lineTop > bottom) break
            val start = layout.getLineStart(line)
            var end = layout.getLineEnd(line)
            var paraEnd = false
            while (end > start) {
                val ch = cs[end - 1]
                if (ch == '\n') { paraEnd = true; end--; continue }
                if (ch == ' ') { end--; continue }
                break
            }
            if (end <= start) continue
            val lo = maxOf(start, from)
            val hi = minOf(end, to)
            if (lo >= hi) continue

            val left = layout.getLineLeft(line).toFloat()
            val count = end - start
            val natural = paint.measureText(cs, start, end)
            val canJustify = !paraEnd && line < layout.lineCount - 1 && count > 1
            val extra = if (canJustify) {
                ((widthPx - left - natural) / (count - 1)).coerceAtLeast(0f)
            } else {
                0f
            }
            var cx = left
            var x0 = Float.NaN
            var x1 = 0f
            for (i in start until end) {
                val w = paint.measureText(cs, i, i + 1) + extra
                if (i == lo) x0 = cx
                if (i == hi - 1) x1 = cx + w
                cx += w
            }
            if (x0.isNaN() || x1 <= x0) continue
            out.add(
                android.graphics.RectF(
                    x0,
                    lineTop.toFloat() + 3f,
                    x1,
                    layout.getLineBottom(line).toFloat() - 3f,
                ),
            )
        }
        return out
    }

    /**
     * 页面坐标 → 字符下标。长按查字要用。
     *
     * 这里的字距必须和 drawLine 一模一样，否则手指落点和选中的字会错位——
     * 两端对齐是逐字画的，宽度不是 measureText 的自然宽度。
     */
    fun charAt(page: Int, x: Float, y: Float): Int {
        val line = lineIndexAt(page, y)
        return if (line < 0) -1 else charInLine(line, x)
    }

    /** y 最近的一行（本页内，带 24pt 余量）。手势和手柄都靠它，不要再用「y 必须落在行内」。 */
    fun lineIndexAt(page: Int, y: Float): Int {
        val top = topOf(page)
        val bottom = bottomOf(page)
        var best = -1
        var bestGap = Float.MAX_VALUE
        for (l in 0 until layout.lineCount) {
            val lt = layout.getLineTop(l)
            if (lt < top - 24f) continue
            if (lt > bottom + 24f) break
            if (layout.getLineEnd(l) <= layout.getLineStart(l)) continue
            val lb = layout.getLineBottom(l)
            val gap = when {
                y < lt -> lt - y
                y > lb -> y - lb
                else -> 0f
            }
            if (gap < bestGap) {
                bestGap = gap
                best = l
            }
        }
        return best
    }

    /** 行的中心 y。跨行判定要求「明显更近」才切行，否则横向拖一下就跳行。 */
    fun lineCenterOf(line: Int): Float =
        (layout.getLineTop(line) + layout.getLineBottom(line)) / 2f

    fun lineHeight(): Float =
        (layout.getLineBottom(0) - layout.getLineTop(0)).toFloat()

    /**
     * 指定行上、x 对应的字符；越出行的左右边界时落行首/行尾，不跑到邻行。
     * 手柄锁定一行时只调它，这样横向拖动才会一个字一个字地走。
     */
    fun charInLine(line: Int, x: Float): Int {
        val cs = layout.text ?: return -1
        if (line < 0 || line >= layout.lineCount) return -1
        val start = layout.getLineStart(line)
        var end = layout.getLineEnd(line)
        var paraEnd = false
        while (end > start) {
            val ch = cs[end - 1]
            if (ch == '\n') {
                paraEnd = true
                end--
                continue
            }
            if (ch == ' ') {
                end--
                continue
            }
            break
        }
        if (end <= start) return start
        val left = layout.getLineLeft(line).toFloat()
        val count = end - start
        val natural = paint.measureText(cs, start, end)
        val canJustify = !paraEnd && line < layout.lineCount - 1 && count > 1
        val extra = if (canJustify) {
            ((widthPx - left - natural) / (count - 1)).coerceAtLeast(0f)
        } else {
            0f
        }
        val px = if (x < left) left else x
        var cx = left
        for (i in start until end) {
            val w = paint.measureText(cs, i, i + 1) + extra
            if (px >= cx && px < cx + w) return i
            cx += w
        }
        return end - 1
    }

    private fun drawLine(canvas: Canvas, cs: CharSequence, line: Int) {
        val start = layout.getLineStart(line)
        var end = layout.getLineEnd(line)
        var paraEnd = false
        // getLineEnd 含段末换行符，去掉后再判断这一行是不是段落的最后一行
        while (end > start) {
            val ch = cs[end - 1]
            if (ch == '\n') {
                paraEnd = true
                end--
                continue
            }
            if (ch == ' ') {
                end--
                continue
            }
            break
        }
        if (end <= start) return
        val baseline = layout.getLineBaseline(line).toFloat()
        val left = layout.getLineLeft(line).toFloat()
        val count = end - start
        val natural = paint.measureText(cs, start, end)
        val canJustify = !paraEnd && line < layout.lineCount - 1 && count > 1
        val extra = if (canJustify) {
            ((widthPx - left - natural) / (count - 1)).coerceAtLeast(0f)
        } else {
            0f
        }
        var x = left
        for (i in start until end) {
            canvas.drawText(cs, i, i + 1, x, baseline, paint)
            x += paint.measureText(cs, i, i + 1) + extra
        }
    }
}
