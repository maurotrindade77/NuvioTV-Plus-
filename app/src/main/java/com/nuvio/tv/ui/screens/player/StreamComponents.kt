@file:OptIn(
    androidx.tv.material3.ExperimentalTvMaterial3Api::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class
)

package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.ui.util.isRtlLayout
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import com.nuvio.tv.ui.screens.stream.SourceTabs
import com.nuvio.tv.ui.components.SourceStyle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.Key
import androidx.tv.material3.ExperimentalTvMaterial3Api
import com.nuvio.tv.core.streams.StreamBadgePlacement
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.components.SourceChipItem
import com.nuvio.tv.ui.components.SourceChipStatus
import com.nuvio.tv.ui.components.SourceStatusFilterChip
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.launch as coroutineLaunch
import com.nuvio.tv.ui.components.RefreshFilterChip
import com.nuvio.tv.R

@Composable
internal fun StreamItem(
    stream: Stream,
    focusRequester: FocusRequester? = null,
    requestInitialFocus: Boolean = true,
    isCurrentStream: Boolean = false,
    showFileSizeBadges: Boolean = true,
    showAddonLogo: Boolean = true,
    badgePlacement: StreamBadgePlacement = StreamBadgePlacement.BOTTOM,
    onClick: () -> Unit,
    onFocusChanged: ((Boolean) -> Unit)? = null,
    onUpKey: (() -> Unit)? = null
) {
    com.nuvio.tv.ui.screens.stream.SourceResult(
        stream, showFileSizeBadges, showAddonLogo, badgePlacement, onClick = onClick,
        focusRequester = focusRequester.takeIf { requestInitialFocus }, onFocusChanged = onFocusChanged,
        onUpKey = onUpKey, isCurrentStream = isCurrentStream
    )
}

/**
 * Chips sit in a LazyRow, so a chip scrolled out of view has no focus node and
 * requestFocus() on it fails without moving focus. Scroll it into the row first.
 */
internal suspend fun LazyListState.focusChip(index: Int, chipFocusRequesters: List<FocusRequester>): Boolean {
    val requester = chipFocusRequesters.getOrNull(index) ?: return false
    if (layoutInfo.visibleItemsInfo.none { it.index == index }) {
        scrollToItem(index)
        withFrameNanos {}
    }
    return runCatching { requester.requestFocus() }.getOrDefault(false)
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun AddonFilterChips(
    addons: List<String>,
    sourceChips: List<SourceChipItem> = emptyList(),
    selectedAddon: String?,
    isStillFetching: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    onAddonSelected: (String?) -> Unit,
    externalFocusRequesters: List<FocusRequester>? = null,
    externalOrderedNames: List<String>? = null,
    onUpKey: (() -> Unit)? = null,
    onDownKey: (() -> Unit)? = null,
    onFocusIndexChanged: (Int) -> Unit = {},
    chipListState: LazyListState = rememberLazyListState(),
    debugTag: String = "AddonFilterChips"
) {
    val isRtl = isRtlLayout()
    val tabs = remember(addons, sourceChips) { SourceTabs(addons, sourceChips) }
    val orderedNames = externalOrderedNames ?: tabs.names
    val hasRefresh = onRefresh != null
    val refreshFocusRequester = remember { FocusRequester() }
    val allFocusRequester = remember { FocusRequester() }
    val addonFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val focusRequesters = externalFocusRequesters ?: remember(orderedNames) {
        buildList {
            if (hasRefresh) add(refreshFocusRequester)
            add(allFocusRequester)
            orderedNames.forEach { addon ->
                add(addonFocusRequesters.getOrPut(addon) { FocusRequester() })
            }
        }
    }

    var chipRowHasFocus by remember { mutableStateOf(false) }
    var refreshHasFocus by remember { mutableStateOf(false) }
    var focusedChipIndex by remember { mutableStateOf(
        if (hasRefresh) {
            if (selectedAddon == null) 1 else (orderedNames.indexOf(selectedAddon) + 2).coerceAtLeast(1)
        } else {
            if (selectedAddon == null) 0 else (orderedNames.indexOf(selectedAddon) + 1).coerceAtLeast(0)
        }
    ) }
    LaunchedEffect(selectedAddon, orderedNames) {
        if (refreshHasFocus || focusedChipIndex == 0) return@LaunchedEffect
        val maxIndex = if (hasRefresh) orderedNames.size + 1 else orderedNames.size
        if (focusedChipIndex > maxIndex) {
            focusedChipIndex = maxIndex.coerceAtLeast(if (hasRefresh) 1 else 0)
        }
        val currentAddonAtFocus = if (hasRefresh) {
            if (focusedChipIndex == 1) null else orderedNames.getOrNull(focusedChipIndex - 2)
        } else {
            if (focusedChipIndex == 0) null else orderedNames.getOrNull(focusedChipIndex - 1)
        }
        if (currentAddonAtFocus == selectedAddon) return@LaunchedEffect
        val idx = if (hasRefresh) {
            if (selectedAddon == null) 1 else (orderedNames.indexOf(selectedAddon) + 2).coerceAtLeast(1)
        } else {
            if (selectedAddon == null) 0 else (orderedNames.indexOf(selectedAddon) + 1).coerceAtLeast(0)
        }
        focusedChipIndex = idx.coerceIn(0, maxIndex)
        // When orderedNames changed (new addon arrived) and chip row has focus,
        // move actual focus to the correct chip so highlight doesn't stick on the wrong one.
        if (chipRowHasFocus) {
            withFrameNanos {}
            chipListState.focusChip(idx, focusRequesters)
        }
    }
    val scope = rememberCoroutineScope()
    val lastKeyRepeatDispatchRef = remember { java.util.concurrent.atomic.AtomicLong(0L) }
    var focusJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun moveFocusTo(targetIndex: Int) {
        focusJob?.cancel()
        focusedChipIndex = targetIndex
        if (hasRefresh && targetIndex == 0) {
            refreshHasFocus = true
            focusJob = scope.coroutineLaunch {
                withFrameNanos {}
                chipListState.focusChip(0, focusRequesters)
            }
            return
        }

        refreshHasFocus = false
        val selectedFilter = if (hasRefresh) {
            if (targetIndex == 1) null else orderedNames.getOrNull(targetIndex - 2)
        } else {
            if (targetIndex == 0) null else orderedNames.getOrNull(targetIndex - 1)
        }
        onAddonSelected(selectedFilter)
        focusJob = scope.coroutineLaunch {
            chipListState.focusChip(targetIndex, focusRequesters)
        }
    }

    // While focus is in the results, keep the selected chip in view so the row
    // shows it and it can take focus again.
    LaunchedEffect(focusedChipIndex) {
        val visibleItems = chipListState.layoutInfo.visibleItemsInfo
        if (focusedChipIndex >= 0 && !chipRowHasFocus &&
            visibleItems.isNotEmpty() && visibleItems.none { it.index == focusedChipIndex }
        ) {
            chipListState.scrollToItem(focusedChipIndex)
        }
    }

    // Return to All when the selected provider disappears. Keep list focus in the results.
    LaunchedEffect(selectedAddon, orderedNames) {
        if (selectedAddon != null && selectedAddon !in orderedNames) {
            if (chipRowHasFocus) moveFocusTo(if (hasRefresh) 1 else 0)
            else onAddonSelected(null)
        }
    }

    LazyRow(
        state = chipListState,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(vertical = 4.dp),
        modifier = Modifier
            .onFocusChanged { focusState ->
                val hasFocus = focusState.hasFocus
                if (hasFocus && !chipRowHasFocus && isRtl) {
                    scope.coroutineLaunch {
                        withFrameNanos {}
                        chipListState.focusChip(focusedChipIndex, focusRequesters)
                    }
                }
                chipRowHasFocus = hasFocus
            }
            .onKeyEvent { event ->
                if (event.nativeKeyEvent.action != android.view.KeyEvent.ACTION_DOWN) return@onKeyEvent false

                // Throttle rapid key repeats (long-press)
                if (event.nativeKeyEvent.repeatCount > 0) {
                    val now = android.os.SystemClock.uptimeMillis()
                    if (now - lastKeyRepeatDispatchRef.get() < SourceStyle.repeatMs) return@onKeyEvent true
                    lastKeyRepeatDispatchRef.set(now)
                }

                if (event.key == androidx.compose.ui.input.key.Key.DirectionUp && onUpKey != null) {
                    onUpKey()
                    return@onKeyEvent true
                }
                if (event.key == Key.DirectionDown && onDownKey != null) {
                    onDownKey()
                    return@onKeyEvent true
                }

                if (event.key != Key.DirectionLeft && event.key != Key.DirectionRight) return@onKeyEvent false
                val all = if (hasRefresh) 1 else 0
                val step = if ((event.key == Key.DirectionRight) != isRtl) 1 else -1
                var next = focusedChipIndex + step
                while (next in focusRequesters.indices) {
                    if (next <= all || orderedNames[next - all - 1] in tabs.enabled) {
                        moveFocusTo(next)
                        break
                    }
                    next += step
                }
                true
            }
    ) {
        if (onRefresh != null) {
            item {
                RefreshFilterChip(
                    onClick = onRefresh,
                    isLoading = isStillFetching,
                    onFocusChanged = { isFocused ->
                        refreshHasFocus = isFocused
                        if (isFocused) {
                            focusedChipIndex = 0
                            onFocusIndexChanged(0)
                        }
                    },
                    modifier = Modifier
                        .focusRequester(focusRequesters[0])
                        .focusProperties { canFocus = focusedChipIndex == 0 }
                )
            }
        }

        item {
            val isAllSelected = selectedAddon == null && !refreshHasFocus
            val allChipIndex = if (hasRefresh) 1 else 0
            SourceStatusFilterChip(
                name = stringResource(R.string.stream_filter_all),
                isSelected = isAllSelected,
                status = SourceChipStatus.SUCCESS,
                isSelectable = true,
                onClick = { onAddonSelected(null) },
                modifier = Modifier
                    .focusRequester(focusRequesters[allChipIndex])
                    .onFocusChanged {
                        if (it.isFocused) {
                            focusedChipIndex = allChipIndex
                            refreshHasFocus = false
                            onFocusIndexChanged(allChipIndex)
                        }
                    }
            )
        }

        items(orderedNames.size, key = { orderedNames[it] }) { i ->
            val addon = orderedNames[i]
            val chipStatus = tabs.status[addon] ?: SourceChipStatus.SUCCESS
            val isSelectable = addon in tabs.enabled
            val requesterIdx = if (hasRefresh) i + 2 else i + 1
            SourceStatusFilterChip(
                name = addon,
                isSelected = selectedAddon == addon,
                status = chipStatus,
                isSelectable = isSelectable,
                onClick = { if (isSelectable) onAddonSelected(addon) },
                modifier = Modifier
                    .focusRequester(focusRequesters[requesterIdx])
                    .onFocusChanged {
                        if (it.isFocused) {
                            focusedChipIndex = requesterIdx
                            refreshHasFocus = false
                            onFocusIndexChanged(requesterIdx)
                        }
                    }
            )
        }
    }
}
