package dev.yoo.feature.music

import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class QQMusicClientTest {
    @Test fun tempPpurlBranchPreservesSourceRequestsAndTrackMetadata() {
        val url = "https://cdn.example/song.mp3?vkey=a%2Bb&from=fixture"
        val ppurl = "temp-token\"\\&+"
        val harness = FixtureClient(*tempResponses(url = url, ppurl = ppurl))

        val track = success(harness.subject.search("测试歌曲"))

        assertEquals("测试歌曲", track.title)
        assertEquals("测试歌手", track.singer)
        assertEquals("song-mid", track.mid)
        assertEquals(url, track.playUrl)
        assertEquals("[00:01.00]测试歌词", track.lyric)
        assertEquals(264, track.durationSeconds)
        assertEquals("https://y.gtimg.cn/music/photo_new/T002R500x500M000album-pmid.jpg", track.coverUrl)
        assertEquals("https://y.qq.com/n/ryqq/songDetail/song-mid", track.landingUrl)
        assertEquals("http://c.y.qq.com/v8/playsong.html?songmid=song-mid", track.musicVideoLandingUrl)
        assertEquals(listOf("GET", "GET", "POST", "POST"), harness.requests.map { it.request.method })
        assertEquals(MUSICU_URL, harness.requests[0].request.url.toString().substringBefore('?'))
        assertEquals(MUSICU_URL, harness.requests[2].request.url.toString())
        assertEquals(MUSICU_URL, harness.requests[3].request.url.toString())
        val searchHeaders = harness.requests[0].request.headers
        assertEquals("https://y.qq.com/", searchHeaders["Referer"])
        assertEquals("https://y.qq.com", searchHeaders["Origin"])
        assertEquals("application/json, text/plain, */*", searchHeaders["Accept"])
        val lyricHeaders = harness.requests[1].request.headers
        assertEquals(2, lyricHeaders.size)
        assertEquals("https://y.qq.com/", lyricHeaders["Referer"])
        assertEquals("Mozilla/5.0", lyricHeaders["User-Agent"])
        val search = JSONObject(harness.requests[0].request.url.queryParameter("data")!!)
        val comm = search.getJSONObject("comm")
        assertEquals("19", comm.getString("ct"))
        assertEquals("1882", comm.getString("cv"))
        assertFalse(comm.has("uin"))
        assertFalse(search.has("searchMusic"))
        val searchCall = search.getJSONObject("req")
        assertEquals("DoSearchForQQMusicDesktop", searchCall.getString("method"))
        assertEquals("music.search.SearchCgiService", searchCall.getString("module"))
        val searchParam = searchCall.getJSONObject("param")
        assertEquals(10, searchParam.getInt("num_per_page"))
        assertEquals(1, searchParam.getInt("page_num"))
        assertEquals(0, searchParam.getInt("search_type"))
        assertFalse(searchParam.has("grp"))
        assertEquals("测试歌曲", searchParam.getString("query"))
        val obtain = harness.requests[2].payload!!
        assertLiteComm(obtain)
        val obtainCall = obtain.getJSONObject("request")
        assertEquals("music.qqmusiclite.MtLimitFreeSvr", obtainCall.getString("module"))
        assertEquals("Obtain", obtainCall.getString("method"))
        val songId = obtainCall.getJSONObject("param").getJSONArray("songid").get(0)
        assertTrue("Obtain songid must be a JSON Integer", songId is Int)
        assertEquals(123, songId)
        assertTrue(obtainCall.getJSONObject("param").getBoolean("need_ppurl"))
        assertEquals("application/json; charset=utf-8", harness.requests[2].request.body!!.contentType().toString())
        val lyricRequest = harness.requests[1].request
        assertEquals("https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg", lyricRequest.url.toString().substringBefore('?'))
        assertEquals("json", lyricRequest.url.queryParameter("format"))
        assertEquals("1", lyricRequest.url.queryParameter("nobase64"))
        assertEquals("song-mid", lyricRequest.url.queryParameter("songmid"))
        val temp = harness.requests[3].payload!!
        assertFalse(temp.has("comm"))
        val tempCall = temp.getJSONObject("request")
        assertEquals("music.vkey.GetVkey", tempCall.getString("module"))
        assertEquals("CgiGetTempVkey", tempCall.getString("method"))
        val tempParam = tempCall.getJSONObject("param")
        assertEquals("Yun", tempParam.getString("guid"))
        val song = tempParam.getJSONArray("songlist").getJSONObject(0)
        assertEquals("Yun", song.getString("mediamid"))
        assertEquals(ppurl, song.getString("tempVkey"))
        assertEquals("song-mid", song.getString("songMID"))
        harness.assertConsumedAndClosed()
    }

    @Test fun emptyPpurlUsesOrdinaryVkeyAndUpstreamHttpsStreamPrefix() {
        val harness = FixtureClient(*ordinaryResponses("M500media-mid.mp3?vkey=a%2Bb&from=fixture"))

        val track = success(harness.subject.search("测试歌曲"))

        assertEquals("https://sjy.stream.qqmusic.qq.com/M500media-mid.mp3?vkey=a%2Bb&from=fixture", track.playUrl)
        val payload = harness.requests[3].payload!!
        assertLiteComm(payload)
        val call = payload.getJSONObject("request")
        assertEquals("music.vkey.GetVkey", call.getString("module"))
        assertEquals("UrlGetVkey", call.getString("method"))
        val param = call.getJSONObject("param")
        assertEquals("Yun", param.getString("guid"))
        assertEquals("song-mid", param.getJSONArray("songmid").getString(0))
        assertEquals("M500media-mid.mp3", param.getJSONArray("filename").getString(0))
        assertFalse(param.has("songlist"))
        harness.assertConsumedAndClosed()
    }

    @Test fun searchMusicResponseAliasRemainsCompatible() {
        val responses = tempResponses()
        responses[0] = fixture(searchResponse(key = "searchMusic"))
        val harness = FixtureClient(*responses)

        assertEquals("song-mid", success(harness.subject.search("测试歌曲")).mid)
        harness.assertConsumedAndClosed()
    }

    @Test fun encodedDesktopSearchPreservesReservedKeywordCharactersAndUsesUpstreamShape() {
        val keyword = "中文 \"引号\" \\路径 &+=? #\n🎵"
        val harness = FixtureClient(*tempResponses())

        assertEquals("song-mid", success(harness.subject.search(keyword)).mid)

        val request = harness.requests.first().request
        assertEquals(MUSICU_URL, request.url.toString().substringBefore('?'))
        val payload = JSONObject(request.url.queryParameter("data")!!)
        assertEquals(keyword, payload.getJSONObject("req").getJSONObject("param").getString("query"))
        assertEquals(10, payload.getJSONObject("req").getJSONObject("param").getInt("num_per_page"))
        assertEquals(4, harness.requests.size)
        harness.assertConsumedAndClosed()
    }

    @Test fun desktopSearchUsesTitleMatcherRatherThanFirstQqResult() {
        val live = JSONObject(SONG).put("name", "测试歌曲 Live")
        val exact = JSONObject(SONG).put("id", 456).put("mid", "exact-mid").put("name", "测试歌曲")
        val responses = tempResponses().toMutableList()
        responses[0] = fixture(searchResponse(songs = JSONArray().put(live).put(exact)))
        responses[2] = fixture(ppurlResponse("ppurl-456"))
        responses[3] = fixture(tempResponse("https://cdn.example/exact.mp3"))
        val harness = FixtureClient(*responses.toTypedArray())
        val track = success(harness.subject.search("测试歌曲"))
        assertEquals("exact-mid", track.mid)
        assertEquals("https://cdn.example/exact.mp3", track.playUrl)
        val obtain = harness.requests[2].payload!!.getJSONObject("request").getJSONObject("param")
        assertEquals(456L, obtain.getJSONArray("songid").getLong(0))
        harness.assertConsumedAndClosed()
    }

    @Test fun emptyDesktopSearchUsesSmartboxAndSongDetailFallback() {
        val smartbox = JSONObject().put("code", 0).put("data", JSONObject().put("song", JSONObject().put(
            "itemlist", JSONArray()
                .put(JSONObject().put("mid", "wrong-mid").put("name", "完全不同"))
                .put(JSONObject().put("mid", "song-mid").put("name", "测试歌曲"))
        )))
        val detail = JSONObject().put("code", 0).put("req", JSONObject().put("code", 0).put(
            "data", JSONObject().put("track_info", JSONObject(SONG))
        ))
        val harness = FixtureClient(
            fixture(searchResponse(songs = JSONArray())),
            fixture(smartbox.toString()),
            fixture(detail.toString()),
            fixture(LYRIC_RESPONSE),
            fixture(ppurlResponse("fallback-ppurl")),
            fixture(tempResponse(TEMP_URL))
        )

        val track = success(harness.subject.search("测试歌曲"))
        assertEquals("song-mid", track.mid)
        assertEquals(6, harness.requests.size)
        assertEquals("/cgi-bin/musicu.fcg", harness.requests[0].request.url.encodedPath)
        assertEquals("/splcloud/fcgi-bin/smartbox_new.fcg", harness.requests[1].request.url.encodedPath)
        val detailPayload = JSONObject(harness.requests[2].request.url.queryParameter("data")!!)
        assertEquals("music.pf_song_detail_svr", detailPayload.getJSONObject("req").getString("module"))
        assertEquals("song-mid", detailPayload.getJSONObject("req").getJSONObject("param").getString("song_mid"))
        harness.assertConsumedAndClosed()
    }

    @Test fun onlyValidEmptyDesktopAndSmartboxListsAreNotFoundWhileMalformedSmartboxIsUnavailable() {
        val empty = FixtureClient(fixture(searchResponse(songs = JSONArray())), fixture(smartboxResponse()))
        assertSame(QQMusicSearchResult.NotFound, empty.subject.search("测试歌曲"))
        empty.assertConsumedAndClosed()
        for (body in listOf("{", "[]", """{"code":0,"data":{}}""")) {
            val malformedDesktop = FixtureClient(
                fixture(body),
                fixture(smartboxResponse())
            )
            assertSame(QQMusicSearchResult.NotFound, malformedDesktop.subject.search("测试歌曲"))
            malformedDesktop.assertConsumedAndClosed()
        }
        val malformedSmartbox = FixtureClient(
            fixture(searchResponse(songs = JSONArray())),
            fixture("{")
        )
        assertSame(QQMusicSearchResult.Unavailable, malformedSmartbox.subject.search("测试歌曲"))
        malformedSmartbox.assertConsumedAndClosed()
        val blank = FixtureClient()
        assertSame(QQMusicSearchResult.NotFound, blank.subject.search(" \n "))
        assertTrue(blank.requests.isEmpty())
    }

    @Test fun lyricFailureDoesNotBlockVkeyFallbackAndFinalTrack() {
        val responses = tempResponses().toMutableList()
        responses[1] = fixture("""{"code":42}""")
        val harness = FixtureClient(*responses.toTypedArray())
        val track = success(harness.subject.search("测试歌曲"))
        assertEquals("", track.lyric)
        assertEquals(TEMP_URL, track.playUrl)
        harness.assertConsumedAndClosed()
    }

    @Test fun obtainOrInvalidTemporaryVkeyFallsBackToOrdinaryVkey() {
        val obtainFailure = ordinaryResponses("M500media-mid.mp3?vkey=normal").toMutableList()
        obtainFailure[2] = fixture(rpcResponse(JSONObject(), code = 8))
        val obtainHarness = FixtureClient(*obtainFailure.toTypedArray())
        val obtainTrack = success(obtainHarness.subject.search("测试歌曲"))
        assertEquals("https://sjy.stream.qqmusic.qq.com/M500media-mid.mp3?vkey=normal", obtainTrack.playUrl)
        obtainHarness.assertConsumedAndClosed()

        val badTemp = tempResponses().toMutableList().apply {
            this[3] = fixture(tempResponse("file:///tmp/not-a-network-audio"))
            add(fixture(rpcResponse(JSONObject().put("midurlinfo", JSONArray().put(JSONObject().put("flowurl", "M500media-mid.mp3?vkey=fallback"))))))
        }
        val tempHarness = FixtureClient(*badTemp.toTypedArray())
        val tempTrack = success(tempHarness.subject.search("测试歌曲"))
        assertEquals("https://sjy.stream.qqmusic.qq.com/M500media-mid.mp3?vkey=fallback", tempTrack.playUrl)
        assertEquals(5, tempHarness.requests.size)
        tempHarness.assertConsumedAndClosed()
    }

    @Test fun unsuccessfulHttpResponsesAreRejectedAndAlwaysClosed() {
        for (code in listOf(403, 404, 500)) {
            val response = fixture("{}", code = code)
            val harness = FixtureClient(response, fixture("{}", code = 500))
            assertSame(QQMusicSearchResult.Unavailable, harness.subject.search("测试歌曲"))
            assertEquals(0, response.body.bytesRead)
            harness.assertConsumedAndClosed()
        }
    }

    @Test fun knownOversizedResponseIsRejectedBeforeReadingAndClosed() {
        val response = fixture("x".repeat(RESPONSE_LIMIT + 1))
        val harness = FixtureClient(response, fixture("{}", code = 500))

        assertSame(QQMusicSearchResult.Unavailable, harness.subject.search("测试歌曲"))

        assertEquals(0L, response.body.bytesRead)
        harness.assertConsumedAndClosed()
    }

    @Test fun unknownLengthOversizedResponseStopsWithBoundedReadAndCloses() {
        val response = fixture("x".repeat(RESPONSE_LIMIT + 65536), declaredLength = -1L)
        val harness = FixtureClient(response, fixture("{}", code = 500))

        assertSame(QQMusicSearchResult.Unavailable, harness.subject.search("测试歌曲"))

        assertTrue(response.body.bytesRead > RESPONSE_LIMIT)
        // Okio may prefetch one 8 KiB segment for the final one-byte overflow probe.
        assertTrue(response.body.bytesRead <= RESPONSE_LIMIT + 8192L)
        assertTrue(response.body.bytesRead < RESPONSE_LIMIT + 65536L)
        harness.assertConsumedAndClosed()
    }

    @Test fun invalidTempResultFallsBackToOrdinaryVkey() {
        val invalid = listOf(
            tempResponse(""),
            tempResponse("file:///tmp/song.mp3"),
            tempResponse("javascript:alert(1)"),
            "{",
            rpcResponse(JSONObject().put("data", JSONObject().put("data", JSONObject().put("yun", JSONObject().put("purl", TEMP_URL)))))
        )
        for (body in invalid) {
            val responses = tempResponses().toMutableList().apply {
                this[3] = fixture(body)
                add(fixture(rpcResponse(JSONObject().put("midurlinfo", JSONArray().put(JSONObject().put("flowurl", "M500fallback.mp3"))))))
            }
            val harness = FixtureClient(*responses.toTypedArray())
            val track = success(harness.subject.search("测试歌曲"))
            assertEquals("https://sjy.stream.qqmusic.qq.com/M500fallback.mp3", track.playUrl)
            assertEquals(5, harness.requests.size)
            assertEquals("CgiGetTempVkey", harness.requests[3].payload!!.getJSONObject("request").getString("method"))
            assertEquals("UrlGetVkey", harness.requests[4].payload!!.getJSONObject("request").getString("method"))
            harness.assertConsumedAndClosed()
        }
    }

    @Test fun ordinaryFlowurlUsesPinnedHttpsPrefixAndTempUrlRemainsDirect() {
        val ordinary = FixtureClient(*ordinaryResponses("M500media-mid.mp3?vkey=a%2Bb&from=fixture"))
        assertEquals("https://sjy.stream.qqmusic.qq.com/M500media-mid.mp3?vkey=a%2Bb&from=fixture",
            success(ordinary.subject.search("测试歌曲")).playUrl)
        ordinary.assertConsumedAndClosed()

        val empty = FixtureClient(*ordinaryResponses(""))
        assertSame(QQMusicSearchResult.Unavailable, empty.subject.search("测试歌曲"))
        empty.assertConsumedAndClosed()

        val tempHttp = FixtureClient(*tempResponses(url = "http://cdn.example/song.mp3?vkey=a%2Bb"))
        assertEquals("http://cdn.example/song.mp3?vkey=a%2Bb", success(tempHttp.subject.search("测试歌曲")).playUrl)
        tempHttp.assertConsumedAndClosed()

        val whitespacePpurl = FixtureClient(*ordinaryResponses("M500media-mid.mp3"))
        assertEquals("https://sjy.stream.qqmusic.qq.com/M500media-mid.mp3",
            success(whitespacePpurl.subject.search("测试歌曲")).playUrl)
        assertEquals("UrlGetVkey", whitespacePpurl.requests.last().payload!!.getJSONObject("request").getString("method"))
        whitespacePpurl.assertConsumedAndClosed()
    }

    @Test fun emptyBodyAndIoFailureReturnUnavailableAndReleaseResponse() {
        for (body in listOf(
            TrackingBody(""),
            TrackingBody("{}", readFailure = IOException("fixture read failure"))
        )) {
            val harness = FixtureClient(Fixture(200, body), fixture("{}", code = 500))
            assertSame(QQMusicSearchResult.Unavailable, harness.subject.search("测试歌曲"))
            harness.assertConsumedAndClosed()
        }
    }

    private fun success(result: QQMusicSearchResult): QQMusicTrack {
        assertTrue("Expected a successful fixture result, got $result", result is QQMusicSearchResult.Success)
        return (result as QQMusicSearchResult.Success).track
    }

    private fun assertLiteComm(payload: JSONObject) {
        val comm = payload.getJSONObject("comm")
        assertEquals("11", comm.getString("ct"))
        assertEquals("22060004", comm.getString("cv"))
        assertEquals("ztelite", comm.getString("tmeAppID"))
        assertEquals("nouid", comm.getString("OpenUDID"))
        assertEquals("3449496653", comm.getString("uid"))
    }

    private fun tempResponses(url: String = TEMP_URL, ppurl: String = "temp-token"): Array<Fixture> = arrayOf(
        fixture(searchResponse()),
        fixture(LYRIC_RESPONSE),
        fixture(ppurlResponse(ppurl)),
        fixture(tempResponse(url))
    )

    private fun ordinaryResponses(flowurl: String): Array<Fixture> = arrayOf(
        fixture(searchResponse()),
        fixture(LYRIC_RESPONSE),
        fixture(ppurlResponse("")),
        fixture(rpcResponse(JSONObject().put("midurlinfo", JSONArray().put(JSONObject().put("flowurl", flowurl)))))
    )

    private fun searchResponse(key: String = "req", songs: JSONArray = JSONArray().put(JSONObject(SONG))): String {
        val body = JSONObject().put("song", JSONObject().put("list", songs))
        return JSONObject().put("code", 0).put(
            key,
            JSONObject().put("code", 0).put("data", JSONObject().put("body", body))
        ).toString()
    }

    private fun smartboxResponse(items: JSONArray = JSONArray()): String = JSONObject()
        .put("code", 0)
        .put("data", JSONObject().put("song", JSONObject().put("itemlist", items)))
        .toString()

    private fun ppurlResponse(ppurl: String): String = rpcResponse(
        JSONObject().put("tracks", JSONArray().put(JSONObject().put("control", JSONObject().put("ppurl", ppurl))))
    )

    private fun tempResponse(url: String): String = rpcResponse(
        JSONObject().put("data", JSONObject().put("Yun", JSONObject().put("purl", url)))
    )

    private fun rpcResponse(data: JSONObject, code: Int = 0): String = JSONObject()
        .put("code", 0)
        .put("request", JSONObject().put("code", code).put("data", data))
        .toString()

    private fun fixture(text: String, code: Int = 200, declaredLength: Long? = null): Fixture =
        Fixture(code, TrackingBody(text, declaredLength))

    private data class Fixture(val code: Int, val body: TrackingBody)
    private data class CapturedRequest(val request: Request, val payload: JSONObject?)

    private class FixtureClient(private vararg val responses: Fixture) {
        val requests = mutableListOf<CapturedRequest>()
        private var consumed = 0
        val loggedErrors = mutableListOf<String>()
        val subject = QQMusicClient(
            client = OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                val payload = request.body?.let { body ->
                    val buffer = Buffer()
                    body.writeTo(buffer)
                    JSONObject(buffer.readUtf8())
                }
                requests += CapturedRequest(request, payload)
                check(consumed < responses.size) { "Unexpected extra request: ${request.method} ${request.url}" }
                val fixture = responses[consumed++]
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(fixture.code)
                    .message("Fixture")
                    .body(fixture.body)
                    .build()
            }.build(),
            logError = { message, error -> loggedErrors += "$message ${error.message.orEmpty()}" }
        )

        fun assertConsumedAndClosed() {
            assertEquals("Expected every queued fixture to be consumed", responses.size, consumed)
            responses.forEachIndexed { index, fixture ->
                assertTrue("Response body $index should be closed", fixture.body.closed)
            }
        }
    }

    private class TrackingBody(
        text: String,
        declaredLength: Long? = null,
        private val readFailure: IOException? = null
    ) : ResponseBody() {
        var closed = false
            private set
        var bytesRead = 0L
            private set
        private val length = declaredLength ?: text.toByteArray(Charsets.UTF_8).size.toLong()
        private val stream = object : ForwardingSource(Buffer().writeUtf8(text)) {
            override fun read(sink: Buffer, byteCount: Long): Long {
                readFailure?.let { throw it }
                val count = super.read(sink, byteCount)
                if (count > 0L) bytesRead += count
                return count
            }

            override fun close() {
                closed = true
                super.close()
            }
        }.buffer()

        override fun contentType(): MediaType = "application/json; charset=utf-8".toMediaType()
        override fun contentLength(): Long = length
        override fun source(): BufferedSource = stream
    }

    companion object {
        private const val RESPONSE_LIMIT = 1024 * 1024
        private const val MUSICU_URL = "https://u.y.qq.com/cgi-bin/musicu.fcg"
        private const val TEMP_URL = "https://cdn.example/song.mp3?vkey=fixture"
        private const val LYRIC_RESPONSE = """{"code":0,"lyric":"[00:01.00]测试歌词"}"""
        private const val SONG = """{"id":123,"mid":"song-mid","name":"测试歌曲","interval":264,"singer":[{"name":"测试歌手"}],"file":{"media_mid":"media-mid"},"album":{"pmid":"album-pmid"}}"""
    }
}
