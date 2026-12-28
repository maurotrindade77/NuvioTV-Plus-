package com.nuvio.tv.ui.screens.stream

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border

internal val SourceCardBackground = Color(0xFF272D34)
internal val FocusedSourceCardBackground = Color(0xFF36566F)

internal fun sourceCardFocusBorder(shape: Shape) =
    Border(border = BorderStroke(2.dp, Color(0xFFF4F7FA)), shape = shape)

@Composable
internal fun sourcePanelWidth() =
    (LocalConfiguration.current.screenWidthDp.dp * 0.66f).coerceIn(580.dp, 840.dp)

// Only observe the threshold, so scrolling cannot recompose the whole panel on each row.
@Composable
internal fun ExpandNearEnd(list: LazyListState, size: Int, expand: () -> Unit) {
    val latest by rememberUpdatedState(expand)
    LaunchedEffect(list, size) {
        snapshotFlow { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) >= size - 20 }
            .collect { nearEnd -> if (nearEnd && size > 0) latest() }
    }
}
