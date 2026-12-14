package ai.readflow.spike.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 全应用唯一的一套颜色与排版常量。
 *
 * 为什么要有这个文件：之前每个页面各自定义 PAPER/INK/MUTED，值只差一两个色阶，
 * 拼在一起就是「拼装感」。墨水屏对低饱和、低对比的色值尤其不宽容——
 * 差 5% 的灰在 LCD 上看不出来，在 Kaleido 上会变成两块不一样的底。
 *
 * 色值的取向：纸色底 + 近黑字 + 单一强调蓝。强调色只用在「可以点的东西」上，
 * 不用于装饰——墨水屏上多余的色彩只会增加刷新时的残影。
 */
object Rf {
    val paper = Color(0xFFFBFBF7)
    val card = Color(0xFFFFFFFF)
    val ink = Color(0xFF1C1C1E)
    val muted = Color(0xFF6E6E73)
    val faint = Color(0xFF9A9A9F)
    val line = Color(0xFFE4E0D6)
    val accent = Color(0xFF17518A)
    val good = Color(0xFF2E6B4F)
    val warn = Color(0xFFA8322A)
    val softBlue = Color(0xFFEDF2F8)

    val radius = 10.dp
    val pageH = 24.dp
}

/**
 * 统一的页面头：可选的返回、标题、副标题、右侧动作，下面一条细线。
 *
 * 所有页面都用它，标题字号、留白、分割线才会一致；
 * 之前的做法是每页自己写一个 Row，行高和对齐全靠手调。
 */
@Composable
fun PageHeader(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) {
                    TextButton(onClick = onBack, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) {
                        Text("‹", fontSize = 26.sp, color = Rf.accent)
                    }
                }
                Column {
                    Text(title, fontSize = 24.sp, fontWeight = FontWeight.Medium, color = Rf.ink)
                    if (subtitle != null) {
                        Text(subtitle, fontSize = 13.sp, color = Rf.muted)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, content = actions)
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Rf.line))
    }
}
