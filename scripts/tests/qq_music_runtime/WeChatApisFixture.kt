package dev.yoo.hooks.api.core

import dev.yoo.hooks.api.message.WeChatMessageChangeApi
import java.util.concurrent.atomic.AtomicInteger

data class TestType3MusicRequest(
    val talker: String,
    val musicUrl: String,
    val musicDataUrl: String,
    val songAlbumUrl: String,
    val appId: String
)

data class TestType76MusicRequest(
    val talker: String,
    val musicUrl: String,
    val musicDataUrl: String,
    val singerName: String,
    val durationSeconds: Int,
    val songLyric: String,
    val songAlbumUrl: String,
    val thumbData: ByteArray?,
    val appId: String
)

class WeChatTestState(
    val changes: WeChatMessageChangeApi = WeChatMessageChangeApi(),
    var selfWxId: String = "self-account",
    var currentTalker: String = "friend",
    val sender: TestMessageSender = TestMessageSender(),
    val cards: AtomicInteger = AtomicInteger(),
    val cardTalkers: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf()),
    val type3Cards: MutableList<TestType3MusicRequest> = java.util.Collections.synchronizedList(mutableListOf()),
    val type76Cards: MutableList<TestType76MusicRequest> = java.util.Collections.synchronizedList(mutableListOf()),
    val thumbnailUrls: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf()),
    var avatarUrl: String = ""
)

class TestMessageSender {
    val quoteReplies = AtomicInteger()
    val textReplies = AtomicInteger()
    val textMessages = java.util.Collections.synchronizedList(mutableListOf<Pair<String, String>>())
    val xmlMessages = java.util.Collections.synchronizedList(mutableListOf<Pair<String, String>>())
    var quoteSucceeds: Boolean = true

    fun sendQuote(talker: String, msgId: Long, content: String): Boolean {
        quoteReplies.incrementAndGet()
        return quoteSucceeds
    }

    fun sendText(talker: String, content: String): Boolean {
        textReplies.incrementAndGet()
        textMessages += talker to content
        return true
    }

    fun sendXml(talker: String, content: String): Boolean {
        xmlMessages += talker to content
        return true
    }
}

class TestAccount(private val state: WeChatTestState) {
    fun selfWxId(): String = state.selfWxId
}

class TestContact(val remarkName: String = "", val nickname: String = "")

class TestContacts(private val state: WeChatTestState) {
    fun getAvatarUrl(sender: String, large: Boolean): String = state.avatarUrl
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
    fun contacts(): TestContacts = TestContacts(state)
    fun chatrooms(): TestChatrooms = TestChatrooms()
}

class TestChatPage(private val state: WeChatTestState) {
    fun currentTalker(): String = state.currentTalker
}

class TestInteractionMedia(private val state: WeChatTestState) {
    fun shareMusicWithMetadata(
        talker: String,
        title: String,
        singer: String,
        landingUrl: String,
        playUrl: String,
        lyric: String,
        albumUrl: String,
        thumbData: ByteArray?,
        appId: String
    ): Boolean {
        state.cardTalkers.add(talker)
        state.type3Cards.add(TestType3MusicRequest(talker, landingUrl, playUrl, albumUrl, appId))
        state.cards.incrementAndGet()
        return true
    }

    fun shareMusicVideo(
        talker: String,
        title: String,
        description: String,
        musicUrl: String,
        musicDataUrl: String,
        singerName: String,
        duration: Int,
        songLyric: String,
        thumbData: ByteArray?,
        appId: String
    ): Boolean {
        state.cardTalkers.add(talker)
        state.type76Cards.add(TestType76MusicRequest(
            talker, musicUrl, musicDataUrl, singerName, duration, songLyric, "", thumbData, appId
        ))
        state.cards.incrementAndGet()
        return true
    }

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
        state.type76Cards.add(TestType76MusicRequest(
            talker, musicUrl, musicDataUrl, singerName, duration, songLyric, songAlbumUrl, thumbData, appId
        ))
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
