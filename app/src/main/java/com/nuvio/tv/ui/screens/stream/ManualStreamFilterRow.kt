package com.nuvio.tv.ui.screens.stream

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.tv.material3.Border
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.FilterChipDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.theme.NuvioTheme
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
        Text(title, Modifier.width(84.dp), style = MaterialTheme.typography.labelLarge, color = NuvioTheme.colors.TextPrimary)
        if (summary != null) {
            Text(summary, Modifier.padding(start = 5.dp), style = MaterialTheme.typography.labelLarge,
                color = NuvioTheme.colors.TextPrimary)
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
    val shape = RoundedCornerShape(6.dp)
    val selectedSilver = Color(0xFFEAEDF1)
    val graphite = Color(0xFF242930)
    val outline = Border(border = BorderStroke(2.dp, Color.White), inset = 3.dp, shape = RoundedCornerShape(9.dp))
    FilterChip(
        selected = selected,
        onClick = onClick,
        modifier = if (compact) modifier.height(32.dp) else modifier,
        colors = FilterChipDefaults.colors(
            containerColor = graphite,
            contentColor = selectedSilver,
            focusedContainerColor = graphite,
            focusedContentColor = selectedSilver,
            selectedContainerColor = selectedSilver,
            selectedContentColor = graphite,
            focusedSelectedContainerColor = selectedSilver,
            focusedSelectedContentColor = graphite,
        ),
        border = FilterChipDefaults.border(
            border = Border.None,
            selectedBorder = Border.None,
            focusedBorder = outline,
            focusedSelectedBorder = outline,
        ),
        shape = FilterChipDefaults.shape(shape = shape),
        scale = FilterChipDefaults.scale(focusedScale = 1f, focusedSelectedScale = 1f),
    ) {
        val style = MaterialTheme.typography.labelLarge
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (compact) {
                Text(if (selected) "✓" else "", modifier = Modifier.width(13.dp), style = style)
            }
            Text(text, maxLines = 1, style = style)
        }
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
