package h.Hchat.hooks.api.runtime

import h.Hchat.hooks.api.model.DatabaseChange

/** Controlled listener boundary for the production repository. */
class WeChatDatabaseListenerApi {
    class Subscription(private var release: (() -> Unit)?) {
        fun unsubscribe() { val action = release; release = null; action?.invoke() }
    }

    private var installed = false
    private var listener: ((DatabaseChange) -> Unit)? = null
    fun install() { installed = true }
    fun isInstalled(): Boolean = installed
    fun subscribe(callback: (DatabaseChange) -> Unit): Subscription {
        listener = callback
        return Subscription { listener = null }
    }
    fun emit(change: DatabaseChange) { checkNotNull(listener)(change) }
}
