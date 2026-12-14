package ai.readflow.spike.pdf

/**
 * 把 PDF 提取出来的原始文本整理成可重排的段落流。
 *
 * 做四件事，都是「不处理就会读起来很难受」的：
 * 1. 丢掉纯页码行；
 * 2. 丢掉在多页重复出现的短行（书眉、页脚、章节名）；
 * 3. 把被换行切断的句子接回去（PDF 的换行是排版换行，不是段落换行）；
 * 4. 段落之间保留空行。
 */
object TextCleaner {

    private val pageNumberOnly = Regex("^[-—–\\s]*(\\d{1,4}|[ivxlcIVXLC]{1,6})[-—–\\s]*$")

    private val terminalChars = charArrayOf(
        '。', '！', '？', '…', '」', '』', '）', ')', '"', '”', '!', '?', '.', '：', ':',
    )

    fun clean(pages: List<String>): String {
        val perPage = pages.map { page ->
            page.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        }

        // 统计短行在多页里出现的次数，用于识别书眉/页脚
        val frequency = HashMap<String, Int>()
        perPage.forEach { lines ->
            lines.asSequence()
                .filter { it.length <= 20 }
                .distinct()
                .forEach { line -> frequency[line] = (frequency[line] ?: 0) + 1 }
        }
        val repeatThreshold = maxOf(3, (perPage.size * 0.3).toInt())
        val repeated = frequency.filterValues { it >= repeatThreshold }.keys

        val sb = StringBuilder()
        var previousEndsSentence = true

        perPage.forEach { lines ->
            lines.forEach inner@{ line ->
                if (pageNumberOnly.matches(line)) {
                    previousEndsSentence = true
                    return@inner
                }
                if (line in repeated) {
                    return@inner
                }
                if (previousEndsSentence) {
                    if (sb.isNotEmpty()) sb.append("\n\n")
                    sb.append(line)
                } else {
                    sb.append(line)
                }
                previousEndsSentence = line.last() in terminalChars
            }
            // 跨页一律视作段落边界，避免两页首尾被粘成一句
            previousEndsSentence = true
        }

        return sb.toString()
    }

    /** 可读字数口径：汉字 + 字母 + 数字，与 TextMetrics 一致。 */
    fun readableChars(text: String): Int {
        var count = 0
        for (ch in text) {
            when {
                ch in '\u4E00'..'\u9FFF' -> count++
                ch in '\u3400'..'\u4DBF' -> count++
                ch in '0'..'9' -> count++
                ch in 'a'..'z' -> count++
                ch in 'A'..'Z' -> count++
            }
        }
        return count
    }
}
