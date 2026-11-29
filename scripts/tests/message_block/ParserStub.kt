package dev.yoo.hooks.api.message
import dev.yoo.hooks.api.model.WeChatParsedMessage
class WeChatMessageParseApi {
    fun parseAddMsg(value: Any, selfWxId: String): WeChatParsedMessage? = null
    fun isLikelyAddMsgClass(type: Class<*>): Boolean = false
}
