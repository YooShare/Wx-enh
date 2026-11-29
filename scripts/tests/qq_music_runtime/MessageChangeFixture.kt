package dev.yoo.hooks.api.message

import dev.yoo.hooks.api.model.WeChatMessage

class WeChatMessageChangeApi {
    fun interface Listener { fun onMessageChanged(change: MessageChange) }
    class Subscription
    class MessageChange(val isInsert: Boolean, val message: WeChatMessage?)

    private val listeners = mutableListOf<Listener>()
    fun install() = Unit
    fun subscribe(listener: Listener): Subscription { listeners += listener; return Subscription() }
    fun emit(change: MessageChange) { listeners.toList().forEach { it.onMessageChanged(change) } }
}
