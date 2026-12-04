package com.kingzcheung.xime.ui.keyboard

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kingzcheung.xime.data.PersonalKaomoji
import com.kingzcheung.xime.ui.theme.KeyShapes

@Composable
internal fun PersonalKaomojiPage(
    text: Color,
    accent: Color,
    pick: (String) -> Unit,
    feedback: (() -> Unit)?,
    onRemoved: () -> Unit,
) {
    val context = LocalContext.current
    var faces by remember { mutableStateOf(PersonalKaomoji.get(context)) }
    // 预览只活在这次面板里，不把尚未确认的剪贴板内容写入可恢复状态。
    var preview by remember { mutableStateOf<String?>(null) }
    val pending = preview
    val shape = RoundedCornerShape(KeyShapes.current.radius(8.dp))
    fun notice(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    Column(Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (pending != null) {
            val removing = pending in faces
            Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                contentAlignment = Alignment.Center) {
                Text(pending, Modifier.testTag("kaomoji-preview").padding(8.dp),
                    color = text, fontSize = 20.sp, textAlign = TextAlign.Center)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("取消", Modifier.weight(1f).clip(shape).background(text.copy(alpha = .08f))
                    .testTag("kaomoji-cancel").clickable(role = Role.Button) {
                        feedback?.invoke()
                        preview = null
                    }.padding(vertical = 10.dp), color = text, textAlign = TextAlign.Center, fontSize = 14.sp)
                Text(if (removing) "移除" else "添加", Modifier.weight(1f).clip(shape)
                    .background(accent.copy(alpha = .2f)).testTag("kaomoji-confirm").clickable(role = Role.Button) {
                        feedback?.invoke()
                        if (removing) {
                            faces = PersonalKaomoji.remove(context, pending)
                            onRemoved()
                        } else if (PersonalKaomoji.privateInput) notice("无痕输入时不能添加颜文字")
                        else faces = PersonalKaomoji.add(context, pending)
                        preview = null
                    }.padding(vertical = 10.dp), color = text, textAlign = TextAlign.Center, fontSize = 14.sp)
            }
            return@Column
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(shape).background(accent.copy(alpha = .14f))
            .testTag("kaomoji-add").clickable(role = Role.Button) {
                feedback?.invoke()
                val face = PersonalKaomoji.preview(context)
                when {
                    PersonalKaomoji.privateInput -> notice("无痕输入时不能添加颜文字")
                    face == null -> notice("请先复制一枚单行颜文字")
                    face in faces -> notice("已添加过这枚颜文字")
                    else -> preview = face
                }
            }, horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Add, null, Modifier.size(18.dp), tint = text)
            Spacer(Modifier.width(4.dp))
            Text("从剪贴板添加", color = text, fontSize = 14.sp)
        }
        if (faces.isEmpty()) PanelEmptyHint("暂无自定义颜文字", text, Modifier.fillMaxSize())
        else LazyVerticalGrid(GridCells.Adaptive(148.dp), Modifier.fillMaxSize().testTag("kaomoji-personal-grid"),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(faces, key = { it }) { face ->
                Row(Modifier.clip(shape).background(text.copy(alpha = .08f)).height(IntrinsicSize.Min),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).heightIn(min = 44.dp).fillMaxHeight()
                        .testTag("kaomoji:$face").clickable(role = Role.Button) { pick(face) }
                        .padding(4.dp), contentAlignment = Alignment.Center) {
                        Text(face, color = text, fontSize = 16.sp, lineHeight = 22.sp, textAlign = TextAlign.Center)
                    }
                    Box(Modifier.width(40.dp).fillMaxHeight().testTag("kaomoji-remove:$face")
                        .clickable(role = Role.Button) { feedback?.invoke(); preview = face },
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Close, "移除颜文字", Modifier.size(17.dp), tint = text.copy(alpha = .7f))
                    }
                }
            }
        }
    }
}
