package com.nuvio.tv.ui.screens.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.data.local.DeviceLocalPlayerPreferences
import com.nuvio.tv.data.local.PlaybackHttpMode
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.launch

@HiltViewModel
internal class PlaybackHttpSettingsViewModel @Inject constructor(
    deviceLocalPreferences: DeviceLocalPlayerPreferences,
) : ViewModel() {
    private val preference = deviceLocalPreferences.playbackHttpMode
    val state = preference.state

    fun save(mode: PlaybackHttpMode) = preference.save(mode)
    fun retryRead() = preference.retryRead()
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun PlaybackHttpSettings(viewModel: PlaybackHttpSettingsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val selectedMode = state.policy?.mode
    var showPicker by remember { mutableStateOf(false) }
    var confirmAllow by remember { mutableStateOf(false) }
    val rowFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val title = stringResource(R.string.media_http_policy_title)
    val description = stringResource(R.string.media_http_policy_scope)

    fun closeDialog() {
        showPicker = false
        confirmAllow = false
        scope.launch { rowFocus.requestFocusAfterFrames() }
    }

    SettingsGroupCard(title = stringResource(R.string.media_http_group)) {
        SettingsActionRow(
            modifier = Modifier.focusRequester(rowFocus),
            title = title,
            subtitle = when {
                state.saving -> stringResource(R.string.media_http_saving)
                state.readFailed -> stringResource(R.string.media_http_read_failed)
                state.saveFailed -> stringResource(R.string.media_http_save_failed)
                else -> description
            },
            value = if (state.reading) stringResource(R.string.media_http_reading)
                else selectedMode?.let { stringResource(it.label) },
            onClick = {
                when {
                    state.reading || state.saving -> Unit
                    state.readFailed -> viewModel.retryRead()
                    else -> showPicker = true
                }
            },
        )
    }

    if (showPicker && selectedMode != null) {
        SettingsSingleChoiceDialog(
            title = title,
            subtitle = description,
            options = PlaybackHttpMode.entries.map { SettingsPickerOption(it, stringResource(it.label)) },
            selectedValue = selectedMode,
            onOptionSelected = { chosen ->
                if (chosen == PlaybackHttpMode.ALLOW && selectedMode != PlaybackHttpMode.ALLOW) {
                    showPicker = false
                    confirmAllow = true
                } else {
                    viewModel.save(chosen)
                    closeDialog()
                }
            },
            onDismiss = ::closeDialog,
            width = 560.dp,
        )
    }

    if (confirmAllow) {
        val cancelFocus = remember { FocusRequester() }
        NuvioDialog(
            onDismiss = ::closeDialog,
            title = stringResource(R.string.media_http_always_allow),
            subtitle = stringResource(R.string.media_http_confirm_warning),
            width = 560.dp,
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = ::closeDialog, modifier = Modifier.focusRequester(cancelFocus)) {
                    Text(stringResource(R.string.media_http_cancel))
                }
                Button(onClick = {
                    viewModel.save(PlaybackHttpMode.ALLOW)
                    closeDialog()
                }) {
                    Text(stringResource(R.string.media_http_always_allow))
                }
            }
            LaunchedEffect(Unit) { cancelFocus.requestFocusAfterFrames() }
        }
    }
}

@get:StringRes
private val PlaybackHttpMode.label: Int
    get() = when (this) {
        PlaybackHttpMode.BLOCK -> R.string.media_http_block
        PlaybackHttpMode.ASK -> R.string.media_http_ask
        PlaybackHttpMode.ALLOW -> R.string.media_http_always_allow
    }
