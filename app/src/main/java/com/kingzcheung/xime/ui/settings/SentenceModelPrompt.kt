package com.kingzcheung.xime.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.kingzcheung.xime.model.CandidateModelCatalog
import com.kingzcheung.xime.model.SentenceModelPrompt
import com.kingzcheung.xime.model.SetupGuidePlanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 设置首页：轻量版没装整句模型时问一次下哪一档（[SentenceModelPrompt]），小模型强烈推荐。 */
@Composable
fun SentenceModelPromptDialog() {
    val context = LocalContext.current
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { show = withContext(Dispatchers.IO) { SentenceModelPrompt.shouldShow(context) } }
    if (!show) return
    fun choose(id: String?) {
        show = false
        SentenceModelPrompt.answer(context, id)
    }
    fun size(id: String) = SentenceModelPrompt.bytes(id).takeIf { it > 0 }?.let { " " + SetupGuidePlanner.mbText(it) }.orEmpty()
    AlertDialog(
        onDismissRequest = { choose(null) },
        modifier = Modifier.testTag("sentence-model-prompt"),
        title = { Text("下载整句模型") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("整句模型让九键、14 键、26 键和双拼打长句更准。轻量版没有自带，建议现在下载；以后也可以在「模型管理」里下。",
                    style = MaterialTheme.typography.bodyMedium)
                Button(onClick = { choose(CandidateModelCatalog.NGRAM_LITE) },
                    modifier = Modifier.fillMaxWidth().testTag("sentence-model-prompt:lite")) {
                    Text("小模型${size(CandidateModelCatalog.NGRAM_LITE)}（强烈推荐）")
                }
                Text("下得快，打字一样快，比不装准得多。", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = { choose(CandidateModelCatalog.NGRAM) },
                    modifier = Modifier.fillMaxWidth().testTag("sentence-model-prompt:full")) {
                    Text("完整模型${size(CandidateModelCatalog.NGRAM)}")
                }
                Text("再准一些，九键和 14 键最明显；建议连着 Wi-Fi 下。", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { choose(null) }, modifier = Modifier.testTag("sentence-model-prompt:later")) { Text("以后再说") } },
    )
}
