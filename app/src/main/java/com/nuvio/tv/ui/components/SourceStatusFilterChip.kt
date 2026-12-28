package com.nuvio.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.R
import com.nuvio.tv.ui.util.contentTextDirection
import androidx.compose.ui.text.TextStyle

enum class SourceChipStatus { LOADING, SUCCESS, ERROR }

data class SourceChipItem(val name: String, val status: SourceChipStatus)

/** The selected filter persists while focus moves through the results. Only focus turns white. */
internal object SourceStyle {
    val panel = Color(0xFF101720)
    val surface = Color(0xFF202C39)
    val focused = Color(0xFF193D43)
    val accent = Color(0xFF87EBD0)
    val secondary = Color(0xFFCAD5E0)
    val chip = RoundedCornerShape(50)
    val control = RoundedCornerShape(12.dp)
    val card = RoundedCornerShape(16.dp)
    val originHeight = 48.dp
    val filterHeight = 44.dp
    val repeatMs = 80L

    fun ink(focused: Boolean, applied: Boolean) =
        if (focused) panel else if (applied) accent else Color.White
}

internal fun Modifier.sourceControl(focused: Boolean, applied: Boolean, pill: Boolean = false): Modifier {
    val shape = if (pill) SourceStyle.chip else SourceStyle.control
    return clip(shape).background(when {
        focused -> Color.White
        applied -> SourceStyle.focused
        else -> SourceStyle.surface
    }).then(if (applied && !focused) Modifier.border(1.dp, SourceStyle.accent, shape) else Modifier)
}

@Composable
fun SourceStatusFilterChip(
    name: String,
    isSelected: Boolean,
    status: SourceChipStatus = SourceChipStatus.SUCCESS,
    isSelectable: Boolean = true,
    onClick: () -> Unit,
    onFocusSelect: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val color = when {
        focused -> SourceStyle.panel
        status == SourceChipStatus.ERROR -> Color(0xFFFFB4AC)
        !isSelectable -> SourceStyle.secondary
        else -> SourceStyle.ink(false, isSelected)
    }
    val state = when (status) {
        SourceChipStatus.LOADING -> stringResource(R.string.manual_search)
        SourceChipStatus.ERROR -> stringResource(R.string.manual_failed)
        else -> null
    }
    Row(
        modifier.onFocusChanged {
            focused = it.isFocused
            if (focused && !isSelected && isSelectable) onFocusSelect?.invoke()
        }.sourceControl(focused, isSelected, pill = true)
            .semantics {
                selected = isSelected
                if (state != null) stateDescription = state
                if (!isSelectable) disabled()
            }
            .clickable(enabled = isSelectable, role = Role.Button, onClick = onClick)
            .heightIn(min = SourceStyle.originHeight).padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val marker = when {
            status == SourceChipStatus.LOADING -> Icons.Rounded.MoreHoriz
            status == SourceChipStatus.ERROR -> Icons.Rounded.ErrorOutline
            isSelected -> Icons.Rounded.Check
            else -> null
        }
        if (marker != null) Icon(marker, null, Modifier.size(19.dp), tint = color)
        Text(name, Modifier.widthIn(max = 220.dp).then(if (focused) Modifier.basicMarquee() else Modifier),
            color = color, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(textDirection = name.contentTextDirection()))
    }
}
