package com.kingzcheung.xime.ui.keyboard

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kingzcheung.xime.clipboard.ClipboardLiveQuery
import com.kingzcheung.xime.clipboard.ClipboardManager
import com.kingzcheung.xime.data.EmojiSearch
import com.kingzcheung.xime.data.EmojiSearchIndex
import com.kingzcheung.xime.data.RecentUsageStore
import com.kingzcheung.xime.service.CandidateState
import com.kingzcheung.xime.service.shownPreedit
import com.kingzcheung.xime.settings.InputProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val EMOJI_SEARCH_CELL_DP = 44

/**
 * Emoji above the search field, where clipboard search shows its records: the field is read the
 * same way (committed text, plus the word still being composed as its pinyin initials; on the 9-key
 * keypad, its keys). With nothing typed it shows 最近使用, like the panel's first page.
 */
@Composable
internal fun EmojiSearchResults(
    clipboard: ClipboardManager,
    candidateState: State<CandidateState>,
    t9: Boolean,
    profile: InputProfile,
    backgroundColor: Color,
    textColor: Color,
    onSelect: (String) -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    // The search bar writes its text here for both searches; closing emoji search clears it.
    val field by clipboard.boardQuery.collectAsStateWithLifecycle()
    val composing = candidateState.value.let { if (it.isComposing) it.shownPreedit(profile) else "" }
    // The word the composition would give (开心 for kai'xin) leads; its initials alone match too much.
    val candidate = candidateState.value.let { if (it.isComposing) it.candidates.firstOrNull() else null }
    val query = remember(field, composing, t9) { ClipboardLiveQuery(field, composing, t9) }
    val index by produceState<EmojiSearchIndex?>(null, context) { value = EmojiSearch.index(context) }
    val recent = remember { RecentUsageStore.get(context, RecentUsageStore.KEY_RECENT_EMOJIS) }
    var results by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(query, candidate, index) {
        val ready = index ?: return@LaunchedEffect
        if (query.isBlank) { results = null; return@LaunchedEffect }
        delay(60) // Typing a word does not search per key.
        results = withContext(Dispatchers.Default) { ready.search(query, candidate) }
    }
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(Unit) { reveal.animateTo(1f, keyboardPanelMotion(true)) }
    val shown = if (query.isBlank) recent else results.orEmpty()
    Box(modifier.clipToBounds().testTag("emoji-search-results")) {
        Box(Modifier.fillMaxSize().keyboardPanelBackground(backgroundColor).graphicsLayer {
            translationY = (1f - reveal.value) * size.height
            alpha = reveal.value
        }) {
            when {
                shown.isNotEmpty() -> LazyVerticalGrid(GridCells.Adaptive(EMOJI_SEARCH_CELL_DP.dp), Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    items(shown, key = { it }) { emoji ->
                        EmojiButton(emoji, { onSelect(emoji) },
                            Modifier.height(EMOJI_SEARCH_CELL_DP.dp).testTag("emoji-search:$emoji"),
                            EMOJI_SEARCH_CELL_DP.toFloat())
                    }
                }
                query.isBlank -> PanelEmptyHint("输入中文、拼音首字母或英文", textColor, Modifier.fillMaxSize())
                // Still reading the table, or a word still being typed: no "nothing found" flash.
                index == null || results == null -> Unit
                else -> PanelEmptyHint("没有找到「${query.display}」的表情", textColor, Modifier.fillMaxSize())
            }
        }
    }
}
