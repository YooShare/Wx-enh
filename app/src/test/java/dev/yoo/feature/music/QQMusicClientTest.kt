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
        assertEquals("http://y.gtimg.cn/music/photo_new/T002R500x500M000album-pmid.jpg", track.coverUrl)
        assertEquals("https://y.qq.com/n/ryqq/songDetail/song-mid", track.landingUrl)
        assertEquals(listOf("GET", "POST", "GET", "POST"), harness.requests.map { it.request.method })
        assertEquals(MUSICU_URL, harness.requests[0].request.url.toString().substringBefore('?'))
        assertEquals(MUSICU_URL, harness.requests[1].request.url.toString())
        assertEquals(MUSICU_URL, harness.requests[3].request.url.toString())
        assertEquals(0, harness.requests[0].request.headers.size)
        assertEquals(0, harness.requests[1].request.headers.size)
        assertEquals(0, harness.requests[3].request.headers.size)
        val lyricHeaders = harness.requests[2].request.headers
        assertEquals(2, lyricHeaders.size)
        assertEquals("https://y.qq.com/", lyricHeaders["referer"])
        assertEquals(FULL_LYRIC_USER_AGENT, lyricHeaders["user-agent"])
        val search = JSONObject(harness.requests[0].request.url.queryParameter("data")!!)
        val comm = search.getJSONObject("comm")
        assertEquals("19", comm.getString("ct"))
        assertEquals("1882", comm.getString("cv"))
        assertEquals("3449496653", comm.getString("uin"))
        assertFalse(search.has("req"))
        val searchCall = search.getJSONObject("searchMusic")
        assertEquals("DoSearchForQQMusicDesktop", searchCall.getString("method"))
        assertEquals("music.search.SearchCgiService", searchCall.getString("module"))
        val searchParam = searchCall.getJSONObject("param")
        for ((key, value) in mapOf("grp" to "1", "num_per_page" to "1", "page_num" to "1", "search_type" to "0")) {
            assertTrue("$key must be a JSON string", searchParam.get(key) is String)
            assertEquals(value, searchParam.getString(key))
        }
        assertEquals("测试歌曲", searchParam.getString("query"))
        val obtain = harness.requests[1].payload!!
        assertLiteComm(obtain)
        val obtainCall = obtain.getJSONObject("request")
        assertEquals("music.qqmusiclite.MtLimitFreeSvr", obtainCall.getString("module"))
        assertEquals("Obtain", obtainCall.getString("method"))
        val songId = obtainCall.getJSONObject("param").getJSONArray("songid").get(0)
        assertTrue("Obtain songid must be a JSON Integer", songId is Int)
        assertEquals(123, songId)
        assertTrue(obtainCall.getJSONObject("param").getBoolean("need_ppurl"))
        assertEquals("application/json; charset=utf-8", harness.requests[1].request.body!!.contentType().toString())
        val lyricRequest = harness.requests[2].request
        assertEquals("http://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg", lyricRequest.url.toString().substringBefore('?'))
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

    @Test fun emptyPpurlUsesOrdinaryVkeyAndLiteralStreamPrefix() {
        val harness = FixtureClient(*ordinaryResponses("M500media-mid.mp3?vkey=a%2Bb&from=fixture"))

        val track = success(harness.subject.search("测试歌曲"))

        assertEquals("http://sjy.stream.qqmusic.qq.com/M500media-mid.mp3?vkey=a%2Bb&from=fixture", track.playUrl)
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

    @Test fun oldReqResponseKeyRemainsCompatible() {
        val responses = tempResponses()
        responses[0] = fixture(searchResponse(key = "req"))
        val harness = FixtureClient(*responses)

        assertEquals("song-mid", success(harness.subject.search("测试歌曲")).mid)
        harness.assertConsumedAndClosed()
    }

    @Test fun specialCharactersUseScriptRawJsonUrlCanonicalizationNotInventedEscaping() {
        val keyword = "中文 \"引号\" \\路径 &+=? #\n🎵"
        val harness = FixtureClient(fixture(searchResponse(songs = JSONArray())))

        assertSame(QQMusicSearchResult.NotFound, harness.subject.search(keyword))

        val sourcePayload = JSONObject()
            .put("comm", JSONObject().put("ct", "19").put("cv", "1882").put("uin", "3449496653"))
            .put("searchMusic", JSONObject()
                .put("method", "DoSearchForQQMusicDesktop")
                .put("module", "music.search.SearchCgiService")
                .put("param", JSONObject().put("grp", "1").put("num_per_page", "1")
                    .put("page_num", "1").put("query", keyword).put("search_type", "0")))
        val expected = Request.Builder().url("$MUSICU_URL?data=$sourcePayload").get().build()
        val request = harness.requests.single().request
        assertEquals(expected.url, request.url)
        assertEquals(0, request.headers.size)
        // Raw &/+/# retain the source URL semantics; this is not a query-value round-trip promise.
        harness.assertConsumedAndClosed()
    }

    @Test fun onlyValidEmptySongListIsNotFoundWhileMalformedJsonIsUnavailable() {
        val empty = FixtureClient(fixture(searchResponse(songs = JSONArray())))
        assertSame(QQMusicSearchResult.NotFound, empty.subject.search("测试歌曲"))
        empty.assertConsumedAndClosed()
        for (body in listOf("{", "[]", """{"code":0,"searchMusic":{"data":{}}}""")) {
            val malformed = FixtureClient(fixture(body))
            assertSame(QQMusicSearchResult.Unavailable, malformed.subject.search("测试歌曲"))
            malformed.assertConsumedAndClosed()
        }
        val blank = FixtureClient()
        assertSame(QQMusicSearchResult.NotFound, blank.subject.search(" \n "))
        assertTrue(blank.requests.isEmpty())
    }

    @Test fun nonzeroRootOrNestedApiCodeIsUnavailableAtEveryStage() {
        for (stage in 0..3) {
            val responses = tempResponses().take(stage + 1).toMutableList()
            responses[stage] = fixture("""{"code":42}""")
            val harness = FixtureClient(*responses.toTypedArray())
            assertSame(QQMusicSearchResult.Unavailable, harness.subject.search("测试歌曲"))
            assertEquals(stage + 1, harness.requests.size)
            if (stage == 3) {
                val logged = harness.loggedErrors.joinToString(" ")
                assertFalse(logged.contains("temp-token"))
                assertFalse(logged.contains(TEMP_URL))
            }
            harness.assertConsumedAndClosed()
        }
        val nestedSearch = JSONObject(searchResponse()).apply {
            getJSONObject("searchMusic").put("code", 7)
        }
        val searchHarness = FixtureClient(fixture(nestedSearch.toString()))
        assertSame(QQMusicSearchResult.Unavailable, searchHarness.subject.search("测试歌曲"))
        searchHarness.assertConsumedAndClosed()
        val obtainHarness = FixtureClient(
            fixture(searchResponse()),
            fixture(rpcResponse(JSONObject(), code = 8))
        )
        assertSame(QQMusicSearchResult.Unavailable, obtainHarness.subject.search("测试歌曲"))
        obtainHarness.assertConsumedAndClosed()
    }

    @Test fun non200HttpResponsesAreRejectedWithoutReadingAndAlwaysClosed() {
        for (code in listOf(204, 206, 403, 500)) {
            val response = fixture("{}", code = code)
            val harness = FixtureClient(response)
            assertSame(QQMusicSearchResult.Unavailable, harness.subject.search("测试歌曲"))
            assertEquals(0L, response.body.bytesRead)
            harness.assertConsumedAndClosed()
        }
    }

    @Test fun knownOversizedResponseIsRejectedBeforeReadingAndClosed() {
        val response = fixture("x".repeat(RESPONSE_LIMIT + 1))
        val harness = FixtureClient(response)

        assertSame(QQMusicSearchResult.Unavailable, harness.subject.search("测试歌曲"))

        assertEquals(0L, response.body.bytesRead)
        harness.assertConsumedAndClosed()
    }

    @Test fun unknownLengthOversizedResponseStopsWithBoundedReadAndCloses() {
        val response = fixture("x".repeat(RESPONSE_LIMIT + 65536), declaredLength = -1L)
        val harness = FixtureClient(response)

        assertSame(QQMusicSearchResult.Unavailable, harness.subject.search("测试歌曲"))

        assertTrue(response.body.bytesRead > RESPONSE_LIMIT)
        // Okio may prefetch one 8 KiB segment for the final one-byte overflow probe.
        assertTrue(response.body.bytesRead <= RESPONSE_LIMIT + 8192L)
        assertTrue(response.body.bytesRead < RESPONSE_LIMIT + 65536L)
        harness.assertConsumedAndClosed()
    }

    @Test fun invalidTempResultNeverFallsThroughToOrdinaryVkey() {
        val invalid = listOf(
            tempResponse(""),
            tempResponse("file:///tmp/song.mp3"),
            tempResponse("javascript:alert(1)"),
            "{",
            rpcResponse(JSONObject().put("data", JSONObject().put("yun", JSONObject().put("purl", TEMP_URL))))
        )
        for (body in invalid) {
            val responses = tempResponses()
            responses[3] = fixture(body)
            val harness = FixtureClient(*responses)
            assertSame(QQMusicSearchResult.Unavailable, harness.subject.search("测试歌曲"))
            assertEquals(4, harness.requests.size)
            assertEquals("CgiGetTempVkey", harness.requests[3].payload!!.getJSONObject("request").getString("method"))
            harness.assertConsumedAndClosed()
        }
    }

    @Test fun ordinaryFlowurlAlwaysUsesLiteralScriptPrefixWhileTempUrlIsDirect() {
        for (flowurl in listOf("M500media.mp3?vkey=a%2Bb", "http://cdn.example/song.mp3", "https://cdn.example/song.mp3", "ftp://cdn.example/song.mp3", " ")) {
            val harness = FixtureClient(*ordinaryResponses(flowurl))
            assertEquals("http://sjy.stream.qqmusic.qq.com/$flowurl", success(harness.subject.search("测试歌曲")).playUrl)
            harness.assertConsumedAndClosed()
        }
        val empty = FixtureClient(*ordinaryResponses(""))
        assertSame(QQMusicSearchResult.Unavailable, empty.subject.search("测试歌曲"))
        empty.assertConsumedAndClosed()
        val tempHttp = FixtureClient(*tempResponses(url = "http://cdn.example/song.mp3?vkey=a%2Bb"))
        assertEquals("http://cdn.example/song.mp3?vkey=a%2Bb", success(tempHttp.subject.search("测试歌曲")).playUrl)
        tempHttp.assertConsumedAndClosed()
        val whitespacePpurl = FixtureClient(*tempResponses(ppurl = " "))
        assertEquals(TEMP_URL, success(whitespacePpurl.subject.search("测试歌曲")).playUrl)
        assertEquals("CgiGetTempVkey", whitespacePpurl.requests[3].payload!!.getJSONObject("request").getString("method"))
        assertEquals(" ", whitespacePpurl.requests[3].payload!!.getJSONObject("request").getJSONObject("param").getJSONArray("songlist").getJSONObject(0).getString("tempVkey"))
        whitespacePpurl.assertConsumedAndClosed()
    }

    @Test fun emptyBodyAndIoFailureReturnUnavailableAndReleaseResponse() {
        for (body in listOf(
            TrackingBody(""),
            TrackingBody("{}", readFailure = IOException("fixture read failure"))
        )) {
            val harness = FixtureClient(Fixture(200, body))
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
        fixture(ppurlResponse(ppurl)),
        fixture(LYRIC_RESPONSE),
        fixture(tempResponse(url))
    )

    private fun ordinaryResponses(flowurl: String): Array<Fixture> = arrayOf(
        fixture(searchResponse()),
        fixture(ppurlResponse("")),
        fixture(LYRIC_RESPONSE),
        fixture(rpcResponse(JSONObject().put("midurlinfo", JSONArray().put(JSONObject().put("flowurl", flowurl)))))
    )

    private fun searchResponse(key: String = "searchMusic", songs: JSONArray = JSONArray().put(JSONObject(SONG))): String {
        val body = JSONObject().put("song", JSONObject().put("list", songs))
        return JSONObject().put("code", 0).put(
            key,
            JSONObject().put("code", 0).put("data", JSONObject().put("body", body))
        ).toString()
    }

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
        private const val FULL_LYRIC_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/92.0.4515.105 Safari/537.36"
        private const val RESPONSE_LIMIT = 1024 * 1024
        private const val MUSICU_URL = "http://u.y.qq.com/cgi-bin/musicu.fcg"
        private const val TEMP_URL = "https://cdn.example/song.mp3?vkey=fixture"
        private const val LYRIC_RESPONSE = """{"code":0,"lyric":"[00:01.00]测试歌词"}"""
        private const val SONG = """{"id":123,"mid":"song-mid","name":"测试歌曲","singer":[{"name":"测试歌手"}],"file":{"media_mid":"media-mid"},"album":{"pmid":"album-pmid"}}"""
    }
}
