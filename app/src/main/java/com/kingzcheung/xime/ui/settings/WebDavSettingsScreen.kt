package com.kingzcheung.xime.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.twotone.ContentPaste
import androidx.compose.material.icons.twotone.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.kingzcheung.xime.settings.BackupManager
import com.kingzcheung.xime.settings.PortableBackup
import com.kingzcheung.xime.settings.PortableBackupIO
import com.kingzcheung.xime.ui.i18n.Text
import com.kingzcheung.xime.webdav.WebDav
import com.kingzcheung.xime.webdav.WebDavBackup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 内置 WebDAV（11-25 他：「那你赶紧做呀 你都写上了」）：填一次网盘账号，剪贴板跨网络同步和云端备份都用它。默认什么都不开。
 * 剪贴板同步的开关在「剪贴板同步 › 跨网络同步」，这里只填账号（11-27：只留加密的那一条，账号只填一处）。
 * 账号密码只存本机，不进备份包。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebDavSettingsContent(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved = remember { WebDav.config(context) }
    var url by remember { mutableStateOf(saved.url) }
    var user by remember { mutableStateOf(saved.user) }
    var password by remember { mutableStateOf(saved.password) }
    var folder by remember { mutableStateOf(saved.folder.ifBlank { WebDav.DEFAULT_FOLDER }) }
    var configured by remember { mutableStateOf(saved.configured) }
    var includePersonal by remember { mutableStateOf(BackupChoices.includePersonal(context)) }
    var includeClipboardHistory by remember { mutableStateOf(BackupChoices.includeClipboardHistory(context)) }
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var backups by remember { mutableStateOf<List<WebDavBackup.Entry>?>(null) }
    var pendingRestore by remember { mutableStateOf<String?>(null) }
    var pendingPortable by remember { mutableStateOf<PortableBackup.Plan?>(null) }
    var pendingDelete by remember { mutableStateOf<String?>(null) }

    fun run(op: String, block: suspend () -> String) {
        busy = op
        message = null
        scope.launch {
            try {
                message = block().takeIf { it.isNotEmpty() }
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                val reason = error.message ?: error.javaClass.simpleName
                message = if (op == "merge") "未全部合并，已导入的内容会保留。$reason" else reason
            } finally { busy = null }
        }
    }

    fun refreshList() = run("list") {
        val list = withContext(Dispatchers.IO) { WebDavBackup.list(context) }
        backups = list
        if (list.isEmpty()) "云端还没有备份" else "云端有 ${list.size} 份备份"
    }

    pendingPortable?.let { plan ->
        PortableMergeDialog(plan, onDismiss = { pendingPortable = null }) { selected ->
            pendingPortable = null
            run("merge") { withContext(Dispatchers.IO) { PortableBackupIO.merge(context, selected) } }
        }
    }
    pendingRestore?.let { name ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("从云端恢复") },
            text = { Text("「$name」里的设置和词库会覆盖现在的，剪贴板记录会合并。") },
            confirmButton = {
                TextButton(onClick = {
                    pendingRestore = null
                    run("restore") {
                        val bytes = withContext(Dispatchers.IO) { WebDavBackup.download(context, name) }
                        BackupManager.importBackup(context, bytes).fold(
                            onSuccess = { "恢复完成，设置已生效" },
                            onFailure = { "恢复失败：${it.message ?: "未知错误"}" })
                    }
                }) { Text("覆盖并恢复") }
            },
            dismissButton = { TextButton(onClick = { pendingRestore = null }) { Text("取消") } },
        )
    }
    pendingDelete?.let { name ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除云端备份") },
            text = { Text("从网盘上删掉「$name」，删了找不回来。") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    run("delete") {
                        withContext(Dispatchers.IO) { WebDavBackup.delete(context, name) }
                        backups = backups?.filterNot { it.name == name }
                        "已删除"
                    }
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } },
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = { Text("WebDAV 同步与备份") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface),
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp).imePadding().settingsVerticalScroll(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SettingsSection(title = "服务器", content = {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("坚果云：地址填 ${WebDav.JIANGUOYUN_URL}，账号是登录邮箱，密码在坚果云网页「账户信息 › 安全选项 › 第三方应用管理」里生成，不是登录密码。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth().testTag("webdav-url"),
                        label = { Text("服务器地址") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                    OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth().testTag("webdav-user"),
                        label = { Text("账号") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                    OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth().testTag("webdav-password"),
                        label = { Text("应用密码") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    OutlinedTextField(folder, { folder = it }, Modifier.fillMaxWidth().testTag("webdav-folder"),
                        label = { Text("网盘里的文件夹") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(enabled = busy == null, modifier = Modifier.testTag("webdav-save"), onClick = {
                            val config = WebDav.Config(url.trim(), user.trim(), password, folder.trim().ifBlank { WebDav.DEFAULT_FOLDER })
                            WebDav.save(context, config)
                            configured = config.configured
                            com.kingzcheung.xime.clipboard.sync.ClipboardRelayChannel.accountChanged(context)
                            run("test") {
                                val problem = withContext(Dispatchers.IO) {
                                    com.kingzcheung.xime.webdav.WebDavClient(config).test()
                                }
                                problem?.let { "连不上：$it" } ?: "已保存，连接正常"
                            }
                        }) { Text("保存并测试") }
                    }
                    if (busy == "test") Text("正在连接…", style = MaterialTheme.typography.bodySmall)
                }
            })

            SettingsSection(title = "云端备份", content = {
                SettingsToggleItem(icon = Icons.TwoTone.Person, title = "包含词库和学习记录",
                    subtitle = "自造词、词频和个人词库", checked = includePersonal,
                    onCheckedChange = { includePersonal = it; BackupChoices.setIncludePersonal(context, it) })
                SettingsToggleItem(icon = Icons.TwoTone.ContentPaste, title = "包含剪贴板历史",
                    subtitle = "没固定的剪贴板记录也备份", checked = includeClipboardHistory,
                    onCheckedChange = { includeClipboardHistory = it; BackupChoices.setIncludeClipboardHistory(context, it) })
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("手机 ZIP 和跨端 JSON 保存在网盘「${folder.ifBlank { WebDav.DEFAULT_FOLDER }}/backups」。JSON 不含剪贴板和密码，文件未加密，请妥善保管。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(enabled = configured && busy == null, modifier = Modifier.weight(1f).testTag("webdav-upload"), onClick = {
                            run("upload") {
                                val name = withContext(Dispatchers.IO) { WebDavBackup.upload(context, includePersonal, includeClipboardHistory) }
                                backups = null
                                "已上传「$name」"
                            }
                        }) { Text("上传 ZIP") }
                        OutlinedButton(enabled = configured && busy == null, modifier = Modifier.weight(1f).testTag("webdav-list"),
                            onClick = { refreshList() }) { Text("从云端恢复") }
                    }
                    OutlinedButton(enabled = configured && busy == null, modifier = Modifier.fillMaxWidth().testTag("webdav-portable"), onClick = {
                        run("uploadJson") {
                            val result = withContext(Dispatchers.IO) { WebDavBackup.uploadPortable(context, includePersonal) }
                            backups = null
                            result
                        }
                    }) { Text("上传跨端备份（JSON）") }
                    backups?.forEach { entry ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(entry.name, style = MaterialTheme.typography.bodyMedium)
                                Text(listOfNotNull(
                                    entry.modifiedAt.takeIf { it > 0 }?.let {
                                        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(it))
                                    },
                                    entry.size.takeIf { it >= 0 }?.let { android.text.format.Formatter.formatShortFileSize(context, it) },
                                ).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (entry.name.endsWith(".json", true)) {
                                TextButton(enabled = busy == null, onClick = {
                                    run("readJson") {
                                        pendingPortable = withContext(Dispatchers.IO) {
                                            WebDavBackup.downloadPortable(WebDav.config(context), entry.name)
                                        }
                                        ""
                                    }
                                }) { Text("合并") }
                            } else {
                                TextButton(enabled = busy == null, onClick = { pendingRestore = entry.name }) { Text("恢复") }
                            }
                            TextButton(enabled = busy == null, onClick = { pendingDelete = entry.name }) { Text("删除") }
                        }
                    }
                    if (busy != null && busy != "test") Text("正在处理…", style = MaterialTheme.typography.bodySmall)
                    message?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("webdav-message"))
                    }
                }
            })
        }
    }
}
