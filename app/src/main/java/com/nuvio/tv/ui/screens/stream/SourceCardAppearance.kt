package com.nuvio.tv.ui.screens.stream

import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border

internal val SourceCardBackground = Color(0xFF272D34)
internal val FocusedSourceCardBackground = Color(0xFF36566F)

internal fun sourceCardFocusBorder(shape: Shape) =
    Border(border = BorderStroke(2.dp, Color(0xFFF4F7FA)), shape = shape)
