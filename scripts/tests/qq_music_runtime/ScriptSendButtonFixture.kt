package dev.yoo.hooks.items.script

object ScriptSendButtonHook {
    fun interface Handler { fun onClick(text: String): Boolean }
    class Subscription

    @Volatile var lastHandler: Handler? = null
        private set

    fun registerHandler(id: String, handler: Handler): Subscription {
        lastHandler = handler
        return Subscription()
    }

    fun clear() { lastHandler = null }
}
