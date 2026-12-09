package com.nuvio.tv.ui.screens.stream

import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border

internal val SourceCardBackground = Color(0xFF333840)
internal val FocusedSourceCardBackground = Color(0xFF414750)

internal fun sourceCardFocusBorder(shape: Shape) =
    Border(border = BorderStroke(2.dp, Color(0xFFE1E5E9)), shape = shape)
