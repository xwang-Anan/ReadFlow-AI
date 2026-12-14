package ai.readflow.spike.core

/** 文本提取质量判定：中文 PDF 缺少 ToUnicode 映射时会出现大量私用区/替换字符。 */
object TextQuality {

    private val ASCII_PUNCT = ".,!?;:'\"()[]{}<>-–—/\\%+*=&@#\$^~|_".toSet()

    fun garbleRatio(text: String): Double {
        if (text.isBlank()) return 1.0
        var bad = 0
        var total = 0
        for (ch in text) {
            if (ch.isWhitespace()) continue
            total++
            if (!isExpected(ch)) bad++
        }
        return if (total == 0) 1.0 else bad.toDouble() / total
    }

    private fun isExpected(ch: Char): Boolean = when {
        ch in '\u4E00'..'\u9FFF' -> true          // CJK 基本区
        ch in '\u3400'..'\u4DBF' -> true          // 扩展 A
        ch in '0'..'9' -> true
        ch in 'a'..'z' -> true
        ch in 'A'..'Z' -> true
        ch in '\u3000'..'\u303F' -> true          // CJK 标点
        ch in '\uFF00'..'\uFFEF' -> true          // 全角字符
        ch in '\u2000'..'\u206F' -> true          // 通用标点
        ch in ASCII_PUNCT -> true
        ch.code in 0x20..0x7E -> true
        else -> false                              // 私用区、替换字符、控制符 → 判为乱码
    }

    fun verdict(ratio: Double): String = when {
        ratio >= 0.30 -> "疑似乱码（不可用）"
        ratio >= 0.10 -> "可能部分乱码（需人工确认）"
        else -> "正常"
    }
}
