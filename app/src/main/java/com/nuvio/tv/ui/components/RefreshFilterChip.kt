package com.nuvio.tv.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R

@Composable
fun RefreshFilterChip(
    onClick: () -> Unit,
    isLoading: Boolean = false,
    onFocusChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val status = if (isLoading) stringResource(R.string.manual_search) else null
    Box(modifier.onFocusChanged {
        focused = it.isFocused
        onFocusChanged(it.isFocused)
    }.sourceControl(focused, false, pill = true)
        .semantics { if (status != null) stateDescription = status }
        .clickable(role = Role.Button, onClick = onClick)
        .size(SourceStyle.originHeight), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Refresh, stringResource(R.string.cd_refresh), Modifier.size(25.dp),
            tint = SourceStyle.ink(focused, isLoading))
    }
}
