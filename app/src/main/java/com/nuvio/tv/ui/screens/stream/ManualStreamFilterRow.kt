package com.nuvio.tv.ui.screens.stream

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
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
    title: String, options: List<StreamFilterCount<T>>, selected: T?, firstFocus: FocusRequester,
    onSelect: (T?) -> Unit, optionLabel: @Composable (T?) -> String,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = NuvioTheme.colors.TextPrimary)
        Row(
            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()).focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            options.forEachIndexed { index, option ->
                ManualStreamFilterChip(
                    text = stringResource(R.string.stream_filter_option_count, optionLabel(option.key), option.count),
                    selected = option.key == selected,
                    onClick = { onSelect(option.key) },
                    modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun ManualStreamFilterChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(20.dp)
    val outline = NuvioTheme.focusRing.border(2.dp)
    FilterChip(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        colors = FilterChipDefaults.colors(
            containerColor = NuvioTheme.colors.BackgroundCard,
            contentColor = NuvioTheme.colors.TextPrimary,
            focusedContainerColor = NuvioTheme.colors.BackgroundCard,
            focusedContentColor = NuvioTheme.colors.TextPrimary,
            selectedContainerColor = NuvioTheme.colors.Secondary,
            selectedContentColor = NuvioTheme.colors.OnSecondary,
            focusedSelectedContainerColor = NuvioTheme.colors.Secondary,
            focusedSelectedContentColor = NuvioTheme.colors.OnSecondary,
        ),
        border = FilterChipDefaults.border(
            border = Border(border = BorderStroke(1.dp, NuvioTheme.colors.Border), shape = shape),
            selectedBorder = Border(border = BorderStroke(1.dp, NuvioTheme.colors.Primary), shape = shape),
            focusedBorder = Border(border = outline, shape = shape), focusedSelectedBorder = Border(border = outline, shape = shape),
        ),
        shape = FilterChipDefaults.shape(shape = shape),
    ) { Text(text, maxLines = 1, style = MaterialTheme.typography.labelLarge) }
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
    2160 -> "4K / 2160p"
    else -> "${height}p"
}
