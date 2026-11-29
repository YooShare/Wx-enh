package dev.yoo.hooks.items.keywordnotify
import android.content.Context
import dev.yoo.hooks.api.model.WeChatParsedMessage
object KeywordNotificationRuntime {
    fun shouldAllowBlockedMessageIntoDatabase(context: Context, message: WeChatParsedMessage): Boolean = false
}
