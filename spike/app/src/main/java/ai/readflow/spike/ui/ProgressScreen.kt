package ai.readflow.spike.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.readflow.spike.train.ReadingRecord
import ai.readflow.spike.train.SessionStore
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.max

private val P_INK = Color(0xFF111111)
private val P_PAPER = Color(0xFFF6F5F0)
private val P_CARD = Color(0xFFFFFFFF)
private val P_MUTED = Rf.muted
private val P_BLUE = Rf.accent
private val P_RULE = Color(0xFFD8D6CE)

/**
 * 成长：只跟自己的历史比。
 *
 * 这里刻意不出现「超过同龄人」「排名」这类东西——一旦有了横向比较，
 * 孩子读得慢就会变成「我比别人差」，而慢本身是可以练的。
 */
@Composable
fun ProgressScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val records = remember(tick) { SessionStore.all(context) }
    val days = remember(tick) { SessionStore.dailyChars(context, 7) }
    val streak = remember(tick) { SessionStore.streakDays(context) }

    Surface(color = P_PAPER, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Row(
                Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, top = 18.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("成长", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = P_INK)
                Spacer(Modifier.width(14.dp))
                Text("只跟你自己比", fontSize = 15.sp, color = P_MUTED)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onBack) { Text("返回", fontSize = 17.sp, color = P_BLUE) }
            }

            if (records.isEmpty()) {
                CardBox {
                    Text("还没有记录", fontSize = 22.sp, color = P_INK, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "读完一段、做完测试，这里就会长出你的第一条。",
                        fontSize = 17.sp,
                        color = P_MUTED,
                        lineHeight = 26.sp,
                    )
                }
                return@Column
            }

            TodayCard(records, streak)
            WeekChart(days)
            SpeedCard(records)
            QuizCard(records)
            TotalCard(records)
            BookProgressCard(records)
            CompareCard(records)
            MistakeCard(records)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun TodayCard(records: List<ReadingRecord>, streak: Int) {
    val today = LocalDate.now()
    val todays = records.filter { it.day == today }
    val chars = todays.sumOf { it.charCount }
    val minutes = todays.sumOf { it.activeMs } / 60_000.0
    val units = todays.map { it.bookId + "#" + it.unitIndex }.distinct().size

    CardBox {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                if (chars > 0) "$chars" else "0",
                fontSize = 46.sp,
                color = P_INK,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.width(8.dp))
            Text("字 · 今天", fontSize = 17.sp, color = P_MUTED)
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    if (streak > 0) "连续 $streak 天" else "今天开个头",
                    fontSize = 18.sp,
                    color = if (streak > 0) P_BLUE else P_MUTED,
                )
                Text(
                    if (minutes >= 1.0) String.format(java.util.Locale.US, "%.0f 分钟 · %d 段", minutes, units)
                    else "还没开始读",
                    fontSize = 15.sp,
                    color = P_MUTED,
                )
            }
        }
    }
}

@Composable
private fun WeekChart(days: List<Pair<LocalDate, Int>>) {
    val maxChars = max(1, days.maxOfOrNull { it.second } ?: 1)
    CardBox {
        Text("最近 7 天", fontSize = 17.sp, color = P_INK, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Canvas(Modifier.fillMaxWidth().height(120.dp)) {
            val n = days.size
            val slot = size.width / n
            val barW = slot * 0.52f
            days.forEachIndexed { i, (_, chars) ->
                val h = (chars.toFloat() / maxChars) * (size.height - 6f)
                val x = slot * i + (slot - barW) / 2f
                if (chars > 0) {
                    drawRect(
                        color = P_BLUE,
                        topLeft = Offset(x, size.height - h),
                        size = Size(barW, h),
                    )
                } else {
                    // 空的一天画一条底线，让「断了」看得见
                    drawRect(
                        color = P_RULE,
                        topLeft = Offset(x, size.height - 3f),
                        size = Size(barW, 3f),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            days.forEach { (d, _) ->
                Text(
                    DateTimeFormatter.ofPattern("M/d").format(d),
                    fontSize = 12.sp,
                    color = P_MUTED,
                )
            }
        }
        val best = days.maxOfOrNull { it.second } ?: 0
        Spacer(Modifier.height(8.dp))
        Text("最多的一天 $best 字", fontSize = 14.sp, color = P_MUTED)
    }
}

@Composable
private fun SpeedCard(records: List<ReadingRecord>) {
    val recent = records.filter { it.charCount > 30 && it.activeMs > 0 }.takeLast(12)
    if (recent.size < 2) return
    val values = recent.map { it.speedCpm.toFloat() }
    val lo = values.min()
    val hi = values.max()
    val mid = values.sorted()[values.size / 2]

    CardBox {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("阅读速度", fontSize = 17.sp, color = P_INK, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(
                String.format(java.util.Locale.US, "中位 %.0f 字/分", mid),
                fontSize = 16.sp,
                color = P_BLUE,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text("最近 ${recent.size} 次", fontSize = 13.sp, color = P_MUTED)
        Spacer(Modifier.height(8.dp))
        Canvas(Modifier.fillMaxWidth().height(110.dp)) {
            val span = (hi - lo).coerceAtLeast(1f)
            val stepX = if (recent.size > 1) size.width / (recent.size - 1) else size.width
            fun yOf(v: Float) = size.height - 6f - ((v - lo) / span) * (size.height - 12f)
            for (i in 0 until recent.size - 1) {
                drawLine(
                    color = P_BLUE,
                    start = Offset(stepX * i, yOf(values[i])),
                    end = Offset(stepX * (i + 1), yOf(values[i + 1])),
                    strokeWidth = 3f,
                    cap = StrokeCap.Round,
                )
            }
            values.forEachIndexed { i, v ->
                drawCircle(color = P_BLUE, radius = 5f, center = Offset(stepX * i, yOf(v)))
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(String.format(java.util.Locale.US, "%.0f", lo), fontSize = 12.sp, color = P_MUTED)
            Text("最近最低 / 最高", fontSize = 12.sp, color = P_MUTED)
            Text(String.format(java.util.Locale.US, "%.0f", hi), fontSize = 12.sp, color = P_MUTED)
        }
    }
}

@Composable
private fun QuizCard(records: List<ReadingRecord>) {
    val tested = records.filter { it.hasQuiz }
    if (tested.isEmpty()) return
    val recent = tested.takeLast(10)
    val avg = recent.sumOf { it.quizRate } / recent.size

    CardBox {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("理解正确率", fontSize = 17.sp, color = P_INK, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(
                String.format(java.util.Locale.US, "%.0f%%", avg * 100),
                fontSize = 26.sp,
                color = P_BLUE,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text("最近 ${recent.size} 次测试的平均", fontSize = 13.sp, color = P_MUTED)
        Spacer(Modifier.height(10.dp))
        Canvas(Modifier.fillMaxWidth().height(90.dp)) {
            val n = recent.size
            val slot = size.width / n
            val barW = slot * 0.5f
            recent.forEachIndexed { i, r ->
                val h = (r.quizRate.coerceIn(0.0, 1.0) * size.height).toFloat()
                drawRect(
                    color = if (r.quizRate >= 0.8) P_BLUE else P_MUTED,
                    topLeft = Offset(slot * i + (slot - barW) / 2f, size.height - h),
                    size = Size(barW, h),
                )
            }
        }
    }
}

@Composable
private fun TotalCard(records: List<ReadingRecord>) {
    val units = records.map { it.bookId + "#" + it.unitIndex }.distinct().size
    val chars = records.sumOf { it.charCount }
    val minutes = records.sumOf { it.activeMs } / 60_000.0
    val books = records.map { it.bookId }.distinct().size

    CardBox {
        Text("累计", fontSize = 17.sp, color = P_INK, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Stat("$books", "本")
            Stat("$units", "段")
            Stat(if (chars >= 10000) String.format(java.util.Locale.US, "%.1f", chars / 10000.0) else "$chars",
                if (chars >= 10000) "万字" else "字")
            Stat(if (minutes >= 60) String.format(java.util.Locale.US, "%.1f", minutes / 60.0) else String.format(java.util.Locale.US, "%.0f", minutes),
                if (minutes >= 60) "小时" else "分钟")
        }
    }
}

@Composable
private fun Stat(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 30.sp, color = P_INK, fontWeight = FontWeight.Bold)
        Text(label, fontSize = 14.sp, color = P_MUTED)
    }
}

@Composable
private fun CardBox(content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 8.dp)
            .border(1.2.dp, P_RULE, RoundedCornerShape(12.dp))
            .background(P_CARD, RoundedCornerShape(12.dp))
            .padding(18.dp),
    ) {
        Column(Modifier.fillMaxWidth()) { content() }
    }
}

/**
 * 每本书读到哪儿了。
 * 只显示开过头的书；进度用「记录过的段去重」估，不读 finishedCount，
 * 因为重新分段后那个值会过期。
 */
@Composable
private fun BookProgressCard(records: List<ReadingRecord>) {
    if (records.isEmpty()) return
    val books = records.groupBy { it.bookId }
    CardBox {
        Text("每本书的进度", fontSize = 17.sp, color = P_INK, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        books.entries
            .sortedByDescending { e -> e.value.maxOf { it.at } }
            .take(4)
            .forEach { (_, rs) ->
                val title = rs.maxByOrNull { it.at }?.bookTitle ?: ""
                val done = rs.map { it.unitIndex }.distinct().size
                val last = rs.maxByOrNull { it.at }
                Text(title, fontSize = 16.sp, color = P_INK, maxLines = 1)
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.weight(1f).height(8.dp).background(
                            Color(0xFFE4E4DE),
                            androidx.compose.foundation.shape.RoundedCornerShape(4.dp),
                        ),
                    ) {
                        Box(
                            Modifier.fillMaxWidth((done / 20f).coerceIn(0.04f, 1f)).height(8.dp).background(
                                P_BLUE,
                                androidx.compose.foundation.shape.RoundedCornerShape(4.dp),
                            ),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Text("$done 段", fontSize = 14.sp, color = P_MUTED)
                }
                if (last != null) {
                    Text(
                        buildString {
                            append("最近一次：")
                            append(String.format(java.util.Locale.US, "%.0f", last.speedCpm))
                            append(" 字/分")
                            if (last.hasQuiz) {
                                append("，答对 ")
                                append(last.quizRight)
                                append("/")
                                append(last.quizTotal)
                            }
                        },
                        fontSize = 13.sp,
                        color = P_MUTED,
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
    }
}

/** 第一次 vs 最近 10 次：只跟自己比。 */
@Composable
private fun CompareCard(records: List<ReadingRecord>) {
    val timed = records.filter { it.speedCpm > 0 }.sortedBy { it.at }
    if (timed.size < 4) return
    val first = timed.take(3).map { it.speedCpm }.average()
    val recent = timed.takeLast(10).map { it.speedCpm }.average()
    val q = timed.filter { it.hasQuiz }
    val qFirst = if (q.size >= 4) q.take(3).map { it.quizRate }.average() else -1.0
    val qRecent = if (q.size >= 4) q.takeLast(10).map { it.quizRate }.average() else -1.0

    CardBox {
        Text("和刚开始比", fontSize = 17.sp, color = P_INK, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Text(
            "阅读速度：从 ${first.toInt()} 到 ${recent.toInt()} 字/分",
            fontSize = 17.sp,
            color = P_INK,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            if (qFirst >= 0) {
                "理解正确率：从 ${(qFirst * 100).toInt()}% 到 ${(qRecent * 100).toInt()}%"
            } else {
                "理解正确率：再多读几段就能看出变化"
            },
            fontSize = 17.sp,
            color = P_INK,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            if (recent > first + 5) {
                "最近十次的平均比开头快了 ${(recent - first).toInt()} 字/分。"
            } else {
                "速度还在波动，读得稳比读得快重要。"
            },
            fontSize = 14.sp,
            color = P_MUTED,
        )
    }
}

/** 错题与正确率：知道哪里卡住，比知道总分有用。 */
@Composable
private fun MistakeCard(records: List<ReadingRecord>) {
    val withQuiz = records.filter { it.hasQuiz }.sortedByDescending { it.at }
    if (withQuiz.isEmpty()) return
    val wrong = withQuiz.filter { it.quizRight < it.quizTotal }.take(4)
    val window = withQuiz.take(10)
    val rate = window.sumOf { it.quizRight }.toDouble() /
        window.sumOf { it.quizTotal }.coerceAtLeast(1)

    CardBox {
        Text("哪里卡住了", fontSize = 17.sp, color = P_INK, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Text(
            "最近 ${window.size} 次平均答对 ${(rate * 100).toInt()}%",
            fontSize = 16.sp,
            color = P_INK,
        )
        Spacer(Modifier.height(8.dp))
        if (wrong.isEmpty()) {
            Text("最近没有错题。", fontSize = 14.sp, color = P_MUTED)
        } else {
            wrong.forEach { r ->
                Text(
                    "${r.bookTitle} · ${r.unitTitle}　答对 ${r.quizRight}/${r.quizTotal}",
                    fontSize = 15.sp,
                    color = P_MUTED,
                    maxLines = 1,
                )
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}
