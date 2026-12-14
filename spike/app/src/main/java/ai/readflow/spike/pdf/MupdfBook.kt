package ai.readflow.spike.pdf

import com.artifex.mupdf.fitz.ColorSpace
import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.Matrix
import com.artifex.mupdf.fitz.Page
import com.artifex.mupdf.fitz.Rect
import com.artifex.mupdf.fitz.StructuredText
import java.io.Closeable
import kotlin.math.sqrt

/** 一行文字的度量信息。判定粒度是「行」，不是 MuPDF 的 block。 */
data class BlockInfo(
    val text: String,
    val x0: Float,
    val y0: Float,
    val x1: Float,
    val y1: Float,
    val charCount: Int,
    val lineCount: Int,
    /** 字号估计：字高 = ul→ll 的距离，取中位数 */
    val medianSize: Float,
    /** 出现最多的文字颜色（ARGB） */
    val argb: Int,
    /** 加粗字符占比 */
    val boldRatio: Float,
    /** 判定结果：正文 / 批注 / 页眉 / 脚注 / 待定 */
    val label: String = "待定",
) {
    val width: Float get() = (x1 - x0).coerceAtLeast(0.01f)
    val height: Float get() = (y1 - y0).coerceAtLeast(0.01f)
    val centerY: Float get() = (y0 + y1) / 2f
    val centerX: Float get() = (x0 + x1) / 2f
}

/** 目录里的一条：章名 + 书内印刷页码。 */
data class TocEntry(val title: String, val printedPage: Int)

data class PageLayout(
    val pageIndex: Int,
    val pageWidth: Float,
    val pageHeight: Float,
    val blocks: List<BlockInfo>,
    val bodyText: String,
    val verdict: String,
)

/**
 * MuPDF 版面分析。
 *
 * 两个关键决定：
 * 1. 粒度是「行」不是 block——block 常把正文和页边批注合进同一个外接框，框跨满整页就永远找不到缝。
 * 2. 判定用「正文框」而不是「右边一条」——先估出正文的字号与主色，围出正文框，
 *    落在框外、或字号明显偏小、或颜色不同的行才可能是批注。这样左边、上边、下边、
 *    夹在两段之间的批注都能处理，不依赖批注在右侧这个假设。
 */
class MupdfBook private constructor(private val doc: Document) : Closeable {

    val pageCount: Int get() = doc.countPages()

    fun pageSize(index: Int): Pair<Float, Float> {
        val page = doc.loadPage(index)
        return try {
            val rect: Rect = page.bounds
            (rect.x1 - rect.x0) to (rect.y1 - rect.y0)
        } finally {
            page.destroy()
        }
    }

    fun analyze(index: Int, withInk: Boolean = true): PageLayout? {
        val page = doc.loadPage(index)
        var st: StructuredText? = null
        return try {
            val rect: Rect = page.bounds
            st = page.toStructuredText("preserve-whitespace")
            val raw = collectLines(st)
            val pageWidth = rect.x1 - rect.x0
            val pageHeight = rect.y1 - rect.y0

            // 判定用「横向覆盖直方图」，不用列聚类。
            // 聚类的问题是：一次错误合并会改变列的横向范围，后面的行全跟着错（实测页眉被并进
            // 批注列，正文首行被挤出正文列）。覆盖直方图只看「这一列有多少行盖过它」：
            // 正文每行都横跨正文区，票数高；页边批注只覆盖自己那一条，票数低。
            val regions = bodyRegions(raw, pageWidth).ifEmpty { listOf(floatArrayOf(0f, pageWidth)) }

            // 页脚纯数字页码要在算正文块之前摘出来，否则它会被并进正文块，
            // 重排后每页末尾就多一个数字。注意不能顺手把两字行全删——段落末尾的
            // 「的。」就是两个字，删了等于丢字。
            val pageNums = raw.filter {
                isPageNumber(it.text) && it.y0 > pageHeight * 0.80f
            }.toSet()

            val bodyRows = raw.filter { it !in pageNums && regionOverlap(it, regions) >= 0.5f }
            val bodySize = estimateBody(bodyRows.ifEmpty { raw }).size

            // 正文可以有多个纵向块。一页里同时有「正文 + 词海拾贝 + 阅读鉴赏」时，
            // 只取一个块会把上半页正文当页眉删掉——那是在丢正文，比漏判批注严重得多。
            val blocks = verticalBlocks(bodyRows, bodySize)
                .ifEmpty { listOf(floatArrayOf(0f, pageHeight)) }
            val topZone = pageHeight * 0.12f
            val botZone = pageHeight * 0.88f
            val labels = HashMap<BlockInfo, String>()
            for (u in raw) {
                val inBody = regionOverlap(u, regions) >= 0.5f
                // 在正文块内就要按正文区判：块内且不在正文区的，才是页边批注。
                val inBlock = blocks.any {
                    u.y0 >= it[0] - bodySize * 0.5f && u.y1 <= it[1] + bodySize * 0.5f
                }
                labels[u] = when {
                    u in pageNums -> "页码"
                    // 书眉常常被并进正文块（它和正文只隔十几点），所以这条必须排在块判定之前：
                    // 字号明显大于正文、又贴在页顶的那一行，就是书眉。
                    u.y1 < topZone && u.medianSize > bodySize * 1.15f -> "页眉"
                    inBlock -> if (inBody) "正文" else "批注"
                    u.y1 < topZone -> "页眉" 
                    u.y0 > botZone -> if (u.charCount <= 6) "页码" else "脚注"
                    inBody -> "正文"
                    else -> "批注"
                }
            }
            // 正文区外的 1–2 字碎片（装饰边框、换行处的孤立字）既不是正文也不是批注，
            // 单独标「丢弃」。正文区里的两字行不碰——那可能是段落的最后一截。
            for (u in raw) {
                val inBody = regionOverlap(u, regions) >= 0.5f
                if (!inBody && u.charCount <= 2 && labels[u] != "页码") labels[u] = "丢弃"
            }
            var labelled = raw.map { it.copy(label = labels[it] ?: "待定") }

            // 安全阀：判成非正文的字数一旦超过正文，说明这一页判歪了。
            // 宁可一个字都不删，也不能删掉孩子要读的正文。
            val bodyChars = labelled.filter { it.label == "正文" || it.label == "丢弃" }
                .sumOf { it.charCount }
            if (labelled.sumOf { it.charCount } - bodyChars > bodyChars) {
                labelled = labelled.map { it.copy(label = "正文") }
            }
            val bodyText = bodyTextOf(labelled, pageHeight)
            // 墨迹带只用于诊断展示；整本提取时不渲染，否则每页都要多花一次位图渲染
            var band: InkBand? = null
            var bandError: Throwable? = null
            if (withInk) {
                val r = runCatching { inkBand(page, rect) }
                band = r.getOrNull()
                bandError = r.exceptionOrNull()
            }
            PageLayout(
                pageIndex = index,
                pageWidth = pageWidth,
                pageHeight = pageHeight,
                blocks = labelled,
                bodyText = bodyText,
                verdict = describe(
                    labelled, regions, blocks.size, bodySize, band,
                    bandError, pageWidth, pageHeight, bodyText,
                ),
            )
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { st?.destroy() }
            page.destroy()
        }
    }

    /**
     * 整本正文提取（用于「去批注」重排）。逐页分析，比纯文本提取慢得多，
     * 所以默认只处理前 [maxPages] 页，用换页符分隔以复用现有分页逻辑。
     */
    fun fullBodyText(maxPages: Int = 400, onProgress: (Int, Int) -> Unit = { _, _ -> }): String {
        val total = minOf(doc.countPages(), maxPages)
        val layouts = ArrayList<PageLayout?>()
        // 书眉和页脚的定义是「重复」：同一串字在页顶或页底反复出现。
        // 单页判定分不出来（它和正文长得一样），必须在整本书上数一遍，
        // 出现次数达到 3 次以上、或总页数的八分之一，就认定是书眉/页脚。
        val counter = HashMap<String, Int>()
        for (i in 0 until total) {
            val layout = runCatching { analyze(i, withInk = false) }.getOrNull()
            layouts.add(layout)
            if (layout != null) {
                val h = layout.pageHeight
                for (b in layout.blocks) {
                    val nearTop = b.y0 < h * 0.14f && b.charCount <= 24
                    val nearBottom = b.y0 > h * 0.86f && b.charCount <= 16
                    if (nearTop || nearBottom) {
                        val key = normalizeLine(b.text)
                        if (key.isNotEmpty()) counter[key] = (counter[key] ?: 0) + 1
                    }
                }
            }
            onProgress(i + 1, total)
        }
        val threshold = maxOf(3, total / 8)
        val repeated = counter.filterValues { it >= threshold }.keys

        val sb = StringBuilder()
        for (layout in layouts) {
            if (layout == null) continue
            val cleaned = layout.blocks.map {
                if (it.label == "正文" && normalizeLine(it.text) in repeated) {
                    it.copy(label = "页眉")
                } else {
                    it
                }
            }
            val text = bodyTextOf(cleaned, layout.pageHeight)
            // 页与页直接相接：上一页末行没写满时 bodyTextOf 已经补了换行；
            // 没补就说明这段正文跨页，接上即可。绝不能插换行把句子切断。
            if (text.isNotBlank()) sb.append(text)
        }
        return sb.toString()
    }

    /** 去掉空格与标点，只留文字和数字，用来判断两行是不是同一串字。 */
    private fun normalizeLine(text: String): String =
        text.filter { it.isLetterOrDigit() || it.code > 0x2E80 }.take(40)

    /** 正文画像：字号、主色、正文框。 */
    private data class BodyProfile(
        val size: Float,
        val argb: Int,
        val left: Float,
        val right: Float,
        val top: Float,
        val bottom: Float,
    ) {
        val width: Float get() = (right - left).coerceAtLeast(1f)
    }

    /** 一个字符的几何信息。 */
    private class CharPiece(
        val cp: Int,
        val space: Boolean,
        val x0: Float,
        val x1: Float,
        val y0: Float,
        val y1: Float,
        val h: Float,
        val argb: Int,
        val bold: Boolean,
    )

    /**
     * 收集「文字段」。
     *
     * 关键：**不能按 Line 收**。这本教材的页边批注与正文在同一基线上，MuPDF 会把它们
     * 合成一行（"表现出鲁" + "我父亲年事已高…"），行级 x 范围横跨整页，且字号取的是较大
     * 的那个，批注就再也分不出来了——这是前几版怎么调阈值都不对的原因。
     * 所以按字符之间的水平间隙切段：间隙超过 0.6 个字高就当成另一栏。
     */
    private fun collectLines(st: StructuredText): List<BlockInfo> {
        val result = ArrayList<BlockInfo>()
        val blocks = st.blocks ?: return result
        for (block in blocks) {
            for (line in block.lines ?: continue) {
                val pieces = ArrayList<CharPiece>()
                for (ch in line.chars ?: continue) {
                    val q = ch.quad ?: continue
                    val dx = q.ll_x - q.ul_x
                    val dy = q.ll_y - q.ul_y
                    pieces.add(
                        CharPiece(
                            cp = ch.c,
                            space = ch.isWhitespace,
                            x0 = minOf(q.ul_x, q.ll_x),
                            x1 = maxOf(q.ur_x, q.lr_x),
                            y0 = minOf(q.ul_y, q.ur_y),
                            y1 = maxOf(q.ll_y, q.lr_y),
                            h = sqrt(dx * dx + dy * dy),
                            argb = ch.argb,
                            bold = ch.flags and StructuredText.CHAR_FLAGS_BOLD != 0,
                        )
                    )
                }
                if (pieces.isEmpty()) continue
                // MuPDF 按绘制顺序返回字符，同一行里两栏的字符可能交错。
                // 先按 x 排成视觉顺序，再按间隙切——否则「上一字符的右边缘」根本不是左边那个字。
                pieces.sortBy { it.x0 }
                var start = -1
                for (i in pieces.indices) {
                    val p = pieces[i]
                    if (p.space) continue
                    if (start < 0) {
                        start = i
                        continue
                    }
                    val gap = p.x0 - pieces[i - 1].x1
                    val limit = maxOf(6f, 0.6f * p.h)
                    if (gap > limit) {
                        emitRun(result, pieces, start, i - 1)
                        start = i
                    }
                }
                if (start >= 0) emitRun(result, pieces, start, pieces.size - 1)
            }
        }
        return result
    }

    private fun emitRun(
        out: MutableList<BlockInfo>,
        pieces: List<CharPiece>,
        from: Int,
        to: Int,
    ) {
        if (to < from) return
        val text = StringBuilder()
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        val sizes = ArrayList<Float>()
        val colors = HashMap<Int, Int>()
        var bold = 0
        var n = 0
        for (k in from..to) {
            val p = pieces[k]
            if (p.space) {
                text.append(' ')
                continue
            }
            n++
            text.appendCodePoint(p.cp)
            if (p.h > 0.5f) sizes.add(p.h)
            if (p.x0 < minX) minX = p.x0
            if (p.y0 < minY) minY = p.y0
            if (p.x1 > maxX) maxX = p.x1
            if (p.y1 > maxY) maxY = p.y1
            colors[p.argb] = (colors[p.argb] ?: 0) + 1
            if (p.bold) bold++
        }
        if (n == 0 || maxX <= minX) return
        sizes.sort()
        val median = if (sizes.isEmpty()) 0f else sizes[sizes.size / 2]
        out.add(
            BlockInfo(
                text = text.toString(),
                x0 = minX,
                y0 = minY,
                x1 = maxX,
                y1 = maxY,
                charCount = n,
                lineCount = 1,
                medianSize = median,
                argb = colors.maxByOrNull { it.value }?.key ?: -0x1000000,
                boldRatio = bold.toFloat() / n,
            )
        )
    }

    private fun estimateBody(units: List<BlockInfo>): BodyProfile {
        if (units.isEmpty()) return BodyProfile(12f, -0x1000000, 0f, 0f, 0f, 0f)
        // 字号众数：按 0.5pt 分桶，用字数加权（正文行占的字符数最多）
        val sizeWeight = HashMap<Int, Int>()
        units.forEach { u ->
            val key = (u.medianSize * 2f).toInt()
            sizeWeight[key] = (sizeWeight[key] ?: 0) + u.charCount
        }
        val sizeKey = sizeWeight.maxByOrNull { it.value }?.key ?: 24
        val bodySize = sizeKey / 2f

        // 主色：同样按字数加权
        val colorWeight = HashMap<Int, Int>()
        units.forEach { u -> colorWeight[u.argb] = (colorWeight[u.argb] ?: 0) + u.charCount }
        val bodyColor = colorWeight.maxByOrNull { it.value }?.key ?: -0x1000000

        // 正文行：字号接近主体、颜色接近主色。用百分位而不是极值围框，避免一行异常把框撑大。
        val core = units.filter {
            it.medianSize >= bodySize * 0.88f && it.medianSize <= bodySize * 1.25f && it.argb == bodyColor
        }.ifEmpty { units }

        fun pct(values: List<Float>, p: Float): Float {
            if (values.isEmpty()) return 0f
            val sorted = values.sorted()
            val idx = ((sorted.size - 1) * p).toInt().coerceIn(0, sorted.size - 1)
            return sorted[idx]
        }

        return BodyProfile(
            size = bodySize,
            argb = bodyColor,
            left = pct(core.map { it.x0 }, 0.05f),
            right = pct(core.map { it.x1 }, 0.95f),
            top = pct(core.map { it.y0 }, 0.03f),
            bottom = pct(core.map { it.y1 }, 0.97f),
        )
    }

    /** 页面真实印刷区域（正文带），单位 pt。 */
    private data class InkBand(val left: Float, val right: Float, val top: Float, val bottom: Float)

    /** 一个「列」：横向上互相重叠的行归为一列。 */
    private class Column(val x0: Float, val x1: Float, val lines: List<BlockInfo>) {
        val chars: Int = lines.sumOf { it.charCount }
        val width: Float get() = x1 - x0
    }

    /**
     * 按 x 区间把行聚成列：与已有列横向重叠超过 35% 才算同一列，否则新开一列。
     *
     * 为什么这样能分出批注：批注行窄、靠边，与正文行在横向上完全不重叠，必然自成一列。
     * 双栏正文会聚成两列、字数相当，两列都会被当成正文（不会误砍）；只有「字数占比很小
     * 且明显窄」的列才当页边批注。
     */
    private fun bodyRegions(units: List<BlockInfo>, pageWidth: Float): List<FloatArray> {
        if (units.isEmpty()) return emptyList()
        val n = pageWidth.toInt() + 2
        if (n <= 2) return emptyList()
        val cover = IntArray(n)
        for (u in units) {
            val a = u.x0.toInt().coerceIn(0, n - 1)
            val b = u.x1.toInt().coerceIn(a, n - 1)
            for (k in a..b) cover[k]++
        }
        val maxC = cover.maxOrNull() ?: return emptyList()
        if (maxC <= 0) return emptyList()
        val threshold = maxC * 0.5f
        val gapTol = (pageWidth * 0.02f).toInt().coerceAtLeast(2)
        val out = ArrayList<FloatArray>(4)
        var k = 0
        while (k < n) {
            if (cover[k] < threshold) {
                k++
                continue
            }
            var lastOn = k
            var j = k
            while (j < n - 1) {
                j++
                if (cover[j] >= threshold) lastOn = j
                else if (j - lastOn > gapTol) break
            }
            if (lastOn - k > pageWidth * 0.15f) {
                out.add(floatArrayOf(k.toFloat(), lastOn.toFloat()))
            }
            k = lastOn + 1
        }
        return out
    }

    /** 这一段有多大比例落在正文区里。≥0.5 就当正文——压线的一律保留，宁可留批注不丢正文。 */
    private fun regionOverlap(u: BlockInfo, regions: List<FloatArray>): Float {
        if (regions.isEmpty()) return 1f
        var ov = 0f
        for (r in regions) ov += maxOf(0f, minOf(u.x1, r[1]) - maxOf(u.x0, r[0]))
        return ov / maxOf(u.width, 0.1f)
    }

    /**
     * 正文块的上下界。不用「列里最上一段/最下一段」——页眉和正文同列、段落尾行可能落在页顶，
     * 直接用极值会把边界拉到页顶页底。做法是：
     *   1) 先剔除字号明显偏小的段（页码、小字号脚注），只留接近正文字号的行；
     *   2) 以字数最多的段为种子，按行距向上/下扩展，行距突然变大的地方就是正文块的边。
     */
    /** 纯数字且不超过 4 位的短行，基本就是页码。 */
    private fun isPageNumber(text: String): Boolean {
        val v = text.trim().replace(" ", "")
        if (v.isEmpty() || v.length > 4) return false
        return v.all { it in '0'..'9' }
    }

    /**
     * 按行距把正文行切成若干纵向块，行距突然变大的地方就是块与块的分界。
     * 一页里「正文 + 词海拾贝 + 阅读鉴赏」这种混合版面，靠这个才不会把上半页当页眉删掉。
     */
    private fun verticalBlocks(lines: List<BlockInfo>, bodySize: Float): List<FloatArray> {
        val cand = lines.filter { it.medianSize >= bodySize * 0.95f }.sortedBy { it.y0 }
        if (cand.isEmpty()) return emptyList()
        val diffs = (1 until cand.size)
            .map { cand[it].y0 - cand[it - 1].y0 }
            .filter { it > 0f }
            .sorted()
        val pitch = if (diffs.isEmpty()) bodySize * 2f else diffs[diffs.size / 2]
        val limit = maxOf(pitch * 1.9f, bodySize * 1.6f)
        val out = ArrayList<FloatArray>()
        var start = 0
        for (i in 1 until cand.size) {
            if (cand[i].y0 - cand[i - 1].y0 > limit) {
                out.add(floatArrayOf(cand[start].y0, cand[i - 1].y1))
                start = i
            }
        }
        out.add(floatArrayOf(cand[start].y0, cand[cand.size - 1].y1))
        return out
    }

    private fun bodyRange(lines: List<BlockInfo>, bodySize: Float): Pair<Float, Float> {
        val cand = lines.filter { it.medianSize >= bodySize * 0.95f }.sortedBy { it.y0 }
        if (cand.isEmpty()) return 0f to 0f
        val diffs = (1 until cand.size)
            .map { cand[it].y0 - cand[it - 1].y0 }
            .filter { it > 0f }
            .sorted()
        val pitch = if (diffs.isEmpty()) bodySize * 2f else diffs[diffs.size / 2]
        val limit = (pitch * 1.6f).coerceAtLeast(bodySize * 1.2f)
        var lo = cand.indices.maxByOrNull { cand[it].charCount } ?: 0
        var hi = lo
        while (lo > 0 && cand[lo].y0 - cand[lo - 1].y0 <= limit) lo--
        while (hi < cand.size - 1 && cand[hi + 1].y0 - cand[hi].y0 <= limit) hi++
        return cand[lo].y0 to cand[hi].y1
    }

    /**
     * 用像素墨迹投影找正文带。这是 k2pdfopt 的核心套路（它整套都是位图分析）：
     * 把页面渲染成灰度图，统计每列/每行的墨迹量，找出最长的那一段连续有墨区域。
     * 与纯文字分析相比，它不需要文字层，也不会被「block 跨满整页」骗到。
     */
    private fun inkBand(page: Page, rect: Rect): InkBand? {
        val pageWidth = (rect.x1 - rect.x0).coerceAtLeast(1f)
        val pageHeight = (rect.y1 - rect.y0).coerceAtLeast(1f)
        val scale = (640f / pageWidth).coerceIn(0.25f, 2f)
        val pix = page.toPixmap(Matrix.Scale(scale), ColorSpace.DeviceGray, false)
        try {
            val w = pix.width
            val h = pix.height
            if (w < 40 || h < 40) return null
            val stride = pix.stride
            val comps = pix.numberOfComponents.coerceAtLeast(1)
            val samples = pix.samples ?: return null

            var step = 1
            while (w / step > 900 || h / step > 1200) step++

            val colInk = IntArray(w)
            val rowInk = IntArray(h)
            var y = 0
            while (y < h) {
                val rowBase = y * stride
                var x = 0
                while (x < w) {
                    val v = samples[rowBase + x * comps].toInt() and 0xFF
                    if (v < 170) {
                        colInk[x]++
                        rowInk[y]++
                    }
                    x += step
                }
                y += step
            }

            val cMax = colInk.maxOrNull() ?: return null
            if (cMax <= 0) return null
            val colRun = longestRun(colInk, (cMax * 0.10f).toInt(), (w * 0.02f).toInt().coerceAtLeast(2))
                ?: return null
            // 栏带太窄，说明没找到可靠的版心，宁可不用
            if (colRun.last - colRun.first < w * 0.20f) return null

            // 行方向只看正文栏带内的墨迹，避免页眉页脚的整行墨迹把范围拉满
            val rowInkBand = IntArray(h)
            y = 0
            while (y < h) {
                val rowBase = y * stride
                var sum = 0
                var x = colRun.first
                while (x <= colRun.last) {
                    val v = samples[rowBase + x * comps].toInt() and 0xFF
                    if (v < 170) sum++
                    x += step
                }
                rowInkBand[y] = sum
                y += step
            }
            val rMax = rowInkBand.maxOrNull() ?: return null
            if (rMax <= 0) return null
            val rowRun = longestRun(rowInkBand, (rMax * 0.06f).toInt(), (h * 0.01f).toInt().coerceAtLeast(2))
                ?: return null

            val bandLeft = rect.x0 + colRun.first / scale
            val bandRight = rect.x0 + colRun.last / scale
            val bandTop = rect.y0 + rowRun.first / scale
            val bandBottom = rect.y0 + rowRun.last / scale
            if (bandRight - bandLeft < pageWidth * 0.15f) return null
            if (bandBottom - bandTop < pageHeight * 0.10f) return null
            return InkBand(bandLeft, bandRight, bandTop, bandBottom)
        } finally {
            runCatching { pix.destroy() }
        }
    }

    /** 找出最长的一段连续有墨区间，允许跨过 [mergeGap] 像素以内的空隙。 */
    private fun longestRun(ink: IntArray, threshold: Int, mergeGap: Int): IntRange? {
        val thr = threshold.coerceAtLeast(1)
        var best: IntRange? = null
        var i = 0
        while (i < ink.size) {
            if (ink[i] <= thr) {
                i++
                continue
            }
            val start = i
            var last = i
            var j = i
            while (j < ink.size) {
                if (ink[j] > thr) {
                    last = j
                } else if (j - last > mergeGap) {
                    break
                }
                j++
            }
            val run = start..last
            if (best == null || (run.last - run.first) > (best.last - best.first)) best = run
            i = last + 1
        }
        return best
    }

    /**
     * 用「行」拼回正文。批注、页眉丢掉；脚注移到末尾加标记。
     * 段落还原靠三条：行距突然变大、上一行是短行、上一行以句末标点结束。
     */
    private fun bodyTextOf(units: List<BlockInfo>, pageHeight: Float): String {
        val kept = units.filter { it.label == "正文" || it.label == "待定" }
        if (kept.isEmpty()) return ""
        val footnotes = units.filter { it.label == "脚注" }

        val ordered = kept.sortedWith(compareBy({ it.y0 }, { it.x0 }))
        // 用分位数而不是最大/最小值定版心边界：只要有一行跑出正文区（并进来的批注、
        // 装饰框），用最大值就会把版心拉宽，于是每行都显得"没写满"，全被当成段末行。
        val xs1 = ordered.map { it.x1 }.sorted()
        val xs0 = ordered.map { it.x0 }.sorted()
        val bodyRight = xs1[(xs1.size * 0.8f).toInt().coerceIn(0, xs1.size - 1)]
        val bodyLeft = xs0[(xs0.size * 0.1f).toInt().coerceIn(0, xs0.size - 1)]
        val bodyWidth = (bodyRight - bodyLeft).coerceAtLeast(1f)
        // 行距（基线间距）必须从本页实测，不能拿字号当尺子：有的书行距 23.5pt、
        // 字号只有 11pt，用「间隙 > 1.8×字号」会判定每一行都是新段落，
        // 于是整段话被逐行折断（昆虫记第 8 页就是这样）。
        val pitch = run {
            val gaps = ordered.zipWithNext { a, b -> b.y0 - a.y0 }
                .filter { it > 0.5f }.sorted()
            if (gaps.isEmpty()) 0f else gaps[gaps.size / 2]
        }
        val sizes = ordered.map { it.medianSize }.sorted()
        val bodySize = sizes[sizes.size / 2]
        val gapLimit = maxOf(pitch * 1.55f, bodySize * 1.35f)

        val sb = StringBuilder()
        var prev: BlockInfo? = null
        for (u in ordered) {
            val line = clean(u.text)
            if (line.isEmpty()) continue
            val p = prev
            if (p == null) {
                sb.append(line)
            } else {
                val gap = u.y0 - p.y1
                // 段落判据只有一条：上一行没有写满版心。短行 = 段末行，这是书籍排版的硬规矩。
                // 以前按「句末标点就断段」，等于把每个句子都变成一段：250 字的文章被切成
                // 十几个短段，每段还要缩进两字、每行都当段末不拉伸——排出来当然"长长短短"。
                // 另外中文段首缩进两字，所以下一行开头明显缩进也说明是新段落。
                val prevShort = p.x1 < bodyRight - 1.6f * p.height
                val indented = u.x0 > bodyLeft + 1.2f * u.height
                val newPara = prevShort || indented || gap > gapLimit
                if (newPara) {
                    sb.append('\n')
                } else if (needsSpace(p.text, line)) {
                    sb.append(' ')
                }
                sb.append(line)
            }
            prev = u
        }

        // 分页符不能当段落换行：书里绝大多数页是「一句话没说完就翻页」，
        // 每页末尾都插换行，重排后会被拆成一个个假段落（每页开头都缩进、每页都短）。
        // 只有本页最后一行确实没写满（真段末）时才留一个换行。
        val endedShort = prev != null && prev.x1 < bodyRight - 1.6f * prev.height
        while (sb.isNotEmpty() && sb[sb.length - 1] == '\n') sb.setLength(sb.length - 1)

        if (footnotes.isNotEmpty()) {
            sb.append('\n')
            footnotes.sortedWith(compareBy({ it.y0 }, { it.x0 })).forEach {
                val line = clean(it.text)
                if (line.isNotEmpty()) sb.append("〔注〕").append(line).append('\n')
            }
        }
        val body = sb.toString().trimEnd()
        // 页末是真段末，才留一个换行；否则直接和下一页第一行接上（分页 = 折行）。
        return if (endedShort && body.isNotEmpty()) "$body\n" else body
    }

    private fun needsSpace(prev: String, next: String): Boolean {
        val a = prev.trimEnd().lastOrNull() ?: return false
        val b = next.trimStart().firstOrNull() ?: return false
        return a.code < 128 && b.code < 128 && a.isLetterOrDigit() && b.isLetterOrDigit()
    }

    private fun clean(text: String): String =
        text.replace('\u00A0', ' ').replace(Regex("[ ]{2,}"), " ").trim()

    private fun describe(
        units: List<BlockInfo>,
        regions: List<FloatArray>,
        blockCount: Int,
        bodySize: Float,
        band: InkBand?,
        bandError: Throwable?,
        pageWidth: Float,
        pageHeight: Float,
        bodyText: String,
    ): String {
        if (units.isEmpty()) return "没有可分析的文字行"
        val sb = StringBuilder()
        sb.append("页面 ${pageWidth.toInt()}×${pageHeight.toInt()}pt，共 ${units.size} 行\n")
        sb.append(
            "字号画像：${"%.1f".format(bodySize)}；正文区 ${regions.size} 个；" +
                "正文块 $blockCount 个\n"
        )
        regions.forEachIndexed { i, r ->
            val covered = units.filter { it.x0 >= r[0] - 1f && it.x1 <= r[1] + 1f }
            val pct = ((r[1] - r[0]) / pageWidth * 100f).toInt()
            sb.append(
                "正文区 ${i + 1}：x ${r[0].toInt()}–${r[1].toInt()}（$pct% 页宽）" +
                    " · ${covered.size} 行 · ${covered.sumOf { it.charCount }} 字\n"
            )
        }
        if (band != null) {
            sb.append(
                "墨迹带：x ${band.left.toInt()}–${band.right.toInt()}" +
                    " / y ${band.top.toInt()}–${band.bottom.toInt()}（仅作参考）\n"
            )
        } else {
            sb.append("墨迹带：没取到（${bandError?.let { "${it.javaClass.simpleName}: ${it.message}" } ?: "结果为空"}）\n")
        }
        sb.append("\n")
        val counts = units.groupingBy { it.label }.eachCount()
        sb.append(
            "行数：正文 ${counts["正文"] ?: 0} / 批注 ${counts["批注"] ?: 0} / " +
                "页眉 ${counts["页眉"] ?: 0} / 脚注 ${counts["脚注"] ?: 0} / " +
                "页码 ${counts["页码"] ?: 0} / 碎片 ${counts["丢弃"] ?: 0}\n"
        )
        val odd = units.filter { it.label != "正文" }.sortedByDescending { it.charCount }.take(10)
        if (odd.isEmpty()) {
            sb.append("\n没有判出非正文行——这一页是纯正文。\n")
        } else {
            sb.append("\n被判为非正文的行（最多 10 条）：\n")
            odd.forEach { u ->
                sb.append(
                    "　[${u.label}] x ${u.x0.toInt()}–${u.x1.toInt()} y ${u.y0.toInt()} " +
                        "字 ${"%.1f".format(u.medianSize)} ${u.charCount}字 " +
                        u.text.replace(Regex("[\\s]+"), " ").take(16) + "\n"
                )
            }
        }
        sb.append("\n本页正文 ${bodyText.count { !it.isWhitespace() }} 字")
        return sb.toString()
    }

    // ---------------------------------------------------------------- 目录 / 章节

    /**
     * 扫前 40 页找目录页并抽出「标题 + 印刷页码」。
     * 返回 (条目, 最后一个目录页下标)；没找到目录时返回 (空, -1)。
     */
    fun tocEntries(maxScan: Int = 40): Pair<List<TocEntry>, Int> {
        val out = ArrayList<TocEntry>()
        var lastToc = -1
        for (i in 0 until minOf(pageCount, maxScan)) {
            val layout = runCatching { analyze(i, withInk = false) }.getOrNull() ?: continue
            val rows = layout.blocks
            if (rows.isEmpty()) continue
            val joined = rows.joinToString("") { it.text }
            val digitEnd = rows.count { Regex("[0-9]{1,4}$").containsMatchIn(it.text.trim()) }
            val isToc = joined.contains("目录") ||
                (rows.size >= 5 && digitEnd >= 5 && digitEnd * 100 / rows.size >= 45)
            if (!isToc) continue
            out += parseToc(rows)
            lastToc = i
            if (out.size > 300) break
        }
        return out to lastToc
    }

    /**
     * 用目录标题反查正文页，得到「印刷页码 → PDF 页序」的偏移。
     * 比找页脚数字可靠：有的书正文页根本没有印刷页码。
     */
    fun anchorOffset(entries: List<TocEntry>, fromPage: Int): Pair<Int, Int>? {
        for (e in entries.take(8)) {
            val want = e.title.replace(Regex("[\\s\u3000]"), "")
            if (want.length < 3) continue
            val probe = want.take(8)
            for (i in fromPage until minOf(pageCount, fromPage + 90)) {
                val layout = runCatching { analyze(i, withInk = false) }.getOrNull() ?: continue
                val text = layout.blocks.joinToString("") { it.text }
                    .replace(Regex("[\\s\u3000]"), "")
                if (text.contains(probe)) return i to (i - (e.printedPage - 1))
            }
        }
        return null
    }

    private fun stripLeaders(t: String): String = t
        .replace(Regex("[\\s.\u00b7\u2026\uff0e\u30fb/|]+$"), "")
        .replace(Regex("^[\\s/|\u30fb]+"), "")
        .trim()

    /** 兼容三种目录排法：行尾带页码 / 页码单独一行（右对齐或上方）。 */
    private fun parseToc(rows: List<BlockInfo>): List<TocEntry> {
        val out = ArrayList<TocEntry>()
        val ys = ArrayList<Float>()
        val used = BooleanArray(rows.size)
        val tail = Regex("^(.*?)[\\s.\u00b7\u2026\uff0e\u30fb/|]*([0-9]{1,4})$")

        for ((i, r) in rows.withIndex()) {
            val t = r.text.replace('\u3000', ' ').trim()
            if (t.length < 3) continue
            val m = tail.matchEntire(t) ?: continue
            val title = stripLeaders(m.groupValues[1])
            if (title.length < 2 || title.none { it.code in 0x4E00..0x9FFF }) continue
            val page = m.groupValues[2].toIntOrNull() ?: continue
            out += TocEntry(title, page)
            ys += r.y0
            used[i] = true
        }
        for ((i, r) in rows.withIndex()) {
            if (used[i]) continue
            val t = r.text.trim()
            if (!Regex("[0-9]{1,4}").matches(t)) continue
            val page = t.toIntOrNull() ?: continue
            var best = -1
            var bestDy = 9f
            for ((j, cand) in rows.withIndex()) {
                if (j == i || used[j]) continue
                val title = stripLeaders(cand.text)
                if (title.length < 2 || title.none { it.code in 0x4E00..0x9FFF }) continue
                if (tail.matchEntire(title) != null) continue
                val dy = kotlin.math.abs(cand.y0 - r.y0)
                if (dy < bestDy) {
                    bestDy = dy
                    best = j
                }
            }
            if (best >= 0) {
                out += TocEntry(stripLeaders(rows[best].text), page)
                ys += rows[best].y0
                used[best] = true
                used[i] = true
            }
        }
        val order = out.indices.sortedBy { ys[it] }
        return order.map { out[it] }
    }

    override fun close() {
        runCatching { doc.destroy() }
    }

    companion object {
        private const val TERMINALS = "。！？…；：!?;:」』”’）)"

        /**
         * 第二个参数是 MuPDF 的 magic（"PDF"/"EPUB"…），传 null 表示按内容自动识别。
         * 之前误传 "application/pdf"（那是 MIME 类型），会被当作文件魔数解析，是崩溃的可疑原因之一。
         */
        fun open(path: String): MupdfBook? = runCatching {
            MupdfBook(Document.openDocument(path, null as String?))
        }.getOrNull()
    }
}
