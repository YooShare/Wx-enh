package dev.yoo.hooks.api.core
import dev.yoo.hooks.api.message.WeChatMessageParseApi
object WeChatApis {
    fun messageParser(): WeChatMessageParseApi? = null
    fun account(): Account? = null
}
class Account { fun selfWxId(): String = "self" }
