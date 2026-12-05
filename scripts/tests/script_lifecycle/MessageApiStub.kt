package dev.yoo.hooks.api.core

class TestMessage(
    val id: Long,
    val kind: String = "text",
    val outgoing: Boolean = false,
    val talker: String = "friend",
    val content: String = "content$id",
    val source: String = "",
    val users: List<String> = emptyList(),
    val atMe: Boolean = false,
    val atAll: Boolean = false,
    val announcementAll: Boolean = false,
    val createTime: Long = 1L
)
class Change(val message: TestMessage?)
class Changes {
    var isInstalled = false
    var callback: ((Change) -> Unit)? = null
    fun isAvailable() = true
    fun install() { isInstalled = true }
    fun subscribe(listener: (Change) -> Unit) { callback = listener }
    fun emit(id: Long, kind: String = "text") { callback?.invoke(Change(TestMessage(id, kind))) }
    fun emit(message: TestMessage) { callback?.invoke(Change(message)) }
}
class MessageStore {
    fun getMessageById(id: Long): TestMessage? = null
    fun getMessageBySvrId(talker: String, id: Long): TestMessage? = null
    fun getMessageBySvrId(id: Long): TestMessage? = null
}
class MessageApi {
    val changes = Changes()
    fun changes() = changes
    fun store(): MessageStore? = null
}
object WeChatApis {
    private val api = MessageApi()
    fun message() = api
}
