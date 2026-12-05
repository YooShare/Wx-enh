package dev.yoo.hooks.api.message

import dev.yoo.hooks.api.model.WeChatMessage

/** Freeze the initial DB-event snapshot without production ChangeApi's earlier readbacks. */
class SyntheticMessageChanges {
    class Change(val message: WeChatMessage?)
    private val listeners = mutableListOf<(Change) -> Unit>()
    var isInstalled = false
        private set
    fun isAvailable() = true
    fun install() { isInstalled = true }
    fun subscribe(listener: (Change) -> Unit) { listeners += listener }
    fun emit(message: WeChatMessage) {
        check(isInstalled && listeners.size == 1) { "Actual Hook subscription missing or duplicated" }
        val change = Change(message)
        listeners.forEach { it(change) }
    }
}
