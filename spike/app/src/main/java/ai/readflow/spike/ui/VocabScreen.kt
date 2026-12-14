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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import ai.readflow.spike.dict.VocabBook

private val INK = Rf.ink
private val PAPER = Rf.paper
private val MUTED = Rf.muted
private val BLUE = Rf.accent
private val CARD = Color(0xFFF3F6F9)

/**
 * 生字本。列表就是「孩子自己攒出来的那本字典」。
 * 每条都记得它是在哪本书哪一段遇到的——复习时要能回到那句话。
 */
@Composable
fun VocabScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    var pendingDelete by remember { mutableStateOf<String?>(null) }
    val items = remember(refresh) { VocabBook.all(context) }

    Column(Modifier.fillMaxSize().background(PAPER).padding(horizontal = 24.dp, vertical = 18.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("生字本", fontSize = 28.sp, fontWeight = FontWeight.Medium, color = INK)
                Text(
                    if (items.isEmpty()) "长按阅读页里的字，查过的字会收到这里"
                    else "${items.size} 个字 · 读到生字时长按即可收录",
                    fontSize = 14.sp,
                    color = MUTED,
                )
            }
            TextButton(onClick = onBack) { Text("返回", fontSize = 15.sp, color = MUTED) }
        }

        Spacer(Modifier.height(16.dp))

        if (items.isEmpty()) {
            Text(
                "还没有生字。\n\n在阅读页长按一个不认识的字，会弹出读音和意思，" +
                    "同时自动记到这里。",
                fontSize = 17.sp,
                color = MUTED,
                lineHeight = 28.sp,
                modifier = Modifier.padding(top = 40.dp),
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(items, key = { it.word }) { v ->
                    Card(colors = CardDefaults.cardColors(containerColor = CARD)) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Text(
                                v.word,
                                fontSize = 34.sp,
                                color = INK,
                                modifier = Modifier.width(64.dp),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(v.pinyin, fontSize = 16.sp, color = BLUE)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    v.explain.ifBlank { "（没有收录释义）" },
                                    fontSize = 16.sp,
                                    color = INK,
                                    lineHeight = 24.sp,
                                    maxLines = 3,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    buildString {
                                        if (v.bookTitle.isNotBlank()) {
                                            append(v.bookTitle)
                                            if (v.unitIndex >= 0) append(" · 第 ${v.unitIndex + 1} 段")
                                            append(" · ")
                                        }
                                        append("查过 ${v.count} 次")
                                    },
                                    fontSize = 13.sp,
                                    color = MUTED,
                                )
                            }
                            TextButton(onClick = { pendingDelete = v.word }) {
                                Text("删", fontSize = 14.sp, color = Color(0xFFA82A1E))
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { word ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("从生字本删掉「$word」？", fontSize = 20.sp) },
            text = { Text("以后长按这个字还会重新记下来。", fontSize = 16.sp) },
            confirmButton = {
                TextButton(
                    onClick = {
                        VocabBook.remove(context, word)
                        pendingDelete = null
                        refresh++
                    },
                ) { Text("删除", fontSize = 16.sp, color = Color(0xFFA82A1E)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消", fontSize = 16.sp) }
            },
        )
    }
}
