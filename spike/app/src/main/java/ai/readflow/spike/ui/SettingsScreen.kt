package ai.readflow.spike.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.readflow.spike.ai.AiClient
import ai.readflow.spike.ai.AiErrors
import ai.readflow.spike.ai.AiSelfTest
import ai.readflow.spike.ai.AiSettings
import kotlinx.coroutines.launch

private val S_INK = Rf.ink
private val S_MUTED = Rf.muted
private val S_BLUE = Rf.accent
private val S_GREEN = Color(0xFF1E6B3A)
private val S_RED = Color(0xFFA82A1E)

/**
 * 模型接口设置。
 *
 * key 输入框只显示掩码；存的时候用 AndroidKeystore 加密，
 * 界面上只回显「已保存」，不会把明文再读回来显示。
 */
@Composable
fun SettingsScreen(onExit: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved = remember { AiSettings.load(context) }
    var baseUrl by remember { mutableStateOf(saved.baseUrl) }
    var model by remember { mutableStateOf(saved.model) }
    var key by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var diag by remember { mutableStateOf<List<String>>(emptyList()) }
    val hasKey = saved.key.isNotBlank()
    var fontSp by remember { mutableStateOf(ai.readflow.spike.reader.ReaderPrefs.fontSp(context)) }

    Column(
        Modifier.fillMaxSize().background(Rf.paper).verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp, vertical = 20.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("设置", fontSize = 24.sp, color = S_INK)
            TextButton(onClick = onExit) { Text("返回", fontSize = 15.sp) }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "支持任何 OpenAI 兼容端点（DeepSeek / Kimi / 智谱 / 本地 Ollama）。\n" +
                "DeepSeek 的 Base URL 是 https://api.deepseek.com（不带 /v1 也行）。\n" +
                "key 只存在这台机器上，用系统密钥库加密，不写日志。",
            fontSize = 13.sp,
            color = S_MUTED,
        )
        Spacer(Modifier.height(20.dp))

        Text("阅读字号", fontSize = 18.sp, color = S_INK)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ai.readflow.spike.reader.ReaderPrefs.CHOICES.forEach { size ->
                val selected = size == fontSp
                Button(
                    onClick = {
                        fontSp = size
                        ai.readflow.spike.reader.ReaderPrefs.setFontSp(context, size)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (selected) S_BLUE else Color(0xFFEDEDE8),
                        contentColor = if (selected) Color.White else S_INK,
                    ),
                    modifier = Modifier.height(48.dp),
                ) { Text("$size", fontSize = 16.sp) }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "示例：孩子读书时看到的就是这个大小",
            fontSize = fontSp.sp,
            color = S_INK,
        )
        Spacer(Modifier.height(20.dp))

        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it },
            label = { Text("Base URL") },
            placeholder = { Text(AiSettings.DEFAULT_BASE) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "实际请求：${AiClient.endpointFor(baseUrl)}",
            fontSize = 12.sp,
            color = S_MUTED,
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = model,
            onValueChange = { model = it },
            label = { Text("模型名") },
            placeholder = { Text(AiSettings.DEFAULT_MODEL) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "DeepSeek 填 deepseek-flash（便宜）或 deepseek-v4-pro；旧的 deepseek-chat 已下线。",
            fontSize = 12.sp,
            color = S_MUTED,
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = key,
            onValueChange = { key = it },
            label = { Text(if (hasKey) "API Key（已保存，留空则不修改）" else "API Key") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = {
                    val cfg = AiSettings.Config(baseUrl, model, if (key.isBlank()) saved.key else key)
                    message = runCatching {
                        AiSettings.save(context, cfg)
                        "已保存"
                    }.getOrElse { "保存失败：${it.javaClass.simpleName} ${it.message ?: ""}" }
                    if (message == "已保存") key = ""
                },
                colors = ButtonDefaults.buttonColors(containerColor = S_BLUE),
                modifier = Modifier.height(50.dp),
            ) { Text("保存", fontSize = 16.sp) }

            Button(
                onClick = {
                    val cfg = AiSettings.Config(baseUrl, model, if (key.isBlank()) saved.key else key)
                    AiSettings.save(context, cfg)
                    testing = true
                    message = "正在测试…"
                    scope.launch {
                        val r = runCatching {
                            AiClient.chat(
                                cfg,
                                system = "只回复两个字：正常",
                                user = "连接测试",
                                maxTokens = 16,
                                jsonMode = false,
                            )
                        }
                        testing = false
                        message = r.fold(
                            onSuccess = { "连接正常，模型回复：${it.trim().take(30)}" },
                            onFailure = { AiErrors.detail(it, AiClient.endpointFor(baseUrl)) },
                        )
                    }
                },
                enabled = !testing,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E6B45)),
                modifier = Modifier.height(50.dp),
            ) { Text("测试连接", fontSize = 16.sp) }

            Button(
                onClick = {
                    val cfg = AiSettings.Config(baseUrl, model, if (key.isBlank()) saved.key else key)
                    testing = true
                    diag = listOf("自检中…")
                    scope.launch {
                        diag = AiSelfTest.run(context, cfg)
                        testing = false
                    }
                },
                enabled = !testing,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF5A4632)),
                modifier = Modifier.height(50.dp),
            ) { Text("环境自检", fontSize = 16.sp) }
        }

        if (diag.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            SelectionContainer {
                Column(Modifier.fillMaxWidth().background(Color(0xFFF0EFE9)).padding(12.dp)) {
                    diag.forEach { line ->
                        Text(line, fontSize = 13.sp, color = S_INK)
                        Spacer(Modifier.height(4.dp))
                    }
                }
            }
        }

        if (message.isNotBlank()) {
            Spacer(Modifier.height(14.dp))
            SelectionContainer {
            Text(
                message,
                fontSize = 14.sp,
                color = when {
                    message.startsWith("失败") || message.startsWith("保存失败") -> S_RED
                    message.startsWith("连接正常") || message == "已保存" -> S_GREEN
                    else -> S_MUTED
                },
            )
            }
        }

        Spacer(Modifier.height(26.dp))
        Text("现在用在哪", fontSize = 15.sp, color = S_INK)
        Spacer(Modifier.height(6.dp))
        Text(
            "1) 导入 PDF 时按语义切段（失败自动退回规则切分）\n" +
                "2) 第一次读某一段时生成 5 道理解题\n" +
                "3) 同时挑出 8 个词语做四选一",
            fontSize = 13.sp,
            color = S_MUTED,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "生成的题目会存进这本书，同一段不会再花钱。",
            fontSize = 13.sp,
            color = S_MUTED,
        )
        Spacer(Modifier.height(28.dp))
    }
}
