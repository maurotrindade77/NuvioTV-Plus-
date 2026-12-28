package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.ui.components.SourceChipItem
import com.nuvio.tv.ui.components.SourceChipStatus

/** Keep pending and failed providers visible, but skip them from either row or list. */
internal class SourceTabs(addons: List<String>, chips: List<SourceChipItem>) {
    val names = (addons + chips.map { it.name }).distinct()
    val status = chips.associate { it.name to it.status }
    val enabled = addons.filterTo(mutableSetOf()) {
        (status[it] ?: SourceChipStatus.SUCCESS) == SourceChipStatus.SUCCESS
    }

    fun step(selected: String?, right: Boolean, rtl: Boolean, select: (String?) -> Unit) {
        val index = neighborOrigin(names, selected, enabled, right, rtl) ?: return
        select(names.getOrNull(index - 1))
    }
}
