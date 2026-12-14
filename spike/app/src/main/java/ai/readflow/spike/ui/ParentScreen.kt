package ai.readflow.spike.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.readflow.spike.library.Library
import ai.readflow.spike.train.PlanStore
import ai.readflow.spike.train.ReadingRecord
import ai.readflow.spike.train.SessionStore
import ai.readflow.spike.train.TrainingPlan
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * 家长模式。
 *
 * 只有三页，对应三件只有家长能做的事：
 * 看趋势（概览）、定目标（计划）、拿数据（导出）。
 * 孩子那边一切照旧，家长这边不做任何「改分数」的操作。
 */
private val PRE_PAPER = Rf.paper
private val PRE_INK = Rf.ink
private val PRE_MUTED = Rf.muted
private val PRE_BLUE = Rf.accent
private val PRE_GREEN = Color(0xFF2E7D32)
private val PRE_LINE = Color(0xFFE2DED4)
private val PRE_RED = Color(0xFFB3261E)

@Composable
fun ParentScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var tab by remember { mutableStateOf(0) }
    var records by remember { mutableStateOf(SessionStore.all(ctx)) }
    var plan by remember { mutableStateOf(PlanStore.load(ctx)) }

    Box(Modifier.fillMaxSize().background(PRE_PAPER)) {
        Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("家长", fontSize = 26.sp, fontWeight = FontWeight.Medium, color = PRE_INK)
                    Text("${records.size} 条阅读记录", fontSize = 13.sp, color = PRE_MUTED)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("概览", "计划", "数据").forEachIndexed { i, name ->
                        TextButton(onClick = { tab = i }) {
                            Text(
                                name,
                                fontSize = 16.sp,
                                color = if (tab == i) PRE_BLUE else PRE_MUTED,
                                fontWeight = if (tab == i) FontWeight.Medium else FontWeight.Normal,
                            )
                        }
                    }
                    TextButton(onClick = onBack) { Text("返回", fontSize = 15.sp, color = PRE_MUTED) }
                }
            }
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(PRE_LINE))
            Spacer(Modifier.height(14.dp))

            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                when (tab) {
                    0 -> OverviewTab(records, plan)
                    1 -> PlanTab(plan) { p ->
                        plan = p
                        PlanStore.save(ctx, p)
                    }
                    else -> DataTab(
                        records = records,
                        onCleared = { records = SessionStore.all(ctx) },
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 概览

private data class WeekStat(
    val speed: Double,
    val rate: Double,
    val chars: Int,
    val days: Int,
    val units: Int,
)

private fun weekOf(records: List<ReadingRecord>, from: Long, to: Long): WeekStat {
    val rs = records.filter { it.at >= from && it.at < to }
    val speeds = rs.filter { it.activeMs >= 20_000L }.map { it.speedCpm }.sorted()
    val speed = if (speeds.isEmpty()) 0.0 else speeds[speeds.size / 2]
    val graded = rs.filter { it.hasQuiz }
    val rate = if (graded.isEmpty()) -1.0
    else graded.sumOf { it.quizRight } * 1.0 / graded.sumOf { it.quizTotal }
    return WeekStat(speed, rate, rs.sumOf { it.charCount }, rs.map { it.day }.distinct().size, rs.size)
}

@Composable
private fun OverviewTab(records: List<ReadingRecord>, plan: TrainingPlan) {
    val now = remember(records) { System.currentTimeMillis() }
    val week = 7L * 24 * 3600 * 1000
    val thisWeek = remember(records) { weekOf(records, now - week, now) }
    val lastWeek = remember(records) { weekOf(records, now - 2 * week, now - week) }

    SectionTitle("本周")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Metric(
            "阅读速度",
            if (thisWeek.speed <= 0) "—" else "${thisWeek.speed.roundToInt()}",
            "字/分",
            delta(lastWeek.speed, thisWeek.speed),
            Modifier.weight(1f),
        )
        Metric(
            "理解正确率",
            if (thisWeek.rate < 0) "—" else "${(thisWeek.rate * 100).roundToInt()}",
            "%",
            delta(lastWeek.rate * 100, thisWeek.rate * 100),
            Modifier.weight(1f),
        )
    }
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Metric(
            "本周阅读量",
            if (thisWeek.chars <= 0) "—" else "${thisWeek.chars}",
            "字",
            delta(lastWeek.chars.toDouble(), thisWeek.chars.toDouble()),
            Modifier.weight(1f),
        )
        Metric(
            "坚持天数",
            "${thisWeek.days}",
            "/ ${plan.daysPerWeek} 天",
            if (thisWeek.days >= plan.daysPerWeek) "达成" else "差 ${plan.daysPerWeek - thisWeek.days} 天",
            Modifier.weight(1f),
        )
    }

    Spacer(Modifier.height(18.dp))
    SectionTitle("这周该注意什么")
    advice(thisWeek, lastWeek, plan).forEach { line ->
        Box(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
                .background(Color(0xFFF2F5F1), RoundedCornerShape(6.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Text(line, fontSize = 15.sp, color = PRE_INK, lineHeight = 24.sp)
        }
    }

    if (records.isEmpty()) {
        Spacer(Modifier.height(10.dp))
        Text(
            "还没有阅读记录。先让孩子在书架里读一段，这里才有东西可看。",
            fontSize = 14.sp,
            color = PRE_MUTED,
            lineHeight = 22.sp,
        )
    }
}

private fun delta(before: Double, after: Double): String {
    if (before <= 0.0 || after <= 0.0) return ""
    val d = (after - before) / before * 100
    return when {
        d >= 3 -> "↑ ${d.roundToInt()}%"
        d <= -3 -> "↓ ${(-d).roundToInt()}%"
        else -> "持平"
    }
}

private fun advice(w: WeekStat, last: WeekStat, plan: TrainingPlan): List<String> {
    if (w.units == 0) {
        return listOf("这一周还没有记录。先读一段，数据才有意义——哪怕只读一段也算一天。")
    }
    val out = mutableListOf<String>()
    if (w.days < plan.daysPerWeek) {
        out += "读了 ${w.days} 天，目标是 ${plan.daysPerWeek} 天。少的那几天比读得快更重要：连续性比强度更能拉动阅读能力。"
    } else {
        out += "本周 ${w.days} 天，目标 ${plan.daysPerWeek} 天，坚持度达标。"
    }
    if (w.speed > 0 && last.speed > 0) {
        val d = (w.speed - last.speed) / last.speed * 100
        when {
            d >= 8 -> out += "速度比上周快 ${d.roundToInt()}%（${w.speed.roundToInt()} 字/分）。要盯一下正确率有没有一起掉——掉了就说明是在「猜」，不是在「读」。"
            d <= -8 -> out += "速度比上周慢 ${(-d).roundToInt()}%。先确认是不是这几段明显变难了，别急着催。"
            else -> out += "速度和上周差不多（${w.speed.roundToInt()} 字/分），正常。"
        }
    }
    if (w.rate >= 0) {
        val pct = (w.rate * 100).roundToInt()
        when {
            pct < 60 -> out += "理解正确率 $pct%，偏低。建议读完让孩子先口头讲一遍「这段讲了什么」，再做题。"
            pct < 80 -> out += "理解正确率 $pct%，还有空间。错的多半是「推断」而不是「找原文」——可以问「作者没直说、但从哪里能看出来」。"
            else -> out += "理解正确率 $pct%，难度对他是合适的。可以试试把单段字数往上调一档。"
        }
    }
    return out
}

@Composable
private fun Metric(name: String, value: String, unit: String, sub: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .background(Color.White, RoundedCornerShape(8.dp))
            .border(1.dp, PRE_LINE, RoundedCornerShape(8.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(name, fontSize = 13.sp, color = PRE_MUTED)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, fontSize = 30.sp, color = PRE_INK, fontWeight = FontWeight.Medium)
            Spacer(Modifier.width(4.dp))
            Text(unit, fontSize = 13.sp, color = PRE_MUTED, modifier = Modifier.padding(bottom = 5.dp))
        }
        if (sub.isNotEmpty()) {
            Text(
                sub,
                fontSize = 13.sp,
                color = if (sub.startsWith("↑")) PRE_GREEN else if (sub.startsWith("↓")) PRE_RED else PRE_MUTED,
            )
        }
    }
}

// ---------------------------------------------------------------- 计划

@Composable
private fun PlanTab(plan: TrainingPlan, onChange: (TrainingPlan) -> Unit) {
    SectionTitle("训练计划")
    Text(
        "这三项会直接影响孩子那一侧：目标天数用于算完成度，单段字数用于导入新书时的默认分段。",
        fontSize = 14.sp,
        color = PRE_MUTED,
        lineHeight = 22.sp,
    )
    Spacer(Modifier.height(14.dp))

    Stepper(
        label = "每周目标",
        value = "${plan.daysPerWeek} 天",
        minusEnabled = plan.daysPerWeek > 1,
        onClickMinus = { onChange(plan.copy(daysPerWeek = (plan.daysPerWeek - 1).coerceIn(1, 7))) },
        onClickPlus = { onChange(plan.copy(daysPerWeek = (plan.daysPerWeek + 1).coerceIn(1, 7))) },
    )

    Stepper(
        label = "每天段数",
        value = "${plan.unitsPerDay} 段",
        minusEnabled = plan.unitsPerDay > 1,
        onClickMinus = { onChange(plan.copy(unitsPerDay = (plan.unitsPerDay - 1).coerceIn(1, 6))) },
        onClickPlus = { onChange(plan.copy(unitsPerDay = (plan.unitsPerDay + 1).coerceIn(1, 6))) },
    )

    Spacer(Modifier.height(17.dp))
    SectionTitle("单段字数")
    Text(
        "孩子每读一段的字数上限。太小读不出情节，太大一次坐不住。",
        fontSize = 14.sp,
        color = PRE_MUTED,
    )
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(250, 500, 800, 1100, 1500).forEach { n ->
            val on = plan.charsPerUnit == n
            TextButton(
                onClick = { onChange(plan.copy(charsPerUnit = n)) },
                colors = ButtonDefaults.textButtonColors(
                    containerColor = if (on) PRE_BLUE else Color.White,
                    contentColor = if (on) Color.White else PRE_INK,
                ),
                modifier = Modifier.border(1.dp, if (on) PRE_BLUE else PRE_LINE, RoundedCornerShape(6.dp)),
            ) { Text("$n", fontSize = 16.sp) }
        }
    }
}

@Composable
private fun Stepper(
    label: String,
    value: String,
    minusEnabled: Boolean,
    onClickMinus: () -> Unit,
    onClickPlus: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .background(Color.White, RoundedCornerShape(8.dp))
            .border(1.dp, PRE_LINE, RoundedCornerShape(8.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, fontSize = 16.sp, color = PRE_INK)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onClickMinus, enabled = minusEnabled) {
                Text("−", fontSize = 24.sp, color = if (minusEnabled) PRE_BLUE else PRE_LINE)
            }
            Text(value, fontSize = 18.sp, color = PRE_INK, modifier = Modifier.width(64.dp))
            TextButton(onClick = onClickPlus) { Text("＋", fontSize = 20.sp, color = PRE_BLUE) }
        }
    }
}

// ---------------------------------------------------------------- 数据

@Composable
private fun DataTab(records: List<ReadingRecord>, onCleared: () -> Unit) {
    val ctx = LocalContext.current
    var pendingJson by remember { mutableStateOf<String?>(null) }
    var askClear by remember { mutableStateOf(false) }
    var tip by remember { mutableStateOf("") }

    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val data = pendingJson
        if (uri != null && data != null) {
            val ok = runCatching {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(data.toByteArray()) }
            }.isSuccess
            tip = if (ok) "已导出" else "导出失败，换个位置再试"
        }
        pendingJson = null
    }

    SectionTitle("导出")
    Text(
        "把全部阅读记录、训练计划和书单导出成一个 JSON 文件。文件给你自己留档，也可以拿去给老师看。",
        fontSize = 14.sp,
        color = PRE_MUTED,
        lineHeight = 22.sp,
    )
    Spacer(Modifier.height(10.dp))
    Button(
        onClick = {
            pendingJson = exportJson(ctx)
            saver.launch("readflow-${java.time.LocalDate.now()}.json")
        },
        colors = ButtonDefaults.buttonColors(containerColor = PRE_BLUE),
    ) { Text("导出 JSON", fontSize = 16.sp) }
    if (tip.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        Text(tip, fontSize = 14.sp, color = PRE_MUTED)
    }

    Spacer(Modifier.height(22.dp))
    SectionTitle("数据概况")
    Text(
        "${records.size} 条记录" +
            if (records.isEmpty()) "" else "，从 ${records.minOf { it.day }} 到 ${records.maxOf { it.day }}",
        fontSize = 15.sp,
        color = PRE_INK,
    )

    Spacer(Modifier.height(22.dp))
    SectionTitle("清空")
    Text(
        "会删掉全部阅读记录（书和生字本不动）。这一步不可撤销。",
        fontSize = 14.sp,
        color = PRE_MUTED,
    )
    Spacer(Modifier.height(10.dp))
    TextButton(onClick = { askClear = true }) { Text("清空阅读记录", fontSize = 15.sp, color = PRE_RED) }

    if (askClear) {
        AlertDialog(
            onDismissRequest = { askClear = false },
            title = { Text("确定清空？") },
            text = { Text("${records.size} 条阅读记录会被永久删除，书和生字本不受影响。") },
            confirmButton = {
                TextButton(onClick = {
                    SessionStore.clear(ctx)
                    askClear = false
                    tip = "已清空"
                    onCleared()
                }) { Text("清空", color = PRE_RED) }
            },
            dismissButton = { TextButton(onClick = { askClear = false }) { Text("取消") } },
        )
    }
}

private fun exportJson(context: Context): String {
    val plan = PlanStore.load(context)
    val root = JSONObject()
    root.put("app", "ReadFlow Spike")
    root.put("exportedAt", java.time.Instant.now().toString())
    root.put(
        "plan",
        JSONObject()
            .put("daysPerWeek", plan.daysPerWeek)
            .put("unitsPerDay", plan.unitsPerDay)
            .put("charsPerUnit", plan.charsPerUnit),
    )
    val arr = JSONArray()
    SessionStore.all(context).forEach { r ->
        arr.put(
            JSONObject()
                .put("at", r.at)
                .put("day", r.day.toString())
                .put("book", r.bookTitle)
                .put("unit", r.unitTitle)
                .put("chapter", r.chapter)
                .put("ms", r.activeMs)
                .put("chars", r.charCount)
                .put("vocabRight", r.vocabRight)
                .put("vocabTotal", r.vocabTotal)
                .put("quizRight", r.quizRight)
                .put("quizTotal", r.quizTotal),
        )
    }
    root.put("records", arr)
    val books = JSONArray()
    Library.load(context).forEach { b ->
        books.put(JSONObject().put("title", b.title).put("units", b.units.size).put("done", b.finishedCount))
    }
    root.put("books", books)
    return root.toString(2)
}

// ---------------------------------------------------------------- 小部件

@Composable
private fun SectionTitle(text: String) {
    Text(text, fontSize = 17.sp, fontWeight = FontWeight.Medium, color = PRE_INK)
    Spacer(Modifier.height(8.dp))
}
