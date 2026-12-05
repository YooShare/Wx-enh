package dev.yoo.hooks.items.script

import dev.yoo.hooks.api.core.TestMessage
import java.util.concurrent.atomic.AtomicInteger
class ScriptMessageBean(private val message: TestMessage) {
    init { constructed.incrementAndGet() }
    fun isImage() = message.kind == "image"
    fun isVideo() = false
    fun isVideoNumberVideo() = false
    fun isSend() = message.outgoing
    fun isGroupChat() = message.talker.endsWith("@chatroom")
    fun isText() = message.kind == "text"
    fun isApp() = message.kind == "app"
    fun getCreateTime() = message.createTime
    fun getMsgSource() = message.source
    fun getAtUserList() = message.users
    fun isNotifyAll() = message.atAll
    fun isAnnounceAll() = message.announcementAll
    fun isAtMe() = message.atMe
    fun getMsgId() = message.id
    fun getMsgSvrId() = message.id
    fun getTalker() = message.talker
    fun getSender() = "friend"
    fun getMsgType() = message.kind
    fun getContent() = message.content
    companion object { val constructed = AtomicInteger() }
}
object ScriptPluginRuntime {
    @Volatile var enabled = false
    @Volatile var images = false
    @Volatile var consumer: (ScriptMessageBean) -> Unit = {}
    val mediaCalls = AtomicInteger()
    fun hasHandleMsgCallbacks() = enabled
    fun hasImageDownloadCallback() = images
    fun hasVideoDownloadCallback() = false
    fun hasFinderMediaDownloadCallback() = false
    fun captureHandleMsgDispatch(message: ScriptMessageBean): Runnable? {
        if (!enabled) return null
        val captured = consumer
        return Runnable { captured(message) }
    }
    fun dispatchOnImageDownload(message: ScriptMessageBean) { mediaCalls.incrementAndGet() }
    fun dispatchOnVideoDownload(message: ScriptMessageBean) {}
    fun dispatchOnFinderMediaDownload(message: ScriptMessageBean) {}
}
