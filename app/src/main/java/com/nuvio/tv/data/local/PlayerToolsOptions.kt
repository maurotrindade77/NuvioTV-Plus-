package com.nuvio.tv.data.local

import android.view.KeyEvent
import kotlinx.serialization.Serializable

@Serializable internal enum class PlayerTool { SPEED, ASPECT, MARK, STATS }
@Serializable internal enum class OptionalButton(val code: Int) {
    NONE(0), RED(KeyEvent.KEYCODE_PROG_RED), GREEN(KeyEvent.KEYCODE_PROG_GREEN),
    YELLOW(KeyEvent.KEYCODE_PROG_YELLOW), BLUE(KeyEvent.KEYCODE_PROG_BLUE),
    F1(KeyEvent.KEYCODE_F1), F2(KeyEvent.KEYCODE_F2)
}

@Serializable internal data class Shortcut(val button: OptionalButton = OptionalButton.NONE, val hold: Boolean = false)

@Serializable internal data class PlayerToolsOptions(
    val order: List<PlayerTool> = PlayerTool.entries.toList(),
    val hidden: Set<PlayerTool> = emptySet(),
    val mark: Shortcut = Shortcut(),
    val stats: Shortcut = Shortcut(),
    val dimWatched: Boolean = false
) {
    val conflict get() = mark.button != OptionalButton.NONE && mark == stats
    fun valid() = order.size == PlayerTool.entries.size && order.toSet().containsAll(PlayerTool.entries) && !conflict
    fun visible() = order.filterNot { it in hidden }
    fun move(tool: PlayerTool) = copy(order = order.toMutableList().apply {
        val index = indexOf(tool)
        removeAt(index)
        add(if (index > 0) index-1 else size, tool)
    })
    fun shortcut(code: Int, held: Boolean): PlayerTool? {
        if (code == 0 || conflict) return null
        return when {
            mark.button.code == code && mark.hold == held -> PlayerTool.MARK
            stats.button.code == code && stats.hold == held -> PlayerTool.STATS
            else -> null
        }
    }
}

/** Commit on release only. A key intercepted by a dialog cannot be completed on the player. */
internal class ToolButtons {
    private var pending: Int? = null
    fun clear() { pending = null }
    fun handle(options: PlayerToolsOptions, event: KeyEvent, blocked: Boolean, action: (PlayerTool) -> Unit): Boolean {
        val code = event.keyCode
        if (blocked || !event.hasNoModifiers() || event.isCanceled) { clear(); return false }
        if (options.shortcut(code,false)==null && options.shortcut(code,true)==null) {
            clear()
            return false
        }
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (event.repeatCount == 0) pending = code
            return pending == code
        }
        if (event.action != KeyEvent.ACTION_UP || pending != code) return false
        clear()
        val held = event.eventTime-event.downTime >= android.view.ViewConfiguration.getLongPressTimeout()
        options.shortcut(code,held)?.let(action)
        return true
    }
}
