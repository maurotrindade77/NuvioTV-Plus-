@file:OptIn(
    androidx.tv.material3.ExperimentalTvMaterial3Api::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class
)

package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.ui.util.isRtlLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch as coroutineLaunch
import kotlinx.coroutines.flow.first
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.components.SourceChipStatus
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.screens.stream.ManualStreamFilterChip
import com.nuvio.tv.ui.screens.stream.ManualStreamFilterRow
import com.nuvio.tv.ui.screens.stream.unknownOnlyLanguageCount
import com.nuvio.tv.ui.screens.stream.unknownLanguageSummary
import com.nuvio.tv.ui.screens.stream.ManualStreamSelection
import com.nuvio.tv.ui.screens.stream.streamLanguageLabel
import com.nuvio.tv.ui.screens.stream.streamQualityLabel
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.ui.util.localizeEpisodeTitle
import androidx.compose.ui.platform.LocalContext

@Composable
internal fun StreamSourcesSidePanel(
    uiState: PlayerUiState,
    currentFilename: String?,
    streamsFocusRequester: FocusRequester,
    onClose: () -> Unit,
    onReload: () -> Unit,
    onAddonFilterSelected: (String?) -> Unit,
    onManualFilterSelected: (ManualStreamSelection) -> Unit,
    onClearFilters: () -> Unit,
    onStreamSelected: (Stream) -> Unit,
    onExpandStreams: () -> Unit = {},
    onSkipLiveRepeat: () -> Unit = {},
    onCheckedSwitch: ((Stream) -> Boolean)? = null,
    review: (suspend (Stream, (HlsSceneAudit.Status) -> Unit) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (com.nuvio.tv.ui.screens.stream.isManualVod(uiState.contentType,uiState.currentEpisode != null,
            uiState.channelRoute || uiState.isLive)) {
        androidx.compose.runtime.key(uiState.selectorProfile,uiState.currentVideoId,uiState.currentSeason,uiState.currentEpisode) {
            Column(modifier.fillMaxHeight().width(520.dp).background(NuvioTheme.colors.BackgroundElevated).padding(16.dp)) {
                Text(listOf(stringResource(R.string.sources_title), uiState.title).filter { it.isNotBlank() }.joinToString(" · "),
                    color=NuvioTheme.colors.TextPrimary,maxLines=1,overflow=TextOverflow.Ellipsis)
                val active = remember(uiState.sourceAllStreams,uiState.currentStreamInfoHash,uiState.currentStreamFileIdx,
                    uiState.currentStreamAddonName,uiState.playingOrigin,uiState.currentStreamUrl,
                    uiState.currentStreamName,uiState.currentStreamDescription,currentFilename) {
                    findCurrentStreamIndex(uiState.sourceAllStreams,uiState.currentStreamInfoHash,uiState.currentStreamFileIdx,
                        uiState.currentStreamAddonName,uiState.currentStreamUrl,uiState.currentStreamName,
                        uiState.currentStreamDescription,currentFilename,uiState.playingOrigin)
                }
                com.nuvio.tv.ui.screens.stream.ManualSourceBrowser(
                    com.nuvio.tv.ui.screens.stream.SourceSurface.CURRENT,uiState.selectorProfile,uiState.sourceAllStreams,
                    uiState.sourceGeneration,uiState.sourceChips,uiState.sourceProgress,uiState.isLoadingSourceStreams,
                    uiState.sourceStreamsError,uiState.sourceSelectedAddonFilter,onAddonFilterSelected,onClearFilters,onReload,
                    { stream,_ -> onStreamSelected(stream) },onExpandStreams,onClose,active,uiState.playingLabel(),
                    installationOrder = uiState.sourceInstallations, pendingAll = uiState.sourceFallbackAddonFilter != null,
                    showAddonLogo = uiState.showAddonLogo,
                    showFileSizeBadges = uiState.showFileSizeBadges,
                    badgePlacement = uiState.streamBadgePlacement)
            }
        }
        return
    }
    // Only intercept an explicit choice in this panel. Automatic repair, autoplay
    // and VOD must never have to answer a dialog.
    var proposed by remember(uiState.selectorProfile, uiState.currentVideoId, uiState.sourceGeneration,
        uiState.currentStreamUrl, uiState.showSourcesPanel) { mutableStateOf<Stream?>(null) }
    fun choose(stream: Stream) {
        if (uiState.confirmLiveChange(stream)) proposed = stream else onStreamSelected(stream)
    }
    proposed?.let { target ->
        val valid = uiState.sourceAllStreams.singleOrNull { it.getStreamUrl() == target.getStreamUrl() } === target &&
            uiState.confirmLiveChange(target) && !uiState.isRenewingPlaybackSource
        if (!valid) {
            LaunchedEffect(target) { proposed = null }
        } else {
            var status by remember(target) { mutableStateOf(HlsSceneAudit.Status.UNAVAILABLE) }
            // A checked choice waits only on the dialog. The original source
            // keeps playing. No timer, retry or stale callback may choose for us.
            var round by remember(target) { mutableStateOf(0) }
            var waiting by remember(target) { mutableStateOf(false) }
            var kept by remember(target) { mutableStateOf(false) }
            fun finishChecked(result: HlsSceneAudit.Status) {
                if (!waiting || proposed !== target || result == HlsSceneAudit.Status.CHECKING) return
                waiting = false
                if (result == HlsSceneAudit.Status.UNIQUE && onCheckedSwitch?.invoke(target) == true) {
                    proposed = null
                } else {
                    kept = true
                }
            }
            val launchRound = round
            LaunchedEffect(target,launchRound) {
                review?.invoke(target) { result ->
                    if (round == launchRound && proposed === target) {
                        status = result
                        finishChecked(result)
                    }
                }
                if (round == launchRound && proposed === target && waiting)
                    finishChecked(HlsSceneAudit.Status.UNAVAILABLE)
            }
            androidx.compose.ui.window.Dialog(onDismissRequest = { proposed = null }) {
                val stay = remember { FocusRequester() }
                Column(Modifier.width(440.dp).clip(RoundedCornerShape(20.dp))
                    .background(NuvioTheme.colors.BackgroundElevated).padding(28.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Text(stringResource(R.string.live_change_title), style = MaterialTheme.typography.headlineSmall,
                        color = NuvioTheme.colors.TextPrimary)
                    Text(stringResource(if (kept) R.string.live_checked_kept
                        else if (waiting) R.string.live_checked_wait
                        else when (status) {
                        HlsSceneAudit.Status.EXPIRED -> R.string.live_checked_expired
                        HlsSceneAudit.Status.CHECKING -> R.string.live_checking
                        HlsSceneAudit.Status.SHORT_TAIL -> R.string.live_short
                        HlsSceneAudit.Status.UNIQUE -> R.string.live_candidate
                        HlsSceneAudit.Status.AMBIGUOUS -> R.string.live_ambiguous
                        else -> R.string.live_change_warning
                    }), style = MaterialTheme.typography.bodyLarge,
                        color = NuvioTheme.colors.TextSecondary)
                    DialogButton(stringResource(R.string.live_change_stay), {
                        proposed = null
                        onClose()
                    }, isPrimary = true, modifier = Modifier.focusRequester(stay))
                    val returning = uiState.liveSourceReturn?.resolve(uiState) === target
                    val canCheck = onCheckedSwitch != null && review != null && !kept && !uiState.tunnelingEnabled
                    if (canCheck) {
                        DialogButton(stringResource(if (waiting) R.string.live_checked_cancel else R.string.live_checked_switch), {
                            if (waiting) {
                                waiting = false
                                proposed = null
                            } else if (proposed === target) {
                                waiting = true
                                when (status) {
                                    HlsSceneAudit.Status.CHECKING -> Unit
                                    // One fresh, explicit request after a lapse. The old
                                    // proof is gone. Never reset its clock or poll the server.
                                    HlsSceneAudit.Status.EXPIRED -> {
                                        status = HlsSceneAudit.Status.CHECKING
                                        round++
                                    }
                                    else -> finishChecked(status)
                                }
                            }
                        }, isPrimary = false)
                    }
                    // The previous stream may be tens of seconds ahead. On return,
                    // offer the risky override only after a failed explicit check.
                    if (!waiting && (!returning || !canCheck)) {
                        DialogButton(stringResource(R.string.live_change_accept), {
                            if (!waiting && proposed === target) {
                                proposed = null
                                onStreamSelected(target)
                            }
                        }, isPrimary = false)
                    }
                }
                LaunchedEffect(kept) { stay.requestFocus() }
            }
        }
    }
    val isRtl = isRtlLayout()
    val streamListState = rememberLazyListState()
    var userMovedFromFirstResult by remember { mutableStateOf(false) }
    var firstResultFocusAssigned by remember { mutableStateOf(false) }
    var firstStreamFocusRequestId by remember { mutableStateOf(0) }
    var listHasFocus by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var focusJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val closeButtonFocusRequester = remember { FocusRequester() }
    val languageFocus = remember { FocusRequester() }
    val qualityFocus = remember { FocusRequester() }
    val manualFiltersVisible = uiState.sourceAllStreams.isNotEmpty()
    val unknownLanguages = unknownOnlyLanguageCount(uiState.sourceLanguageOptions)
    val filtersActive = uiState.sourceSelectedAddonFilter != null ||
        uiState.sourceManualSelection != ManualStreamSelection()

    val orderedAddonNames = remember(uiState.sourceAvailableAddons, uiState.sourceChips) {
        buildList {
            addAll(uiState.sourceAvailableAddons)
            uiState.sourceChips.forEach { if (it.name !in this) add(it.name) }
        }
    }
    val refreshFocusRequester = remember { FocusRequester() }
    val allFocusRequester = remember { FocusRequester() }
    val addonFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val chipFocusRequesters = remember(orderedAddonNames) {
        // Remove stale entries for addons that no longer exist
        addonFocusRequesters.keys.retainAll(orderedAddonNames.toSet())
        buildList {
            add(refreshFocusRequester)
            add(allFocusRequester)
            orderedAddonNames.forEach { addon ->
                add(addonFocusRequesters.getOrPut(addon) { FocusRequester() })
            }
        }
    }

    var navigationOrder by remember(uiState.sourceGeneration, uiState.sourceSelectedAddonFilter, uiState.sourceManualSelection) {
        mutableStateOf(emptyList<String>())
    }
    val rows = remember(uiState.sourceFilteredStreams, navigationOrder) {
        com.nuvio.tv.ui.screens.stream.streamRows(uiState.sourceFilteredStreams, navigationOrder)
    }
    val streamKeys = remember(rows) { rows.map { it.key } }
    val firstStreamKey = streamKeys.firstOrNull()
    val currentStreamIndex = remember(
        uiState.sourceFilteredStreams,
        uiState.currentStreamInfoHash,
        uiState.currentStreamFileIdx,
        uiState.currentStreamAddonName,
        uiState.currentStreamUrl,
        uiState.currentStreamName,
        uiState.currentStreamDescription,
        currentFilename
    ) {
        findCurrentStreamIndex(
            streams = uiState.sourceFilteredStreams,
            currentStreamInfoHash = uiState.currentStreamInfoHash,
            currentStreamFileIdx = uiState.currentStreamFileIdx,
            currentStreamAddonName = uiState.currentStreamAddonName,
            currentStreamUrl = uiState.currentStreamUrl,
            currentStreamName = uiState.currentStreamName,
            currentStreamDescription = uiState.currentStreamDescription,
            currentFilename = currentFilename
        )
    }
    // The panel opens on the stream playing now, falling back to the first result.
    val currentStreamKey = rows.firstOrNull { it.position == currentStreamIndex }?.key
    val streamFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    streamFocusRequesters.keys.retainAll(streamKeys.toSet())
    streamKeys.forEach { key ->
        streamFocusRequesters.getOrPut(key) { FocusRequester() }
    }
    var firstCardHasFocus by remember(firstStreamKey) { mutableStateOf(false) }

    var focusedStreamKey by remember { mutableStateOf<String?>(null) }
    var returnHasFocus by remember { mutableStateOf(false) }
    var closeButtonHasFocus by remember { mutableStateOf(false) }
    var chipsHasFocus by remember { mutableStateOf(false) }
    var filtersHaveFocus by remember { mutableStateOf(false) }

    LaunchedEffect(streamKeys, focusedStreamKey, userMovedFromFirstResult) {
        if (!userMovedFromFirstResult) return@LaunchedEffect
        val key = focusedStreamKey ?: return@LaunchedEffect
        val newIndex = streamKeys.indexOf(key)
        if (newIndex < 0) return@LaunchedEffect
        val firstVisible = streamListState.firstVisibleItemIndex
        val lastVisible = streamListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: firstVisible
        if (newIndex < firstVisible || newIndex > lastVisible) {
            streamListState.scrollToItem(newIndex)
        }
        if (returnHasFocus || closeButtonHasFocus || chipsHasFocus || filtersHaveFocus) return@LaunchedEffect
        val requester = if (key == firstStreamKey) {
            streamsFocusRequester
        } else {
            streamFocusRequesters[key]
        }
        if (requester != null) {
            withFrameNanos { }
            runCatching { requester.requestFocus() }
        }
    }

    // Keep focus inside the panel while waiting for the first source result.
    LaunchedEffect(firstStreamKey) {
        if (firstStreamKey != null || userMovedFromFirstResult) return@LaunchedEffect
        withFrameNanos { }
        val hasAddonChips = orderedAddonNames.isNotEmpty() ||
            uiState.sourceAvailableAddons.isNotEmpty() || uiState.sourceChips.isNotEmpty()
        runCatching {
            if (hasAddonChips) allFocusRequester.requestFocus()
            else closeButtonFocusRequester.requestFocus()
        }
    }

    // Focus the first result as soon as one is available, unless the user has moved elsewhere.
    LaunchedEffect(uiState.isLoadingSourceStreams, firstStreamKey, userMovedFromFirstResult, firstResultFocusAssigned) {
        if (firstStreamKey != null &&
            !userMovedFromFirstResult && !firstResultFocusAssigned
        ) {
            firstResultFocusAssigned = true
            firstStreamFocusRequestId += 1
        }
    }

    // Results keep arriving, so the playing stream may show up after the first one. Move to it
    // then, unless the user has moved already.
    var currentStreamFocusAssigned by remember { mutableStateOf(false) }
    LaunchedEffect(currentStreamKey, userMovedFromFirstResult) {
        if (currentStreamKey != null && !userMovedFromFirstResult && !currentStreamFocusAssigned) {
            currentStreamFocusAssigned = true
            firstStreamFocusRequestId += 1
        }
    }

    // When on "All" tab and new results arrive above the focused stream, move focus to the new first item.
    var trackedFirstStreamKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(firstStreamKey, uiState.sourceSelectedAddonFilter, listHasFocus) {
        if (uiState.sourceSelectedAddonFilter != null) {
            trackedFirstStreamKey = firstStreamKey
            return@LaunchedEffect
        }
        if (firstStreamKey != null && trackedFirstStreamKey != null &&
            firstStreamKey != trackedFirstStreamKey &&
            listHasFocus && !userMovedFromFirstResult
        ) {
            firstStreamFocusRequestId += 1
        }
        trackedFirstStreamKey = firstStreamKey
    }

    LaunchedEffect(firstStreamFocusRequestId, firstStreamKey, currentStreamKey, userMovedFromFirstResult) {
        val requestedKey = currentStreamKey ?: firstStreamKey
        if (firstStreamFocusRequestId <= 0 || requestedKey == null || userMovedFromFirstResult) {
            return@LaunchedEffect
        }
        val index = streamKeys.indexOf(requestedKey).coerceAtLeast(0)
        streamListState.scrollToItem(index)
        snapshotFlow {
            streamListState.layoutInfo.visibleItemsInfo.any { it.index == index }
        }.first { it }
        withFrameNanos { }
        if (index == 0) {
            if (!firstCardHasFocus) runCatching { streamsFocusRequester.requestFocus() }
        } else if (focusedStreamKey != requestedKey || !listHasFocus) {
            runCatching { streamFocusRequesters[requestedKey]?.requestFocus() }
        }
    }

    val chipListState = rememberLazyListState()
    fun requestChipFocus(index: Int) {
        if (index !in chipFocusRequesters.indices) return
        userMovedFromFirstResult = true
        focusJob?.cancel()
        focusJob = scope.coroutineLaunch {
            withFrameNanos { }
            chipListState.focusChip(index, chipFocusRequesters)
        }
    }

    // Called when navigating tabs horizontally from within the stream list
    fun onAddonFilterSelectedGuarded(addon: String?) {
        userMovedFromFirstResult = true
        val targetRequester = if (addon == null) {
            chipFocusRequesters.getOrNull(1)
        } else {
            addonFocusRequesters[addon]
        }
        focusJob?.cancel()
        // Focus the chip before the results change: once the focused card is gone,
        // Compose would otherwise park focus on another chip first.
        focusJob = scope.coroutineLaunch(start = CoroutineStart.UNDISPATCHED) {
            chipListState.focusChip(chipFocusRequesters.indexOf(targetRequester), chipFocusRequesters)
        }
        onAddonFilterSelected(addon)
    }

    LaunchedEffect(uiState.sourceSelectedAddonFilter, uiState.sourceManualSelection) {
        if (!userMovedFromFirstResult) return@LaunchedEffect
        streamListState.scrollToItem(0)
    }

    Box(
        modifier = modifier
            .fillMaxHeight()
            .width(520.dp)
            .clip(RoundedCornerShape(topStart = NuvioTheme.spacing.lg, bottomStart = NuvioTheme.spacing.lg))
            .background(NuvioTheme.colors.BackgroundElevated)
    ) {
        Column(modifier = Modifier.padding(NuvioTheme.spacing.xl)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.sources_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = NuvioTheme.colors.TextPrimary
                )

                uiState.liveSourceReturn?.resolve(uiState)?.let { source ->
                    DialogButton(
                        text = stringResource(R.string.live_return_source),
                        onClick = { choose(source) },
                        isPrimary = false,
                        modifier = Modifier.onFocusChanged {
                            returnHasFocus = it.isFocused
                            if (it.isFocused) userMovedFromFirstResult = true
                        }
                    )
                }
                DialogButton(
                    text = stringResource(R.string.sources_close),
                    onClick = onClose,
                    isPrimary = false,
                    modifier = Modifier
                        .focusRequester(closeButtonFocusRequester)
                        .onFocusChanged { closeButtonHasFocus = it.isFocused }
                        .onKeyEvent { event ->
                            if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                                event.key == Key.DirectionDown
                            ) {
                                val activeIdx = if (uiState.sourceSelectedAddonFilter == null) 1
                                    else (orderedAddonNames.indexOf(uiState.sourceSelectedAddonFilter) + 2).coerceAtLeast(1)
                                requestChipFocus(activeIdx)
                                true
                            } else false
                        }
                )
            }

            Spacer(modifier = Modifier.height(NuvioTheme.spacing.lg))

            if (uiState.canSkipLiveRepeat) {
                DialogButton(stringResource(R.string.live_skip_repeat), onSkipLiveRepeat,
                    isPrimary = true, modifier = Modifier.onFocusChanged {
                        if (it.isFocused) userMovedFromFirstResult = true
                    })
                Spacer(modifier = Modifier.height(NuvioTheme.spacing.md))
            }

            // Current content info
            val context = LocalContext.current
            val seasonEpisodeCode = if (uiState.currentSeason != null && uiState.currentEpisode != null) {
                stringResource(
                    R.string.season_episode_format,
                    uiState.currentSeason,
                    uiState.currentEpisode
                )
            } else {
                null
            }
            val localizedEpisodeTitle = uiState.currentEpisodeTitle
                ?.takeIf { it.isNotBlank() }
                ?.localizeEpisodeTitle(context)
            val contentInfoText = when {
                seasonEpisodeCode != null && localizedEpisodeTitle != null -> "$seasonEpisodeCode • $localizedEpisodeTitle"
                seasonEpisodeCode != null -> seasonEpisodeCode
                else -> uiState.title
            }
            Text(
                text = contentInfoText,
                style = MaterialTheme.typography.bodyLarge,
                color = NuvioTheme.extendedColors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(NuvioTheme.spacing.lg))

            AnimatedVisibility(
                visible = uiState.sourceChips.isNotEmpty() || uiState.sourceAvailableAddons.isNotEmpty(),
                enter = fadeIn(animationSpec = tween(200)),
                exit = fadeOut(animationSpec = tween(120))
            ) {
                Box(modifier = Modifier.onFocusChanged { chipsHasFocus = it.hasFocus }) {
                    AddonFilterChips(
                        addons = uiState.sourceAvailableAddons,
                        sourceChips = uiState.sourceChips,
                        selectedAddon = uiState.sourceSelectedAddonFilter,
                        isStillFetching = uiState.isLoadingSourceStreams ||
                            uiState.sourceChips.any { it.status == SourceChipStatus.LOADING },
                        onRefresh = {
                            userMovedFromFirstResult = false
                            firstResultFocusAssigned = false
                            onReload()
                        },
                        onAddonSelected = {
                            userMovedFromFirstResult = true
                            onAddonFilterSelected(it)
                        },
                        externalFocusRequesters = chipFocusRequesters,
                        externalOrderedNames = orderedAddonNames,
                        chipListState = chipListState,
                        onUpKey = {
                            userMovedFromFirstResult = true
                            try { closeButtonFocusRequester.requestFocus() } catch (_: Exception) {}
                        },
                        onFocusIndexChanged = { index ->
                            if (index != 1) userMovedFromFirstResult = true
                        },
                        debugTag = "SourcesSidePanel"
                    )
                }
            }

            if (manualFiltersVisible) {
                Column(
                    modifier = Modifier.onFocusChanged {
                        filtersHaveFocus = it.hasFocus
                        if (it.hasFocus) userMovedFromFirstResult = true
                    }
                        .onPreviewKeyEvent { event ->
                            if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                userMovedFromFirstResult = true
                            }
                            false
                        },
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    ManualStreamFilterRow(
                        title = stringResource(R.string.stream_filter_language),
                        options = uiState.sourceLanguageOptions,
                        selected = uiState.sourceManualSelection.language,
                        firstFocus = languageFocus,
                        onSelect = { language ->
                            userMovedFromFirstResult = true
                            onManualFilterSelected(uiState.sourceManualSelection.copy(language = language))
                        },
                        optionLabel = { streamLanguageLabel(it) },
                        summary = unknownLanguageSummary(unknownLanguages),
                        fallbackFocus = qualityFocus,
                    )
                    ManualStreamFilterRow(
                        title = stringResource(R.string.stream_filter_quality),
                        options = uiState.sourceQualityOptions,
                        selected = uiState.sourceManualSelection.height,
                        firstFocus = qualityFocus,
                        onSelect = { height ->
                            userMovedFromFirstResult = true
                            onManualFilterSelected(uiState.sourceManualSelection.copy(height = height))
                        },
                        optionLabel = { streamQualityLabel(it) },
                    )
                    if (filtersActive) {
                        ManualStreamFilterChip(stringResource(R.string.stream_filter_clear), false, {
                            userMovedFromFirstResult = true
                            qualityFocus.requestFocus()
                            onClearFilters()
                        })
                    }
                }
            }
            Spacer(modifier = Modifier.height(NuvioTheme.spacing.lg))

            when {
                uiState.sourceStreamsError != null -> {
                    Text(
                        text = uiState.sourceStreamsError,
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                }

                uiState.sourceFilteredStreams.isEmpty() && uiState.isLoadingSourceStreams -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = NuvioTheme.spacing.xl),
                        contentAlignment = Alignment.Center
                    ) {
                        LoadingIndicator()
                    }
                }

                uiState.sourceFilteredStreams.isEmpty() -> {
                    Text(
                        text = stringResource(R.string.sources_no_streams),
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White.copy(alpha = 0.7f)
                    )
                }

                else -> {
                    val lastKeyRepeatDispatchRef = remember { java.util.concurrent.atomic.AtomicLong(0L) }

                    val lastVisibleIndex = remember(streamListState) {
                        androidx.compose.runtime.derivedStateOf {
                            streamListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                        }
                    }
                    LaunchedEffect(lastVisibleIndex.value, uiState.sourceFilteredStreams.size) {
                        if (lastVisibleIndex.value >= uiState.sourceFilteredStreams.size - 20) {
                            onExpandStreams()
                        }
                    }

                    LazyColumn(
                        state = streamListState,
                        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm),
                        contentPadding = PaddingValues(
                            start = NuvioTheme.spacing.sm,
                            top = 14.dp,
                            end = NuvioTheme.spacing.sm,
                            bottom = NuvioTheme.spacing.sm
                        ),
                        modifier = Modifier
                            .fillMaxHeight()
                            .onFocusChanged { listHasFocus = it.hasFocus }
                            .onPreviewKeyEvent { event ->
                                if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                                    (event.key == Key.DirectionDown || event.key == Key.DirectionUp || event.key == Key.DirectionCenter || event.key == Key.Enter)) {
                                    userMovedFromFirstResult = true
                                    if (navigationOrder.isNotEmpty() || uiState.isLoadingSourceStreams ||
                                        uiState.sourceChips.any { it.status == SourceChipStatus.LOADING }) navigationOrder = streamKeys
                                }
                                false
                            }
                            .onKeyEvent { event ->
                                if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onKeyEvent false

                                // Throttle rapid key repeats (long-press)
                                if (event.nativeKeyEvent.repeatCount > 0) {
                                    val now = android.os.SystemClock.uptimeMillis()
                                    if (now - lastKeyRepeatDispatchRef.get() < 112L) return@onKeyEvent true
                                    lastKeyRepeatDispatchRef.set(now)
                                }

                                if (orderedAddonNames.isEmpty()) return@onKeyEvent false
                                val allOptions = listOf<String?>(null) + orderedAddonNames
                                val currentIdx = allOptions.indexOf(uiState.sourceSelectedAddonFilter)
                                when (event.key) {
                                    Key.DirectionLeft -> {
                                        if (isRtl) {
                                            if (currentIdx < allOptions.lastIndex) {
                                                onAddonFilterSelectedGuarded(allOptions[currentIdx + 1])
                                                true
                                            } else {
                                                // Boundary hit on rightmost tab in RTL
                                                true
                                            }
                                        } else {
                                            if (currentIdx > 0) {
                                                onAddonFilterSelectedGuarded(allOptions[currentIdx - 1])
                                                true
                                            } else {
                                                true
                                            }
                                        }
                                    }
                                    Key.DirectionRight -> {
                                        if (isRtl) {
                                            if (currentIdx > 0) {
                                                onAddonFilterSelectedGuarded(allOptions[currentIdx - 1])
                                                true
                                            } else {
                                                true
                                            }
                                        } else {
                                            if (currentIdx < allOptions.lastIndex) {
                                                onAddonFilterSelectedGuarded(allOptions[currentIdx + 1])
                                                true
                                            } else {
                                                // Boundary hit on rightmost tab in LTR: consume so focus doesn't escape overlay
                                                true
                                            }
                                        }
                                    }
                                    else -> false
                                }
                            }
                    ) {
                        itemsIndexed(rows, key = { _, row -> row.key }) { index, row ->
                            val stream = row.stream
                            StreamItem(
                                stream = stream,
                                focusRequester = if (index == 0) {
                                    streamsFocusRequester
                                } else {
                                    streamFocusRequesters.getValue(streamKeys[index])
                                },
                                isCurrentStream = row.position == currentStreamIndex,
                                showFileSizeBadges = uiState.showFileSizeBadges,
                                showAddonLogo = uiState.showAddonLogo,
                                badgePlacement = uiState.streamBadgePlacement,
                                onClick = { choose(stream) },
                                onFocusChanged = { focused ->
                                    if (focused) {
                                        focusedStreamKey = streamKeys[index]
                                    }
                                    if (index == 0) {
                                        firstCardHasFocus = focused
                                    }
                                },
                                onUpKey = if (index == 0) {{
                                    userMovedFromFirstResult = true
                                    if (manualFiltersVisible) {
                                        qualityFocus.requestFocus()
                                    } else {
                                        val idx = if (uiState.sourceSelectedAddonFilter == null) 1
                                                  else orderedAddonNames.indexOf(uiState.sourceSelectedAddonFilter) + 2
                                        requestChipFocus(idx)
                                    }
                                }} else null
                            )
                        }
                        if (uiState.isLoadingSourceStreams) {
                            item(key = "loading-more") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = NuvioTheme.spacing.lg),
                                    contentAlignment = Alignment.Center
                                ) {
                                    LoadingIndicator()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun findCurrentStreamIndex(
    streams: List<Stream>,
    currentStreamInfoHash: String?,
    currentStreamFileIdx: Int?,
    currentStreamAddonName: String?,
    currentStreamUrl: String?,
    currentStreamName: String?,
    currentStreamDescription: String?,
    currentFilename: String?,
    currentOrigin: String? = null
): Int {
    val candidates = streams.indices.filter { index ->
        val stream = streams[index]
        (currentOrigin == null || stream.addonSourceKey == currentOrigin) &&
            (currentStreamAddonName == null || stream.addonName == currentStreamAddonName)
    }
    if (candidates.isEmpty()) return -1
    if (currentOrigin == null && candidates.map { streams[it].addonSourceKey }.distinct().size > 1) return -1
    if (!currentStreamInfoHash.isNullOrBlank()) {
        val matching = candidates.filter { index ->
            val stream = streams[index]
            stream.getEffectiveInfoHash().equals(currentStreamInfoHash, ignoreCase = true) &&
                (currentStreamFileIdx == null || stream.getEffectiveFileIdx() == currentStreamFileIdx)
        }
        if (matching.isNotEmpty()) return matching.singleOrNull() ?: -1
        if (candidates.any { streams[it].getEffectiveInfoHash() != null }) return -1
    }
    if (!currentStreamUrl.isNullOrBlank()) {
        candidates.filter { streams[it].getStreamUrl() == currentStreamUrl }.singleOrNull()?.let { return it }
    }

    // Addons may issue a new URL per request, so match what identifies the release instead.
    // Filenames and templates can repeat across streams, so only trust a single result.
    if (!currentFilename.isNullOrBlank()) {
        val filenameMatches = candidates.filter { index ->
            val stream = streams[index]
            (stream.behaviorHints?.filename ?: stream.clientResolve?.filename) == currentFilename &&
                (currentStreamAddonName == null || stream.addonName == currentStreamAddonName)
        }
        filenameMatches.singleOrNull()?.let { return it }
    }

    if (!currentStreamName.isNullOrBlank()) {
        val nameMatches = candidates.filter { index ->
            val stream = streams[index]
            (stream.name ?: stream.addonName) == currentStreamName &&
                (currentStreamAddonName == null || stream.addonName == currentStreamAddonName) &&
                (currentStreamDescription == null || stream.description == currentStreamDescription)
        }
        nameMatches.singleOrNull()?.let { return it }
    }

    return -1
}

@Composable
internal fun PlayerUiState.playingLabel(): String? {
    val track = audioTracks.firstOrNull { it.isSelected || it.index == selectedAudioTrackIndex }
    val observed = track?.language?.let { stringResource(R.string.manual_active)+" "+it.uppercase() }
    return listOfNotNull(currentStreamAddonName, currentStreamName, observed)
        .mapNotNull { com.nuvio.tv.ui.screens.stream.safeSourceText(it) }.joinToString(" · ").ifBlank { null }
}
