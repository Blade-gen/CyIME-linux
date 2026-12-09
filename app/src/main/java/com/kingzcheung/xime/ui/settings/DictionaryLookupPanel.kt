package com.kingzcheung.xime.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kingzcheung.xime.settings.LookupCandidate
import com.kingzcheung.xime.settings.LookupKeyboard
import com.kingzcheung.xime.settings.WordLookup
import com.kingzcheung.xime.settings.WordLookupResult
import com.kingzcheung.xime.ui.i18n.Text
import com.kingzcheung.xime.ui.i18n.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 查词（他 11-30 合并版 + 删掉与新增，12-07「照做」）：上面词卡（在哪些词库、权重、学到没有、各键盘排第几，
 * 删除 / 加入短语 / 恢复 / 添加），下面候选（切键盘看引擎真出的候选、权重、来源标记，点一个词固定、删除、查它）。
 * 带放大镜的搜索框，边打边查，没有「查」按钮。用语按他 11-30 定的：标签「学习」「删除」「未收录」，小标题只写名词。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DictionaryLookupPanel() {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var readingEdit by rememberSaveable(query) { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var searching by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<WordLookupResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var keyboardIndex by rememberSaveable { mutableIntStateOf(0) }
    var picked by remember { mutableStateOf<LookupCandidate?>(null) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(query, readingEdit, refresh) {
        val target = query.trim()
        if (target.isEmpty()) { result = null; error = null; return@LaunchedEffect }
        delay(LOOKUP_DEBOUNCE_MS)
        searching = true
        try {
            result = withContext(Dispatchers.IO) { WordLookup.load(context, target, readingEdit) }
            error = null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = "暂时查不了，请稍后再试"
        } finally { searching = false }
    }

    /** 按钮动作：在 IO 线程做，做完重查一遍，页面显示的就是改完的真实状态。 */
    fun act(failure: String, done: String? = null, block: suspend () -> Boolean) {
        if (busy) return
        busy = true
        scope.launch {
            val ok = try { withContext(Dispatchers.IO) { block() } } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) { false }
            note = if (ok) done else failure
            busy = false
            picked = null
            refresh++
        }
    }

    val listState = rememberLazyListState()
    LazyColumn(state = listState, modifier = Modifier.settingsGutterScroll(listState).fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
        item {
            LookupSearchField(query, onValueChange = { query = it; picked = null; note = null })
        }
        if (searching) item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 16.dp)) }
        error?.let { item { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 16.dp)) } }
        val shown = result?.takeIf { it.word == query.trim() }
        if (shown != null) {
            item {
                WordCard(shown, busy = busy, readingEdit = readingEdit ?: shown.reading,
                    onReadingChange = { readingEdit = it },
                    onDelete = { act("删除失败，请重试") { WordLookup.delete(context, shown.word) } },
                    onRestore = { act("恢复失败，请重试") { WordLookup.restore(context, shown.word) } },
                    onAddPhrase = { act("加入失败，请重试") { WordLookup.addPhrase(context, shown.word, shown.reading) } },
                    onLearn = { act("没能添加：这个读音打不出这个词，改一下读音再试") {
                        WordLookup.learn(context, shown.word, shown.keyboards)
                    } })
            }
            note?.let { item { SettingsNote(it) } }
            if (shown.keyboards.isNotEmpty()) {
                val index = keyboardIndex.coerceIn(0, shown.keyboards.lastIndex)
                val keyboard = shown.keyboards[index]
                item { SettingsGroupTitle("候选", Modifier.padding(top = 8.dp)) }
                item {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        shown.keyboards.forEachIndexed { i, k ->
                            FilterChip(selected = i == index, onClick = { keyboardIndex = i; picked = null },
                                label = { Text(k.label) }, modifier = Modifier.testTag("lookup-keyboard-$i"))
                        }
                    }
                    // 编码不写进按钮（长词会超出屏幕，他 11-30），单独一行、可换行。
                    Text(keyboard.code, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
                }
                val rows = shown.candidates[index]
                if (rows.isEmpty()) item { DictionaryEmptyLine("没有候选") }
                itemsIndexed(rows, key = { _, row -> "${keyboard.label}:${row.text}" }) { i, row ->
                    SettingsGroupRow(i, rows.size) {
                        CandidateLine(row, highlighted = row.text == shown.word, onClick = { picked = row })
                        if (picked?.text == row.text) CandidateActions(row, keyboard, busy,
                            onPin = { pin -> act("没改成，请重试") { WordLookup.setPinned(context, keyboard, row.text, pin) } },
                            onDelete = { act("删除失败，请重试") { WordLookup.delete(context, row.text) } },
                            onRestore = { act("恢复失败，请重试") { WordLookup.restore(context, row.text) } },
                            onLookUp = { query = row.text; picked = null; note = null })
                    }
                }
            }
        }
    }
}

private const val LOOKUP_DEBOUNCE_MS = 300L

/** 带放大镜的圆角搜索框，右边一个清空。进页面不抢焦点（同 [DictionarySearchField]）。 */
@Composable
private fun LookupSearchField(value: String, onValueChange: (String) -> Unit) {
    DictionarySearchField(value = value, onValueChange = onValueChange, placeholder = "输入要查的词",
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp).testTag("lookup-search"),
        shape = RoundedCornerShape(28.dp),
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        trailingIcon = if (value.isEmpty()) null else {
            { IconButton(onClick = { onValueChange("") }) { Icon(Icons.Default.Clear, contentDescription = tr("清空")) } }
        })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WordCard(result: WordLookupResult, busy: Boolean, readingEdit: String, onReadingChange: (String) -> Unit,
                     onDelete: () -> Unit, onRestore: () -> Unit, onAddPhrase: () -> Unit, onLearn: () -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().testTag("lookup-word-card")) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(result.word, fontSize = 30.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.alpha(if (result.deleted) 0.5f else 1f))
                if (!result.unlisted && result.reading.isNotEmpty()) Text(result.reading,
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 10.dp, bottom = 4.dp))
                Spacer(Modifier.width(8.dp))
                when {
                    result.deleted -> LookupTag("删除", MaterialTheme.colorScheme.error, Modifier.padding(bottom = 6.dp))
                    result.unlisted -> LookupTag("未收录", MaterialTheme.colorScheme.onSurfaceVariant, Modifier.padding(bottom = 6.dp))
                }
            }
            result.sources.forEach { CardRow(it.name, it.detail) }
            if (result.learned) CardRow("学习", "学到的词")
            if (result.keyboards.isNotEmpty() && !result.unlisted) CardRow("排第几", result.ranks, MaterialTheme.colorScheme.primary)
            if (result.unlisted) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("读音", modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(value = readingEdit, onValueChange = onReadingChange, singleLine = true,
                        modifier = Modifier.widthIn(max = 200.dp).testTag("lookup-reading"))
                }
                Text("多音字可改", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp))
            }
            FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    result.deleted -> FilledTonalButton(onClick = onRestore, enabled = !busy) { Text("恢复") }
                    result.unlisted -> FilledTonalButton(onClick = onLearn, enabled = !busy && result.keyboards.isNotEmpty() &&
                        readingEdit.isNotBlank()) { Text("添加") }
                    else -> {
                        OutlinedButton(onClick = onDelete, enabled = !busy) { Text("删除") }
                        if (!result.inPhrases && result.reading.isNotEmpty()) OutlinedButton(onClick = onAddPhrase, enabled = !busy) { Text("加入短语") }
                    }
                }
            }
        }
    }
}

@Composable
private fun CardRow(title: String, detail: String, detailColor: Color = Color.Unspecified) {
    SettingsRowDivider(Modifier.padding(top = 8.dp))
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 12.dp))
        Spacer(Modifier.weight(1f))
        Text(detail, color = detailColor)
    }
}

@Composable
private fun LookupTag(text: String, color: Color, modifier: Modifier = Modifier) {
    Surface(shape = RoundedCornerShape(50), color = Color.Transparent, border = BorderStroke(1.dp, color), modifier = modifier) {
        Text(text, color = color, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CandidateLine(row: LookupCandidate, highlighted: Boolean, onClick: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth()
        .then(if (highlighted) Modifier.background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)) else Modifier)
        .clickable(onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 16.dp)
        .alpha(if (row.deleted) 0.5f else 1f).testTag("lookup-candidate-${row.text}"),
        verticalAlignment = Alignment.CenterVertically) {
        Text(row.rank?.toString() ?: "—", color = muted, modifier = Modifier.width(32.dp))
        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.Center) {
            Text(row.text, style = MaterialTheme.typography.titleMedium,
                textDecoration = if (row.deleted) TextDecoration.LineThrough else null)
            if (row.pinned) LookupTag("固定", MaterialTheme.colorScheme.tertiary, Modifier.align(Alignment.CenterVertically))
            if (row.deleted) LookupTag("删除", MaterialTheme.colorScheme.error, Modifier.align(Alignment.CenterVertically))
            if (row.learned) LookupTag("学习", MaterialTheme.colorScheme.primary, Modifier.align(Alignment.CenterVertically))
            if (row.builtIn && !row.single) LookupTag("内置", muted, Modifier.align(Alignment.CenterVertically))
            if (row.imported) LookupTag("导入", muted, Modifier.align(Alignment.CenterVertically))
            if (row.phrase) LookupTag("短语", muted, Modifier.align(Alignment.CenterVertically))
        }
        Text(when {
            row.single -> tr("单字")
            row.weight != null -> row.weight.toString()
            row.learned -> tr("新加")
            else -> ""
        }, style = MaterialTheme.typography.bodySmall, color = muted)
    }
}

/** 点候选榜上一个词：这个键盘打这串码时固定在第一 / 取消固定，删除或恢复，查这个词。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CandidateActions(row: LookupCandidate, keyboard: LookupKeyboard, busy: Boolean, onPin: (Boolean) -> Unit,
                             onDelete: () -> Unit, onRestore: () -> Unit, onLookUp: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 48.dp, end = 16.dp, bottom = 12.dp).testTag("lookup-actions")) {
        Text("${keyboard.label} · ${keyboard.code}", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!row.deleted) {
                if (row.pinned) FilledTonalButton(onClick = { onPin(false) }, enabled = !busy) { Text("取消固定") }
                else OutlinedButton(onClick = { onPin(true) }, enabled = !busy) { Text("固定在第一") }
                OutlinedButton(onClick = onDelete, enabled = !busy) { Text("删除") }
            } else FilledTonalButton(onClick = onRestore, enabled = !busy) { Text("恢复") }
            OutlinedButton(onClick = onLookUp, enabled = !busy) { Text("查词") }
        }
    }
}
