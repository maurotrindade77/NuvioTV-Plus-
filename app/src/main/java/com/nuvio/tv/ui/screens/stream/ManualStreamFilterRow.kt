package com.nuvio.tv.ui.screens.stream

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import com.nuvio.tv.ui.components.SourceStyle
import com.nuvio.tv.ui.components.sourceControl
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import com.nuvio.tv.R
import java.util.Locale

@Composable
internal fun <T> ManualStreamFilterRow(
    title: String,
    options: List<StreamFilterCount<T>>,
    selected: T?,
    firstFocus: FocusRequester,
    onSelect: (T?) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    fallbackFocus: FocusRequester? = null,
    optionLabel: @Composable (T?) -> String,
) {
    var focused by remember { mutableStateOf(false) }
    val staticRow = summary != null
    val transferFocus = staticRow && focused
    LaunchedEffect(staticRow) {
        if (transferFocus) fallbackFocus?.requestFocus()
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, Modifier.width(96.dp), fontSize = 16.sp, color = SourceStyle.secondary)
        if (summary != null) {
            Text(summary, Modifier.padding(start = 5.dp), fontSize = 16.sp, color = SourceStyle.secondary)
            return@Row
        }
        Row(
            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(horizontal = 5.dp, vertical = 4.dp)
                .onFocusChanged { focused = it.hasFocus }.focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            options.forEachIndexed { index, option ->
                ManualStreamFilterChip(
                    text = stringResource(R.string.stream_filter_option_count, optionLabel(option.key), option.count),
                    selected = option.key == selected,
                    compact = true,
                    onClick = { onSelect(option.key) },
                    modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
                )
            }
        }
    }
}

internal fun unknownOnlyLanguageCount(options: List<StreamFilterCount<String>>): Int? =
    options.firstOrNull { it.key == null }?.count?.takeIf { total ->
        total > 0 && options.any { it.key == ManualStreamFilters.UNKNOWN_LANGUAGE && it.count == total } &&
            options.none { it.key != null && it.key != ManualStreamFilters.UNKNOWN_LANGUAGE && it.count > 0 }
    }

@Composable
internal fun unknownLanguageSummary(count: Int?): String? = count?.let {
    pluralStringResource(R.plurals.stream_filter_languages_unspecified, it, it)
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun ManualStreamFilterChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    Row(modifier.onFocusChanged { focused = it.isFocused }.sourceControl(focused, selected)
        .semantics { this.selected = selected }
        .clickable(role = Role.Button, onClick = onClick)
        .heightIn(min = SourceStyle.filterHeight).padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val ink = SourceStyle.ink(focused, selected)
        if (compact) Text(if (selected) "✓" else "", Modifier.width(18.dp), color = ink, fontSize = 16.sp)
        Text(text, maxLines = 1, color = ink, fontSize = 16.sp)
    }
}

@Composable
internal fun streamLanguageLabel(key: String?): String = when (key) {
    null -> stringResource(R.string.stream_filter_all_languages)
    ManualStreamFilters.UNKNOWN_LANGUAGE -> stringResource(R.string.stream_filter_unknown)
    "@dubbed" -> stringResource(R.string.stream_filter_dubbed)
    "@subbed" -> stringResource(R.string.stream_filter_subbed)
    "@dual" -> stringResource(R.string.stream_filter_dual)
    "@original" -> stringResource(R.string.stream_filter_original)
    else -> {
        val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
        Locale.forLanguageTag(key).getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }
    }
}

@Composable
internal fun streamQualityLabel(height: Int?): String = when (height) {
    null -> stringResource(R.string.stream_filter_all_qualities)
    ManualStreamFilters.UNKNOWN_HEIGHT -> stringResource(R.string.stream_filter_unknown)
    2160 -> "4K"
    else -> "${height}p"
}
