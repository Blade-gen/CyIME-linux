package com.kingzcheung.xime.ui.settings

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.twotone.Edit
import androidx.compose.material.icons.twotone.ReportProblem
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.kingzcheung.xime.BuildConfig
import com.kingzcheung.xime.report.TypoPrivacy
import com.kingzcheung.xime.report.TypoReport
import com.kingzcheung.xime.report.TypoReports
import com.kingzcheung.xime.ui.i18n.Text
import com.kingzcheung.xime.util.FileLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "TypoReport"

/**
 * 「输入纠错记录」：列出记下的句子，用户看过、改好「想打的」、取消不想给的，再上传或分享。
 * 键盘菜单「反馈错词」直接打开这一页。什么都不会自己发出去；第一次上传或分享前要先同意用途。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TypoReportScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(app) { TypoReports.refresh(app) }
    val reports by TypoReports.list.collectAsState()
    var recording by remember { mutableStateOf(TypoReports.isRecording(app)) }
    var unchecked by remember { mutableStateOf(emptySet<String>()) }
    var busy by remember { mutableStateOf(false) }
    var consentFor by remember { mutableStateOf<(() -> Unit)?>(null) }
    var editing by remember { mutableStateOf<TypoReport?>(null) }

    val picked = reports.filter { it.id !in unchecked }
    fun withConsent(action: () -> Unit) { if (TypoReports.consented(app)) action() else consentFor = action }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("输入纠错记录") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回") }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (reports.isNotEmpty()) Row(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (TypoReports.uploadAvailable()) Button(enabled = !busy && picked.isNotEmpty(), modifier = Modifier.weight(1f), onClick = {
                    withConsent {
                        busy = true
                        scope.launch {
                            val count = picked.size
                            val message = try {
                                withContext(Dispatchers.IO) { TypoReports.upload(app, picked, BuildConfig.VERSION_NAME) }
                                "已上传 $count 条记录"
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (e: Exception) {
                                FileLogger.e(TAG, "upload failed", e)
                                "上传失败：${e.message ?: "未知错误"}。可以点「分享」发给作者"
                            } finally { busy = false }
                            snackbar.showSnackbar(com.kingzcheung.xime.ui.i18n.UiTexts.text(context, message))
                        }
                    }
                }) { Text("上传 ${picked.size} 条") }
                OutlinedButton(enabled = !busy && picked.isNotEmpty(), modifier = Modifier.weight(1f), onClick = {
                    withConsent {
                        scope.launch {
                            try {
                                val file = withContext(Dispatchers.IO) { TypoReports.writeShareFile(app, picked, BuildConfig.VERSION_NAME) }
                                val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    clipData = android.content.ClipData.newRawUri(null, uri)
                                }
                                context.startActivity(Intent.createChooser(intent, com.kingzcheung.xime.ui.i18n.UiTexts.text(context, "分享输入纠错记录")))
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (e: Exception) {
                                FileLogger.e(TAG, "share failed", e)
                                snackbar.showSnackbar(com.kingzcheung.xime.ui.i18n.UiTexts.text(context, "分享失败：${e.message ?: "未知错误"}"))
                            }
                        }
                    }
                }) { Text("分享") }
            }
        },
    ) { innerPadding ->
        val listState = rememberLazyListState()
        LazyColumn(state = listState,
            modifier = Modifier.settingsGutterScroll(listState).fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
            item {
                SettingsSection(title = "记录设置", content = {
                    SettingsToggleItem(
                        icon = Icons.TwoTone.ReportProblem,
                        title = "自动记录输入错误",
                        subtitle = if (TypoReports.uploadAvailable())
                            "删除后重新输入或首选词有误的句子仅保存在本机，勾选后可上传或分享。"
                        else
                            "删除后重新输入或首选词有误的句子仅保存在本机，勾选后可分享。",
                        checked = recording,
                        onCheckedChange = { recording = it; TypoReports.setRecording(app, it) },
                    )
                })
                SettingsNote("候选栏中没有所需文字时，可点击键盘菜单中的「反馈错词」记录当前句子。" +
                    "密码框和无痕模式下不记录，也不记录疑似包含电话号码、验证码或网址的句子。")
            }
            if (reports.isEmpty()) item { DictionaryEmptyLine("暂无记录") }
            else item { SettingsGroupTitle("已选 ${picked.size} / ${reports.size} 条") }
            itemsIndexed(reports, key = { _, r -> r.id }) { row, report ->
                val checked = report.id !in unchecked
                SettingsGroupRow(row, reports.size) {
                    TypoReportRow(report, checked, enabled = !busy,
                        onCheck = { unchecked = if (checked) unchecked + report.id else unchecked - report.id },
                        onChoose = { text -> TypoReports.update(report.withRight(text, TypoReport.RightFrom.CHOSEN)) },
                        onEdit = { editing = report },
                        onDelete = { TypoReports.remove(setOf(report.id)); unchecked = unchecked - report.id })
                }
            }
        }
    }

    editing?.let { report ->
        var text by remember(report.id) { mutableStateOf(report.right) }
        val ok = TypoPrivacy.allowed(text)
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("预期输入内容") },
            text = {
                OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = false,
                    isError = !ok, supportingText = { if (!ok) Text("不支持包含长串数字或网址的句子") },
                    placeholder = { Text("可选填") })
            },
            confirmButton = {
                TextButton(enabled = ok, onClick = {
                    TypoReports.update(report.withRight(text, TypoReport.RightFrom.TYPED))
                    editing = null
                }) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("取消") } },
        )
    }

    consentFor?.let { pending ->
        AlertDialog(
            onDismissRequest = { consentFor = null },
            title = { Text("发给作者") },
            text = { Text(TypoReports.CONSENT_TEXT) },
            confirmButton = {
                TextButton(onClick = {
                    TypoReports.setConsented(app)
                    consentFor = null
                    pending()
                }) { Text("同意") }
            },
            dismissButton = { TextButton(onClick = { consentFor = null }) { Text("取消") } },
        )
    }
}

/** 一条：出来的（划掉）、想打的、打的键；想打的不知道时列出别的候选，点一个就是它。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TypoReportRow(
    report: TypoReport, checked: Boolean, enabled: Boolean,
    onCheck: () -> Unit, onChoose: (String) -> Unit, onEdit: () -> Unit, onDelete: () -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.Top) {
        Checkbox(checked = checked, enabled = enabled, onCheckedChange = { onCheck() })
        Column(Modifier.weight(1f).padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${report.kind.label} · ${report.methodName} · ${report.day}", style = MaterialTheme.typography.labelSmall, color = muted)
            // 用户打的句子原样显示，不进界面翻译表。
            androidx.compose.material3.Text(report.wrong, style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.error, textDecoration = TextDecoration.LineThrough)
            if (report.right.isNotEmpty()) {
                androidx.compose.material3.Text(report.right, style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary)
            } else {
                Text("请选择预期输入的文字，或点击右侧的编辑按钮手动填写。此项可留空。", style = MaterialTheme.typography.bodySmall, color = muted)
                val others = report.shown.filter { it != report.wrong }
                if (others.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    others.forEach { candidate ->
                        AssistChip(enabled = enabled, onClick = { onChoose(candidate) },
                            label = { androidx.compose.material3.Text(candidate) })
                    }
                }
            }
            if (report.keys.isNotEmpty()) androidx.compose.material3.Text(report.keys,
                style = MaterialTheme.typography.bodySmall, color = muted, fontFamily = FontFamily.Monospace)
        }
        IconButton(enabled = enabled, onClick = onEdit) {
            Icon(Icons.TwoTone.Edit, contentDescription = "编辑预期输入内容", tint = muted)
        }
        IconButton(enabled = enabled, onClick = onDelete) {
            Icon(Icons.Default.Delete, contentDescription = "删除此记录", tint = muted)
        }
    }
}
