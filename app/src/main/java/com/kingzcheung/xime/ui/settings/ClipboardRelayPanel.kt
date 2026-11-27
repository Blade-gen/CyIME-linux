package com.kingzcheung.xime.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import com.kingzcheung.xime.ui.i18n.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.kingzcheung.xime.clipboard.sync.ClipboardRelayChannel
import com.kingzcheung.xime.clipboard.sync.RelayFailure
import com.kingzcheung.xime.clipboard.sync.WindowsDevices
import com.kingzcheung.xime.settings.SettingsPreferences
import kotlinx.coroutines.launch

/**
 * 跨网络同步（用户 11-26 选定只经自己的网盘 WebDAV）：不在同一个 Wi-Fi 时，电脑、手机、平板经网盘里的
 * 加密文件同步复制的文字。和上面的「同步剪贴板」一起工作：开这里会一并打开同步剪贴板。
 */
@Composable
fun ClipboardRelayPanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    remember { ClipboardRelayChannel.initialize(context) }
    val enabled by ClipboardRelayChannel.enabled.collectAsState()
    val configured by ClipboardRelayChannel.configured.collectAsState()
    val status by ClipboardRelayChannel.status.collectAsState()
    val failed by ClipboardRelayChannel.failed.collectAsState()
    val scanned by ClipboardRelayChannel.scannedCode.collectAsState()
    var editing by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf(ClipboardRelayChannel.url.ifEmpty { ClipboardRelayChannel.DEFAULT_URL }) }
    var user by remember { mutableStateOf(ClipboardRelayChannel.user) }
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showCode by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(scanned) {
        scanned?.let { code = it; editing = true; error = null; ClipboardRelayChannel.scannedCode.value = null }
    }
    fun turnOnClipboardSync() {
        SettingsPreferences.setClipboardSyncPluginId(context, WindowsDevices.ID)
        SettingsPreferences.setClipboardSyncEnabled(context, true)
    }
    SettingsSection(title = "跨网络同步", content = {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.settingsSearchAnchor("通过网盘同步", bleed = 16.dp, bleedVertical = 6.dp).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("通过网盘同步")
                    Text("不在同一个 Wi-Fi 时，经你自己的网盘（WebDAV）同步，内容加密后才上传。",
                        style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = enabled || editing, modifier = Modifier.testTag("relay-switch"), onCheckedChange = { on ->
                    error = null
                    when {
                        !on -> { editing = false; ClipboardRelayChannel.setEnabled(context, false) }
                        configured -> { ClipboardRelayChannel.setEnabled(context, true); turnOnClipboardSync() }
                        else -> editing = true
                    }
                })
            }
            if (editing) {
                if (code.isNotEmpty()) Text("已填好同步码，再填你自己的网盘账号就能加入。", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("网盘地址") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("relay-url"))
                OutlinedTextField(value = user, onValueChange = { user = it }, label = { Text("网盘账号") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("relay-user"))
                OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("密码") }, singleLine = true,
                    supportingText = { Text("坚果云要用「安全选项」里生成的应用密码") },
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().testTag("relay-password"))
                OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("同步码（可选）") }, singleLine = true,
                    supportingText = { Text("加入别的设备的同步：在那台设备点「显示同步码」，用上面的「扫码连接电脑」扫，或粘贴到这里。不填就新建。") },
                    modifier = Modifier.fillMaxWidth().testTag("relay-code"))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(enabled = !saving, modifier = Modifier.weight(1f).testTag("relay-save"), onClick = {
                        saving = true; error = null
                        scope.launch {
                            try {
                                ClipboardRelayChannel.configure(context, url, user, password, code)
                                turnOnClipboardSync()
                                editing = false; password = ""; code = ""
                            } catch (e: IllegalArgumentException) { error = e.message }
                            catch (e: RelayFailure) { error = e.message }
                            finally { saving = false }
                        }
                    }) { Text(if (saving) "正在连接网盘…" else "保存并连接") }
                    TextButton(enabled = !saving, onClick = { editing = false; error = null; password = ""; code = "" }) { Text("取消") }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            } else if (enabled) {
                Text(status, style = MaterialTheme.typography.bodyMedium,
                    color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                Text("打开键盘时取一次，键盘开着时每 30 秒取一次；复制时上传。", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { showCode = ClipboardRelayChannel.code() }, modifier = Modifier.testTag("relay-show-code")) { Text("显示同步码") }
                    TextButton(onClick = { editing = true; error = null }) { Text("修改网盘账号") }
                }
            }
        }
    })
    showCode?.let { text ->
        val bitmap = remember(text) { qrBitmap(text) }
        AlertDialog(onDismissRequest = { showCode = null }, confirmButton = { TextButton(onClick = { showCode = null }) { Text("关闭") } },
            title = { Text("同步码") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Image(bitmap, "同步码", Modifier.size(240.dp).background(Color.White).testTag("relay-qr"), filterQuality = FilterQuality.None)
                    Text("在另一台设备上扫码或粘贴这串字加入。同步码就是钥匙，不要发给别人。", style = MaterialTheme.typography.bodyMedium)
                    SelectionContainer { androidx.compose.material3.Text(text, style = MaterialTheme.typography.bodySmall) }
                }
            })
    }
}
