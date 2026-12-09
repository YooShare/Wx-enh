package dev.yoo.hooks.api.core

import dev.yoo.hooks.api.message.WeChatMessageChangeApi
import java.util.concurrent.atomic.AtomicInteger

data class TestMusicVideoRequest(
    val talker: String,
    val title: String,
    val musicUrl: String,
    val musicDataUrl: String,
    val singerName: String,
    val durationSeconds: Int,
    val songLyric: String,
    val songAlbumUrl: String,
    val thumbDataSize: Int,
    val appId: String
)

class WeChatTestState(
    val changes: WeChatMessageChangeApi = WeChatMessageChangeApi(),
    var selfWxId: String = "self-account",
    var currentTalker: String = "friend",
    val sender: TestMessageSender = TestMessageSender(),
    val cards: AtomicInteger = AtomicInteger(),
    val cardTalkers: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf()),
    val musicVideoRequests: MutableList<TestMusicVideoRequest> = java.util.Collections.synchronizedList(mutableListOf())
)

class TestMessageSender {
    val quoteReplies = AtomicInteger()
    val textReplies = AtomicInteger()
    var quoteSucceeds: Boolean = true

    fun sendQuote(talker: String, msgId: Long, content: String): Boolean {
        quoteReplies.incrementAndGet()
        return quoteSucceeds
    }

    fun sendText(talker: String, content: String): Boolean {
        textReplies.incrementAndGet()
        return true
    }
}

class TestAccount(private val state: WeChatTestState) {
    fun selfWxId(): String = state.selfWxId
}

class TestContact(val remarkName: String = "", val nickname: String = "")

class TestContacts {
    fun getAvatarUrl(sender: String, large: Boolean): String = "https://avatar.example/$sender.jpg"
    fun getContact(sender: String): TestContact? = null
    fun getGroupMemberDisplayName(talker: String, sender: String): String = ""
}

class TestChatrooms {
    fun getRoomDisplayName(talker: String, sender: String): String = ""
}

class TestLocalMessageApi {
    fun insertSystemMessage(talker: String, content: String, createTime: Long): Long = 1L
}

class TestMessageApi(private val state: WeChatTestState) {
    fun changes(): WeChatMessageChangeApi = state.changes
    fun sender(): TestMessageSender = state.sender
    fun local(): TestLocalMessageApi = TestLocalMessageApi()
}

class TestContactApi(private val state: WeChatTestState) {
    fun account(): TestAccount = TestAccount(state)
    fun contacts(): TestContacts = TestContacts()
    fun chatrooms(): TestChatrooms = TestChatrooms()
}

class TestChatPage(private val state: WeChatTestState) {
    fun currentTalker(): String = state.currentTalker
}

class TestInteractionMedia(private val state: WeChatTestState) {
    fun shareMusicVideoWithAlbumUrl(
        talker: String,
        title: String,
        description: String,
        musicUrl: String,
        musicDataUrl: String,
        singerName: String,
        duration: Int,
        songLyric: String,
        songAlbumUrl: String,
        thumbData: ByteArray?,
        appId: String
    ): Boolean {
        state.cardTalkers.add(talker)
        state.musicVideoRequests.add(
            TestMusicVideoRequest(
                talker, title, musicUrl, musicDataUrl, singerName,
                duration, songLyric, songAlbumUrl, thumbData?.size ?: 0, appId
            )
        )
        state.cards.incrementAndGet()
        return true
    }
}

class TestInteractionApi(private val state: WeChatTestState) {
    fun chatPage(): TestChatPage = TestChatPage(state)
    fun media(): TestInteractionMedia = TestInteractionMedia(state)
}

class TestVoiceApi {
    fun canSendSilently(): Boolean = false
    fun send(talker: String, path: String): Boolean = false
}

class TestMediaApi {
    fun voices(): TestVoiceApi = TestVoiceApi()
}

object WeChatApis {
    private var state = WeChatTestState()

    fun bind(next: WeChatTestState) { state = next }
    fun message(): TestMessageApi = TestMessageApi(state)
    fun contact(): TestContactApi = TestContactApi(state)
    fun interaction(): TestInteractionApi = TestInteractionApi(state)
    fun media(): TestMediaApi = TestMediaApi()
}
