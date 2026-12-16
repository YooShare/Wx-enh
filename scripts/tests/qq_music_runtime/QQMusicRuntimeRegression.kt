package dev.yoo.feature.music

import android.content.Context
import dev.yoo.hooks.api.core.WeChatApis
import dev.yoo.hooks.api.core.WeChatTestState
import dev.yoo.hooks.api.message.WeChatMessageChangeApi
import dev.yoo.hooks.api.model.WeChatMessage
import dev.yoo.hooks.items.script.ScriptSendButtonHook
import dev.yoo.hooks.items.musicorder.QQMusicOrderSettings
import dev.yoo.preferences.TestStorage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private const val SELF = "self-account"
private const val GROUP = "room@chatroom"

fun main() {
    var cases = 0
    fun test(name: String, body: () -> Unit) {
        body()
        cases++
        println("PASS $name")
    }

    test("blank AppID falls back to the built-in default and custom values are trimmed") {
        TestStorage.reset()
        val settings = QQMusicOrderSettings(Context())
        check(settings.appId() == QQMusicOrderSettings.DEFAULT_APP_ID)
        check(QQMusicOrderSettings.DEFAULT_LIST_SELECTION_MODE)
        check(QQMusicOrderSettings.DEFAULT_XML_LIST_MODE.not())
        check(QQMusicOrderSettings.DEFAULT_SEARCH_LIST_LENGTH == 10)
        check(settings.searchListLength() == 10)
        check(settings.accountConfig() == QQMusicAccountConfig.DEFAULT)
        TestStorage.integers[QQMusicOrderSettings.KEY_SEARCH_LIST_LENGTH] = 99
        check(settings.searchListLength() == QQMusicOrderSettings.MAX_SEARCH_LIST_LENGTH)
        TestStorage.integers[QQMusicOrderSettings.KEY_SEARCH_LIST_LENGTH] = 0
        check(settings.searchListLength() == QQMusicOrderSettings.MIN_SEARCH_LIST_LENGTH)
        TestStorage.strings[QQMusicOrderSettings.KEY_ACCOUNT_UIN] = " 123456789 "
        TestStorage.strings[QQMusicOrderSettings.KEY_ACCOUNT_UID] = "987654321"
        TestStorage.strings[QQMusicOrderSettings.KEY_ACCOUNT_GUID] = "custom-guid"
        TestStorage.strings[QQMusicOrderSettings.KEY_ACCOUNT_OPEN_UDID] = "device-id"
        check(settings.accountConfig() == QQMusicAccountConfig("123456789", "987654321", "custom-guid", "device-id"))
        check(!settings.useMusicVideoCard())
        TestStorage.booleans[QQMusicOrderSettings.KEY_USE_MUSIC_VIDEO_CARD] = true
        check(settings.useMusicVideoCard())
        TestStorage.strings[QQMusicOrderSettings.KEY_APP_ID] = ""
        check(settings.appId() == QQMusicOrderSettings.DEFAULT_APP_ID)
        TestStorage.strings[QQMusicOrderSettings.KEY_APP_ID] = "  custom-app-id  "
        check(settings.appId() == "custom-app-id")
    }

    test("gate aliases local-to-server and server-to-local") {
        val localFirst = QQMusicCommandGate()
        check(localFirst.claim(SELF, GROUP, true, 0, 11))
        check(!localFirst.claim(SELF, GROUP, true, 101, 11))
        check(!localFirst.claim(SELF, GROUP, true, 101, 12))

        val serverFirst = QQMusicCommandGate()
        check(serverFirst.claim(SELF, GROUP, true, 202, 21))
        check(!serverFirst.claim(SELF, GROUP, true, 0, 21))
        check(!serverFirst.claim(SELF, GROUP, true, 202, 22))
    }

    test("gate scopes identity and fails closed without IDs") {
        val gate = QQMusicCommandGate()
        check(!gate.claim(SELF, GROUP, false, 0, 0))
        check(!gate.claim("", GROUP, false, 1, 1))
        check(gate.claim(SELF, GROUP, false, 0, 1))
        check(gate.claim("other-account", GROUP, false, 0, 1))
        check(gate.claim(SELF, "other-chat", false, 0, 1))
        check(gate.claim(SELF, GROUP, true, 0, 1))
        val concurrentGate = QQMusicCommandGate()
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        val start = CountDownLatch(1)
        try {
            val futures = (1..8).map {
                pool.submit<Boolean> { start.await(); concurrentGate.claim(SELF, GROUP, false, 505, 55) }
            }
            start.countDown()
            check(futures.count { it.get(2, TimeUnit.SECONDS) } == 1)
        } finally { pool.shutdownNow() }
    }

    test("gate TTL is at least 30 seconds and capacity is bounded") {
        var now = 0L
        val ttlGate = QQMusicCommandGate(ttlMs = 1, nowMs = { now })
        check(ttlGate.claim(SELF, GROUP, false, 0, 1))
        now = 29_999L
        check(!ttlGate.claim(SELF, GROUP, false, 0, 1))
        now = 30_000L
        check(ttlGate.claim(SELF, GROUP, false, 0, 1))

        val bounded = QQMusicCommandGate(maxEntries = 1, nowMs = { now })
        check(bounded.claim(SELF, GROUP, false, 0, 10))
        check(bounded.claim(SELF, GROUP, false, 0, 20))
        check(bounded.claim(SELF, GROUP, false, 0, 10)) // the oldest cache entry was evicted
    }

    test("incoming group command strips only the exact sender prefix") {
        val h = harness(allowed = setOf(GROUP))
        try {
            h.emit(message(1, 101, content = "member-a:\n点歌花海"))
            h.awaitRequests(1)
            check(h.keywords == listOf("花海"))
            check(h.state.cards.get() == 1)
            check(h.state.type3Cards.size == 1)
            check(h.state.type3Cards.single().musicUrl == "https://y.qq.com/n/ryqq/songDetail/fixture-mid")
            check(h.state.type3Cards.single().songAlbumUrl == "https://fixture.qq/album/R500x500.jpg")
            check(h.state.thumbnailUrls == listOf("https://fixture.qq/album/R300x300.jpg"))
            check(h.state.type3Cards.single().appId == QQMusicOrderSettings.DEFAULT_APP_ID)
            check(h.state.type76Cards.isEmpty())
            h.emit(message(2, 102, content = "$SELF:\\n点歌花海", outgoing = true))
            h.awaitRequests(2)
            check(h.state.type3Cards.size == 2)
            check(h.state.type76Cards.isEmpty())
            check(h.keywords == listOf("花海", "花海"))
        } finally { h.close() }
    }

    test("type-76 mode switches card type only when explicitly enabled") {
        val h = harness(allowed = setOf(GROUP), useMusicVideoCard = true)
        try {
            h.emit(message(3, 103, content = "member-a:\n点歌花海"))
            h.awaitRequests(1)
            check(h.state.type3Cards.isEmpty())
            val card = h.state.type76Cards.single()
            check(card.musicUrl == "http://c.y.qq.com/v8/playsong.html?songmid=fixture-mid")
            check(card.musicDataUrl == "https://fixture.qq/music/stream")
            check(card.singerName == "fixture-singer")
            check(card.durationSeconds == 264)
            check(card.songLyric == "[00:00.00]fixture lyric")
            check(card.songAlbumUrl == "https://fixture.qq/album/R500x500.jpg")
            check(card.thumbData?.contentEquals(byteArrayOf(1, 2, 3)) == true)
            check(h.state.thumbnailUrls == listOf("https://fixture.qq/album/R300x300.jpg"))
            check(card.appId == QQMusicOrderSettings.DEFAULT_APP_ID)
        } finally { h.close() }
    }

    test("type-76 mode sends the selected avatar album URL with its matching thumbnail") {
        val avatarUrl = "https://fixture.qq/avatar/R500x500.jpg"
        val h = harness(
            allowed = setOf(GROUP),
            useMusicVideoCard = true,
            replaceCoverWithAvatar = true,
            avatarUrl = avatarUrl
        )
        try {
            h.emit(message(4, 104, content = "member-a:\n点歌花海"))
            h.awaitRequests(1)
            val card = h.state.type76Cards.single()
            check(card.songAlbumUrl == avatarUrl)
            check(card.thumbData?.contentEquals(byteArrayOf(1, 2, 3)) == true)
            check(h.state.thumbnailUrls == listOf("https://fixture.qq/avatar/R300x300.jpg"))
        } finally { h.close() }
    }

    test("untrusted or absent incoming group prefix is ignored") {
        val h = harness(allowed = setOf(GROUP))
        try {
            h.emit(message(1, 101, content = "quoted text:\n点歌花海", outgoing = true))
            h.emit(message(2, 102, content = "点歌花海"))
            h.emit(message(3, 103, content = "引用内容\nmember-a:\n点歌花海"))
            check(h.searches.get() == 0)
        } finally { h.close() }
    }

    test("duplicate insert upgrades both IDs once; same song with new IDs remains valid") {
        val h = harness(allowed = setOf(GROUP))
        try {
            val content = "member-a:\n点歌花海"
            h.emit(message(11, 0, content))
            h.awaitRequests(1)
            h.emit(message(11, 101, content)) // replace gains server ID
            h.emit(message(12, 101, content)) // server alias still identifies it
            h.emit(message(13, 102, content)) // intentional same song, new IDs
            h.awaitRequests(2)
            check(h.searches.get() == 2)
            check(h.state.cards.get() == 2)
        } finally { h.close() }
    }

    test("updates, missing IDs, voice, quote and music AppMsg do not dispatch") {
        val h = harness(allowed = setOf(GROUP))
        try {
            val text = message(31, 301, "member-a:\n点歌花海")
            h.state.changes.emit(WeChatMessageChangeApi.MessageChange(false, text))
            h.emit(message(0, 0, "member-a:\n点歌花海"))
            h.emit(message(32, 302, "<appmsg><type>57</type><title>点歌花海</title></appmsg>", type = 49))
            h.emit(message(33, 303, "<appmsg><type>3</type><lyric>点歌花海</lyric></appmsg>", type = 49))
            h.emit(message(34, 304, "点歌花海", type = 34))
            check(h.searches.get() == 0)
        } finally { h.close() }
    }

    test("saved customer service and official IDs gate and receive their own music cards") {
        // Synthetic IDs only: exercise the production allow-list and send destination.
        for (talker in listOf("fixture-session@kefu.openim", "gh_fixture_official")) {
            val h = harness(allowed = setOf(talker))
            try {
                check(QQMusicOrderSettings(Context()).allowedTalkers() == setOf(talker))
                h.emit(message(35, 305, "点歌花海", talker = "unselected-fixture-chat"))
                check(h.searches.get() == 0)
                h.emit(message(36, 306, "点歌花海", talker = talker))
                h.awaitRequests(1)
                check(h.state.cardTalkers.toList() == listOf(talker))
                QQMusicOrderSettings(Context()).saveAllowedTalkers(emptySet())
                h.emit(message(37, 307, "点歌另一首", talker = talker))
                check(h.searches.get() == 1)
                check(h.state.cardTalkers.toList() == listOf(talker))
            } finally { h.close() }
        }
    }

    test("manual outgoing group command works without interception or prefix") {
        val h = harness(intercept = false)
        try {
            h.emit(message(41, 401, "点歌花海", talker = GROUP, outgoing = true))
            h.awaitRequests(1)
            check(h.keywords == listOf("花海"))
            check(h.state.cards.get() == 1)
        } finally { h.close() }
    }

    test("text list mode isolates candidates by chat and sender then resolves selected item") {
        TestStorage.reset(allowedTalkers = setOf(GROUP))
        TestStorage.booleans[QQMusicOrderSettings.KEY_LIST_SELECTION_MODE] = true
        val state = WeChatTestState()
        val first = musicCandidate("song-one", "第一首", 101L)
        val second = musicCandidate("song-two", "第二首", 202L)
        val runtime = QQMusicOrderRuntime(
            Context(),
            { _, _ -> },
            searchCandidates = { _, _, length ->
                check(length == 10)
                QQMusicSearchResult.Success(first, listOf(first, second))
            },
            resolveMusic = { candidate, _ ->
                QQMusicSearchResult.Success(candidate.copy(playUrl = "https://fixture.qq/${candidate.mid}.mp3"))
            },
            thumbnailLoader = { byteArrayOf(1) }
        )
        try {
            WeChatApis.bind(state)
            runtime.install {}
            state.changes.emit(WeChatMessageChangeApi.MessageChange(true, message(71, 701, "member-a:\n点歌测试")))
            drainRuntime(runtime)
            check(state.sender.textMessages.single().second.contains("1. 第一首"))
            check(state.sender.textMessages.single().second.contains("2. 第二首"))
            check(state.cards.get() == 0)
            state.changes.emit(WeChatMessageChangeApi.MessageChange(true, message(72, 702, "member-b:\n2")))
            drainRuntime(runtime)
            check(state.sender.quoteReplies.get() == 0 && state.cards.get() == 0)
            state.changes.emit(WeChatMessageChangeApi.MessageChange(true, message(73, 703, "member-a:\n2")))
            drainRuntime(runtime)
            check(state.cards.get() == 1)
            check(state.type3Cards.single().musicUrl.endsWith("song-two"))
        } finally { runtime.destroy() }
    }

    test("XML list escapes candidate markup and uses AppMsg sender") {
        TestStorage.reset(allowedTalkers = setOf(GROUP))
        TestStorage.booleans[QQMusicOrderSettings.KEY_LIST_SELECTION_MODE] = true
        TestStorage.booleans[QQMusicOrderSettings.KEY_XML_LIST_MODE] = true
        val state = WeChatTestState()
        val candidate = musicCandidate("xml-mid", "<Song & ]]>\uFFFE\uD800", 303L).copy(singer = "Singer & <")
        val runtime = QQMusicOrderRuntime(
            Context(),
            { _, _ -> },
            searchCandidates = { _, _, _ -> QQMusicSearchResult.Success(candidate, listOf(candidate)) },
            resolveMusic = { track, _ -> QQMusicSearchResult.Success(track.copy(playUrl = "https://fixture.qq/xml.mp3")) }
        )
        try {
            WeChatApis.bind(state)
            runtime.install {}
            state.changes.emit(WeChatMessageChangeApi.MessageChange(true, message(74, 704, "member-a:\n点歌XML")))
            drainRuntime(runtime)
            val xml = state.sender.xmlMessages.single().second
            check(xml.contains("<recorditem><![CDATA[<recordinfo>"))
            check(xml.contains("&lt;Song &amp; ]]&gt; - Singer &amp; &lt;"))
            check(!xml.contains("<Song &"))
            check(xml.contains("输入序号(1-10)"))
        } finally { runtime.destroy() }
    }

    test("send-button interception remains; unknown account fails closed") {
        val h = harness(intercept = true)
        try {
            val handler = checkNotNull(ScriptSendButtonHook.lastHandler)
            check(handler.onClick("点歌花海"))
            drainRuntime(h.runtime)
            h.awaitRequests(1)
            check(h.state.cards.get() == 1)
            h.state.selfWxId = ""
            check(!handler.onClick("点歌另一首"))
            check(h.searches.get() == 1)
        } finally { h.close() }
    }

    test("two runtimes each respond once; no cross-runtime leader") {
        TestStorage.reset(allowedTalkers = setOf(GROUP))
        val firstState = WeChatTestState()
        val secondState = WeChatTestState()
        val firstCalls = AtomicInteger()
        val secondCalls = AtomicInteger()
        val first = runtime(firstState, firstCalls)
        val second = runtime(secondState, secondCalls)
        try {
            WeChatApis.bind(firstState)
            first.install {}
            WeChatApis.bind(secondState)
            second.install {}

            WeChatApis.bind(firstState)
            firstState.changes.emit(WeChatMessageChangeApi.MessageChange(true, message(51, 501, "member-a:\n点歌花海")))
            drainRuntime(first)
            await { firstCalls.get() == 1 && firstState.cards.get() == 1 }
            WeChatApis.bind(secondState)
            secondState.changes.emit(WeChatMessageChangeApi.MessageChange(true, message(51, 501, "member-a:\n点歌花海")))
            drainRuntime(second)
            await { secondCalls.get() == 1 && secondState.cards.get() == 1 }
            check(firstCalls.get() == 1 && secondCalls.get() == 1)
        } finally {
            first.destroy()
            second.destroy()
        }
    }

    test("destroy prevents a late search result from replying or resubmitting") {
        TestStorage.reset()
        val state = WeChatTestState()
        val started = CountDownLatch(1)
        val releaseSearch = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val calls = AtomicInteger()
        val runtime = QQMusicOrderRuntime(
            Context(),
            { _, _ -> },
            {
                calls.incrementAndGet()
                started.countDown()
                while (true) {
                    try {
                        releaseSearch.await()
                        break
                    } catch (_: InterruptedException) {
                        // Model an HTTP call which is not interruptible by executor shutdown.
                    }
                }
                finished.countDown()
                QQMusicSearchResult.Unavailable
            }
        )
        try {
            WeChatApis.bind(state)
            runtime.install {}
            val event = WeChatMessageChangeApi.MessageChange(true, message(61, 601, "点歌花海", outgoing = true))
            state.changes.emit(event)
            check(started.await(2, TimeUnit.SECONDS))
            runtime.destroy()
            releaseSearch.countDown()
            check(finished.await(2, TimeUnit.SECONDS))
            check(executorOf(runtime).awaitTermination(2, TimeUnit.SECONDS))
            state.changes.emit(event)
            check(calls.get() == 1)
            check(state.sender.quoteReplies.get() == 0 && state.sender.textReplies.get() == 0)
            check(ScriptSendButtonHook.lastHandler?.onClick("点歌花海") == false)
        } finally { runtime.destroy() }
    }

    test("destroy after a late successful list search never stores or sends candidates") {
        TestStorage.reset(allowedTalkers = setOf(GROUP))
        TestStorage.booleans[QQMusicOrderSettings.KEY_LIST_SELECTION_MODE] = true
        val state = WeChatTestState()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val completed = CountDownLatch(1)
        val candidate = musicCandidate("late-mid", "Late result", 808L)
        val runtime = QQMusicOrderRuntime(
            Context(),
            { _, _ -> },
            searchCandidates = { _, _, _ ->
                started.countDown()
                while (true) {
                    try {
                        release.await()
                        break
                    } catch (_: InterruptedException) {
                        // Model an HTTP request which returns successfully after shutdown.
                    }
                }
                completed.countDown()
                QQMusicSearchResult.Success(candidate, listOf(candidate))
            }
        )
        try {
            WeChatApis.bind(state)
            runtime.install {}
            state.changes.emit(WeChatMessageChangeApi.MessageChange(true, message(81, 801, "member-a:\n点歌迟到")))
            check(started.await(2, TimeUnit.SECONDS))
            runtime.destroy()
            release.countDown()
            check(completed.await(2, TimeUnit.SECONDS))
            check(executorOf(runtime).awaitTermination(2, TimeUnit.SECONDS))
            check(state.sender.textMessages.isEmpty())
            check(state.sender.xmlMessages.isEmpty())
            val cacheField = QQMusicOrderRuntime::class.java.getDeclaredField("selectionCache")
            cacheField.isAccessible = true
            check((cacheField.get(runtime) as Map<*, *>).isEmpty())
        } finally {
            release.countDown()
            runtime.destroy()
        }
    }

    check(cases == EXPECTED_CASES) { "fixture count changed: $cases != $EXPECTED_CASES" }
    println("QQMusicOrderRuntime fixture cases passed: $cases; skipped=0")
}

private const val EXPECTED_CASES = 18

private data class Harness(
    val state: WeChatTestState,
    val runtime: QQMusicOrderRuntime,
    val searches: AtomicInteger,
    val keywords: MutableList<String>,
    val errors: MutableList<String>
) {
    fun emit(message: WeChatMessage) {
        state.changes.emit(WeChatMessageChangeApi.MessageChange(true, message))
        drainRuntime(runtime)
    }
    fun awaitRequests(expected: Int) = await {
        searches.get() == expected &&
            state.cards.get() >= expected
    }
    fun close() = runtime.destroy()
}

private fun harness(
    intercept: Boolean = false,
    allowed: Set<String> = emptySet(),
    useMusicVideoCard: Boolean = false,
    replaceCoverWithAvatar: Boolean = false,
    avatarUrl: String = ""
): Harness {
    TestStorage.reset(intercept, allowed)
    TestStorage.booleans[QQMusicOrderSettings.KEY_USE_MUSIC_VIDEO_CARD] = useMusicVideoCard
    TestStorage.booleans[QQMusicOrderSettings.KEY_REPLACE_COVER_WITH_AVATAR] = replaceCoverWithAvatar
    ScriptSendButtonHook.clear()
    val state = WeChatTestState(avatarUrl = avatarUrl)
    val searches = AtomicInteger()
    val keywords = java.util.Collections.synchronizedList(mutableListOf<String>())
    val errors = java.util.Collections.synchronizedList(mutableListOf<String>())
    val runtime = runtime(state, searches, keywords, errors)
    WeChatApis.bind(state)
    runtime.install {}
    return Harness(state, runtime, searches, keywords, errors)
}

private fun runtime(
    state: WeChatTestState,
    searches: AtomicInteger,
    keywords: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf()),
    errors: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())
): QQMusicOrderRuntime = QQMusicOrderRuntime(
    Context(),
    { message, _ -> errors += message },
    { keyword ->
        searches.incrementAndGet()
        keywords += keyword
        QQMusicSearchResult.Success(QQMusicTrack(
            title = "花海",
            singer = "fixture-singer",
            mid = "fixture-mid",
            playUrl = "https://fixture.qq/music/stream",
            lyric = "[00:00.00]fixture lyric",
            durationSeconds = 264,
            coverUrl = "https://fixture.qq/album/R500x500.jpg",
            landingUrl = "https://y.qq.com/n/ryqq/songDetail/fixture-mid",
            musicVideoLandingUrl = "http://c.y.qq.com/v8/playsong.html?songmid=fixture-mid"
        ))
    },
    thumbnailLoader = { url ->
        state.thumbnailUrls += url
        byteArrayOf(1, 2, 3)
    }
)

private fun message(
    msgId: Long,
    msgSvrId: Long,
    content: String,
    talker: String = GROUP,
    outgoing: Boolean = false,
    type: Int = 1
): WeChatMessage = WeChatMessage(
    msgId = msgId,
    msgSvrId = msgSvrId,
    type = type,
    status = 0,
    isSend = if (outgoing) 1 else 0,
    createTime = System.currentTimeMillis() / 1000L,
    talker = talker,
    content = content,
    imagePath = "",
    reserved = "",
    translatedContent = "",
    flag = 0,
    msgSource = "",
    selfWxId = SELF
)

private fun musicCandidate(mid: String, title: String, id: Long): QQMusicTrack = QQMusicTrack(
    title = title,
    singer = "测试歌手",
    mid = mid,
    playUrl = "",
    lyric = "",
    durationSeconds = 120,
    coverUrl = "https://fixture.qq/$mid.jpg",
    landingUrl = "https://y.qq.com/n/ryqq/songDetail/$mid",
    musicVideoLandingUrl = "http://c.y.qq.com/v8/playsong.html?songmid=$mid",
    songId = id,
    mediaMid = "media-$mid"
)

private fun executorOf(runtime: QQMusicOrderRuntime): java.util.concurrent.ExecutorService {
    val field = QQMusicOrderRuntime::class.java.getDeclaredField("executor")
    field.isAccessible = true
    return field.get(runtime) as java.util.concurrent.ExecutorService
}

private fun drainRuntime(runtime: QQMusicOrderRuntime) {
    executorOf(runtime).submit {}.get(3, TimeUnit.SECONDS)
}

private fun await(condition: () -> Boolean) {
    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
    while (System.nanoTime() < deadline) {
        if (condition()) return
        Thread.sleep(5)
    }
    error("timed out waiting for runtime fixture condition")
}
