package com.kingzcheung.xime.ui.caption

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kingzcheung.xime.ui.i18n.Text
import com.kingzcheung.xime.ui.i18n.UiToast
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * What the reader has picked on the caption page (user 2026-11-29: a line could only be given to
 * another speaker, nothing else). A tap picks one message and shows the quick bar; 「多选」 picks
 * several. Ids are sentence ids, so a pick survives the page regrouping its messages.
 */
@Stable
internal class CaptionSelection {
    val ids = mutableStateListOf<Long>()
    var multi by mutableStateOf(false); private set
    val active: Boolean get() = multi || ids.isNotEmpty()

    fun has(turn: Turn): Boolean = turn.segments.any { it.id in ids }

    /** Tap: one message on its own, again to let go; in 多选 it is added or taken out. */
    fun tap(turn: Turn) {
        val mine = turn.segments.map { it.id }
        when {
            multi && has(turn) -> ids.removeAll(mine.toSet())
            multi -> ids.addAll(mine.filter { it !in ids })
            has(turn) -> ids.clear()
            else -> { ids.clear(); ids.addAll(mine) }
        }
    }

    /** Long press: this message, whatever was picked before (in 多选 it joins the others). */
    fun pick(turn: Turn) {
        if (multi) { if (!has(turn)) tap(turn); return }
        ids.clear(); ids.addAll(turn.segments.map { it.id })
    }

    fun startMulti() { multi = true }
    fun selectAll(controller: CaptionController) { ids.clear(); ids.addAll(controller.segments.filter { controller.onPage(it) }.map { it.id }) }
    fun clear() { ids.clear(); multi = false }
}

/** A line the page draws: words, not a television voice, and passing 「只看这个人」. */
internal fun CaptionController.onPage(line: SegmentUi): Boolean =
    line.text.isNotEmpty() && shows(line) && speakers.none { it.id == line.speakerId && it.ignored }

internal enum class TurnAction(val label: String, val icon: ImageVector) {
    Copy("复制", Icons.Rounded.ContentCopy),
    Share("分享", Icons.Rounded.Share),
    Edit("改字", Icons.Rounded.Edit),
    Speak("朗读", Icons.AutoMirrored.Rounded.VolumeUp),
    Translate("翻译", Icons.Rounded.Translate),
    Multi("多选", Icons.Rounded.SelectAll),
    Who("是谁说的", Icons.Rounded.Person),
    Split("从这拆开", Icons.Rounded.ContentCut),
    Join("并到上一句", Icons.Rounded.KeyboardArrowUp),
    Delete("删除", Icons.Rounded.Delete),
}

internal class EditRequest(val ids: List<Long>, val split: Boolean)
internal class WhoRequest(val ids: List<Long>, val title: String)
internal class UndoNote(val text: String, val undo: () -> Unit)

/** The page's open sheets and dialogs for picked lines, and what each action does. */
@Stable
internal class CaptionActions(val controller: CaptionController, val selection: CaptionSelection) {
    var sheet by mutableStateOf<List<Long>?>(null)
    var editing by mutableStateOf<EditRequest?>(null)
    var who by mutableStateOf<WhoRequest?>(null)
    var undo by mutableStateOf<UndoNote?>(null)

    fun tap(turn: Turn) = selection.tap(turn)
    fun longPress(turn: Turn) {
        selection.pick(turn)
        if (!selection.multi) sheet = turn.segments.map { it.id }
    }

    fun picked(): List<Long> = controller.linesOf(selection.ids).map { it.id }

    fun run(action: TurnAction, ids: List<Long>, context: Context) {
        val lines = controller.linesOf(ids)
        if (lines.isEmpty()) { selection.clear(); return }
        val several = lines.size > 1 && selection.multi
        val text = controller.textOf(ids, withNames = several)
        val unfinished = lines.any { !it.confirmed }
        fun toast(message: String) = UiToast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
        when (action) {
            TurnAction.Copy -> { if (controller.copy(text)) toast(if (several) "已复制 ${lines.size} 句" else "已复制"); selection.clear() }
            TurnAction.Share -> { share(context, text); selection.clear() }
            TurnAction.Edit -> if (unfinished) toast("这句还没说完，说完再改") else editing = EditRequest(ids, split = false)
            TurnAction.Speak -> controller.speak(controller.textOf(ids, withNames = false))
            TurnAction.Translate -> controller.translate(ids)?.let(::toast)
            TurnAction.Multi -> selection.startMulti()
            TurnAction.Who -> who = WhoRequest(ids, if (several) "这些话是谁说的？" else "这句话是谁说的？")
            TurnAction.Split -> if (unfinished) toast("这句还没说完，说完再拆") else editing = EditRequest(ids, split = true)
            TurnAction.Join -> {
                if (controller.joinWithPrevious(ids)) { toast("已并到上一句"); selection.clear() }
                else toast(if (unfinished) "这句还没说完，说完再并" else "前面没有能并上的句子")
            }
            TurnAction.Delete -> {
                val back = controller.delete(ids)
                if (back == null) toast("这句还没说完，说完再删")
                else { undo = UndoNote("已删除 ${lines.count { it.confirmed }} 句", back); selection.clear() }
            }
        }
    }
}

private fun share(context: Context, text: String) {
    if (text.isEmpty()) return
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    runCatching { context.startActivity(Intent.createChooser(send, "分享字幕").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/**
 * Bars over the captions while something is picked: the quick bar for one message (点一句), the
 * 多选 bars, and 「撤销」 after a delete. They sit over the transcript, never over the page buttons.
 */
@Composable
internal fun CaptionSelectionBars(actions: CaptionActions) {
    val selection = actions.selection
    val controller = actions.controller
    val context = LocalContext.current
    val ids = actions.picked()
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // 朗读时看得见、随时能停；朗读时别人插的话照常出字。
            if (controller.speaking) CaptionPanel(Modifier.fillMaxWidth(), padding = 8.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("正在朗读…", fontSize = 19.sp, modifier = Modifier.weight(1f).padding(start = 8.dp))
                    CaptionButton("停止", height = 48.dp, fontSize = 18.sp, emphasis = CaptionEmphasis.Primary) { controller.stopSpeaking() }
                }
            }
            actions.undo?.let { note ->
                LaunchedEffect(note) { delay(UNDO_MS); if (actions.undo === note) actions.undo = null }
                CaptionPanel(Modifier.fillMaxWidth(), padding = 8.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(note.text, fontSize = 19.sp, modifier = Modifier.weight(1f).padding(start = 8.dp))
                        CaptionButton("撤销", height = 48.dp, fontSize = 18.sp, emphasis = CaptionEmphasis.Primary) {
                            note.undo(); actions.undo = null
                        }
                    }
                }
            }
            if (!selection.multi && ids.isNotEmpty() && actions.sheet == null) {
                CaptionPanel(Modifier.fillMaxWidth(), padding = 8.dp) {
                    // A translation asked for here shows above the buttons too (the landscape lanes are one line high).
                    val translated = controller.linesOf(ids).mapNotNull { it.translation }.joinToString(" ")
                    if (translated.isNotEmpty()) androidx.compose.material3.Text(translated, fontSize = 19.sp, lineHeight = 26.sp,
                        maxLines = 4, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                    // 点一句只给最常用的：复制、改字；其余在「更多」（GPT 审计 11-30：只想复制的老人不必先读一屏按钮）。
                    BarRow(listOf(TurnAction.Copy, TurnAction.Edit), onAction = { actions.run(it, ids, context) }) {
                        BarButton("更多", Icons.Rounded.MoreHoriz) { actions.sheet = ids }
                        BarButton("取消", Icons.Rounded.Close) { selection.clear() }
                    }
                }
            }
            if (selection.multi) {
                CaptionPanel(Modifier.fillMaxWidth(), padding = 8.dp) {
                    BarRow(listOf(TurnAction.Copy, TurnAction.Share, TurnAction.Delete), enabled = ids.isNotEmpty(),
                        onAction = { actions.run(it, ids, context) }) {
                        BarButton("改成某人", Icons.Rounded.Person, enabled = ids.isNotEmpty()) { actions.run(TurnAction.Who, ids, context) }
                    }
                }
            }
        }
        if (selection.multi) {
            CaptionPanel(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(8.dp), padding = 8.dp) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CaptionButton("取消", height = 48.dp, fontSize = 18.sp) { selection.clear() }
                    Text(if (ids.isEmpty()) "点要选的话" else "已选 ${ids.size} 句", fontSize = 20.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    CaptionButton("全选", height = 48.dp, fontSize = 18.sp) { selection.selectAll(controller) }
                }
            }
        }
    }
}

@Composable
private fun BarRow(items: List<TurnAction>, enabled: Boolean = true, onAction: (TurnAction) -> Unit,
    extra: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (action in items) BarButton(action.label, action.icon, enabled = enabled) { onAction(action) }
        extra()
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.BarButton(label: String, icon: ImageVector, enabled: Boolean = true, onClick: () -> Unit) =
    CaptionButton(label, Modifier.weight(1f), icon = icon, height = 64.dp, fontSize = 15.sp, stacked = true) { if (enabled) onClick() }

/** Sheets and dialogs opened from the picked lines; drawn once on the page. */
@Composable
internal fun CaptionActionDialogs(actions: CaptionActions) {
    actions.sheet?.let { ids -> ActionSheet(actions, ids) { actions.sheet = null } }
    actions.editing?.let { request -> EditDialog(actions, request) { actions.editing = null } }
    actions.who?.let { request -> WhoDialog(actions.controller, request) { actions.who = null; actions.selection.clear() } }
}

/** 长按一句：the words on top, then every action as a big button with its name. */
@Composable
private fun ActionSheet(actions: CaptionActions, ids: List<Long>, onDismiss: () -> Unit) {
    val controller = actions.controller
    val context = LocalContext.current
    val lines = controller.linesOf(ids)
    if (lines.isEmpty()) { LaunchedEffect(Unit) { onDismiss() }; return }
    val speaker = controller.speakers.firstOrNull { it.id == lines.first().speakerId }
    val time = remember(ids) { SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(lines.first().wallMs)) }
    fun close() { onDismiss(); if (!actions.selection.multi && actions.editing == null && actions.who == null) actions.selection.clear() }
    Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = ::close),
            contentAlignment = Alignment.BottomCenter) {
            Surface(Modifier.widthIn(max = 760.dp).fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), color = captionDialogColor(),
                contentColor = MaterialTheme.colorScheme.onSurface) {
                BoxWithConstraints {
                    val columns = if (maxWidth >= 600.dp) 5 else 3
                    Column(Modifier.heightIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(speaker?.name ?: "正在说", fontSize = 18.sp, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.width(8.dp))
                            Text(time + marksOf(lines),
                                fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        androidx.compose.material3.Text(lines.joinToString("") { it.text }, fontSize = 22.sp, lineHeight = 30.sp,
                            maxLines = 4, overflow = TextOverflow.Ellipsis)
                        // 复制在最前、最大：长按多半就是为了复制这一句（user 2026-11-29）。
                        CaptionButton("复制这句", Modifier.fillMaxWidth(), icon = TurnAction.Copy.icon, emphasis = CaptionEmphasis.Primary) {
                            onDismiss(); actions.run(TurnAction.Copy, ids, context)
                        }
                        val rest = TurnAction.entries.filter { it != TurnAction.Copy }
                        for (row in rest.chunked(columns)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (action in row) {
                                    CaptionButton(action.label, Modifier.weight(1f), icon = action.icon, height = 72.dp, fontSize = 15.sp, stacked = true,
                                        emphasis = if (action == TurnAction.Delete) CaptionEmphasis.DangerQuiet else CaptionEmphasis.Normal) {
                                        onDismiss()
                                        actions.run(action, ids, context)
                                        if (action in CLOSING) actions.selection.clear()
                                    }
                                }
                                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                        BigButton("取消", Modifier.fillMaxWidth(), outlined = true, onClick = ::close)
                    }
                }
            }
        }
    }
}

/** Actions after which nothing stays picked (the others keep the line picked for the quick bar). */
private val CLOSING = setOf(TurnAction.Speak)

/**
 * 「改字」 and 「从这拆开」: the words in a box. 保存 keeps the change; 从光标处拆开 makes the words after
 * the cursor their own message (then asks who said them). Words can also be selected and copied here.
 */
@Composable
private fun EditDialog(actions: CaptionActions, request: EditRequest, onDismiss: () -> Unit) {
    val controller = actions.controller
    val context = LocalContext.current
    val original = remember(request) { controller.textOf(request.ids, withNames = false) }
    var value by remember(request) { mutableStateOf(TextFieldValue(original, TextRange(if (request.split) original.length / 2 else original.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    fun toast(message: String) = UiToast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
    fun save() {
        if (value.text.isBlank()) { onDismiss(); actions.run(TurnAction.Delete, request.ids, context); return }
        if (controller.editText(request.ids, value.text)) { onDismiss(); actions.selection.clear() } else toast("这句还没说完，说完再改")
    }
    fun split() {
        val id = controller.splitAt(request.ids, value.text, value.selection.start)
        if (id == null) { toast("把光标放在两段字中间再拆"); return }
        onDismiss()
        actions.who = WhoRequest(listOf(id), "后半句是谁说的？")
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(.94f).widthIn(max = 760.dp), shape = RoundedCornerShape(28.dp), color = captionDialogColor(),
            contentColor = MaterialTheme.colorScheme.onSurface) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (request.split) "从哪里拆开？" else "改字", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text(if (request.split) "把光标放到要拆开的地方，点「从光标处拆开」" else "改好点「保存」；也可以选一段字复制",
                    fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth().focusRequester(focus), minLines = 3,
                    textStyle = TextStyle(fontSize = 22.sp, lineHeight = 30.sp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CaptionButton("保存", Modifier.weight(1f), emphasis = if (request.split) CaptionEmphasis.Normal else CaptionEmphasis.Primary, onClick = ::save)
                    CaptionButton("从光标处拆开", Modifier.weight(1.4f), emphasis = if (request.split) CaptionEmphasis.Primary else CaptionEmphasis.Normal,
                        onClick = ::split)
                }
                BigButton("取消", Modifier.fillMaxWidth(), outlined = true, onClick = onDismiss)
            }
        }
    }
}

/** 「是谁说的」 / 「改成某人」: every person on the page as a big button; the current one is filled. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WhoDialog(controller: CaptionController, request: WhoRequest, onDismiss: () -> Unit) {
    val lines = controller.linesOf(request.ids)
    val current = lines.map { it.speakerId }.distinct().singleOrNull()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(.9f).padding(16.dp), shape = RoundedCornerShape(28.dp), color = captionDialogColor(),
            contentColor = MaterialTheme.colorScheme.onSurface) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(request.title, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                androidx.compose.material3.Text(lines.joinToString("") { it.text }, fontSize = 22.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (speaker in controller.speakers.filter { it.id != CaptionController.REPLY_SPEAKER && !it.ignored }) {
                        BigButton(speaker.name, outlined = speaker.id != current) { controller.reassignAll(request.ids, speaker.id); onDismiss() }
                    }
                }
                BigButton(if (current != null) "就是${controller.speakers.firstOrNull { it.id == current }?.name ?: "这个人"}" else "关闭",
                    Modifier.fillMaxWidth(), outlined = true, onClick = onDismiss)
            }
        }
    }
}

/** 「只看这个人」 is on: whose words are shown, and the way back to everyone. */
@Composable
internal fun OnlySpeakerBanner(controller: CaptionController) {
    val id = controller.onlySpeaker ?: return
    val name = controller.speakers.firstOrNull { it.id == id }?.name ?: return
    CaptionPanel(Modifier.fillMaxWidth().padding(vertical = 4.dp), padding = 8.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("只看：$name", fontSize = 19.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f).padding(start = 8.dp),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            CaptionButton("显示全部", height = 48.dp, fontSize = 18.sp, emphasis = CaptionEmphasis.Primary) { controller.showOnly(null) }
        }
    }
}

/** 「已改」 after a message's time. */
internal fun marksOf(lines: List<SegmentUi>): String = if (lines.any { it.edited }) "  已改" else ""

/** Translations asked for on these lines, in order; "" when none. */
internal fun translationOf(lines: List<SegmentUi>): String = lines.mapNotNull { it.translation }.joinToString(" ")

private const val UNDO_MS = 6_000L
