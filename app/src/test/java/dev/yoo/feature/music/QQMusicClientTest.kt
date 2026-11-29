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
        for (index in listOf(0, 2)) {
            val request = harness.requests[index].request
            assertEquals("http://aqqmusic.tc.qq.com/", request.header("referer"))
            assertEquals("Mozilla/5.0 Chrome/92.0.4515.105 Safari/537.36", request.header("user-agent"))
        }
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
        assertEquals(1, searchParam.getInt("grp"))
        assertEquals(1, searchParam.getInt("num_per_page"))
        assertEquals(1, searchParam.getInt("page_num"))
        assertEquals(0, searchParam.getInt("search_type"))
        assertEquals("测试歌曲", searchParam.getString("query"))
        val obtain = harness.requests[1].payload!!
        assertLiteComm(obtain)
        val obtainCall = obtain.getJSONObject("request")
        assertEquals("music.qqmusiclite.MtLimitFreeSvr", obtainCall.getString("module"))
        assertEquals("Obtain", obtainCall.getString("method"))
        assertEquals(123L, obtainCall.getJSONObject("param").getJSONArray("songid").getLong(0))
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
        assertEquals("test-guid", tempParam.getString("guid"))
        val song = tempParam.getJSONArray("songlist").getJSONObject(0)
        assertEquals("yun", song.getString("mediamid"))
        assertEquals(ppurl, song.getString("tempVkey"))
        assertEquals("song-mid", song.getString("songMID"))
        harness.assertConsumedAndClosed()
    }

    @Test fun emptyPpurlUsesOrdinaryVkeyAndSourceBaseHost() {
        val harness = FixtureClient(*ordinaryResponses("M500media-mid.mp3?vkey=a%2Bb&from=fixture"))

        val track = success(harness.subject.search("测试歌曲"))

        assertEquals("http://aqqmusic.tc.qq.com/M500media-mid.mp3?vkey=a%2Bb&from=fixture", track.playUrl)
        val payload = harness.requests[3].payload!!
        assertLiteComm(payload)
        val call = payload.getJSONObject("request")
        assertEquals("music.vkey.GetVkey", call.getString("module"))
        assertEquals("UrlGetVkey", call.getString("method"))
        val param = call.getJSONObject("param")
        assertEquals("test-guid", param.getString("guid"))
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

    @Test fun chineseQuotesBackslashesAndQuerySeparatorsRoundTripExactlyOnce() {
        val keyword = "中文 \"引号\" \\路径 &+=? #\n🎵"
        val harness = FixtureClient(fixture(searchResponse(songs = JSONArray())))

        assertSame(QQMusicSearchResult.NotFound, harness.subject.search(keyword))

        val request = harness.requests.single().request
        val payload = JSONObject(request.url.queryParameter("data")!!)
        assertEquals(keyword, payload.getJSONObject("searchMusic").getJSONObject("param").getString("query"))
        assertEquals(setOf("data"), request.url.queryParameterNames)
        assertTrue(request.url.encodedQuery!!.contains("%2B"))
        assertTrue(request.url.encodedQuery!!.contains("%26"))
        assertFalse(request.url.encodedQuery!!.contains("中文"))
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
                assertFalse(logged.contains("test-guid"))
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
            rpcResponse(JSONObject().put("data", JSONObject().put("Yun", JSONObject().put("purl", TEMP_URL))))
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

    @Test fun absoluteHttpAndHttpsFlowurlsArePreservedAndOtherSchemesRejected() {
        for (url in listOf("http://cdn.example/song.mp3?vkey=a%2Bb", "https://cdn.example/song.mp3?vkey=a%2Bb")) {
            val harness = FixtureClient(*ordinaryResponses(url))
            assertEquals(url, success(harness.subject.search("测试歌曲")).playUrl)
            harness.assertConsumedAndClosed()
        }
        for (url in listOf("", "ftp://cdn.example/song.mp3", "javascript:alert(1)")) {
            val harness = FixtureClient(*ordinaryResponses(url))
            assertSame(QQMusicSearchResult.Unavailable, harness.subject.search("测试歌曲"))
            harness.assertConsumedAndClosed()
        }
        val tempHttp = FixtureClient(*tempResponses(url = "http://cdn.example/song.mp3?vkey=a%2Bb"))
        assertEquals("http://cdn.example/song.mp3?vkey=a%2Bb", success(tempHttp.subject.search("测试歌曲")).playUrl)
        tempHttp.assertConsumedAndClosed()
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
        JSONObject().put("data", JSONObject().put("yun", JSONObject().put("purl", url)))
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
            logError = { message, error -> loggedErrors += "$message ${error.message.orEmpty()}" },
            guidFactory = { "test-guid" }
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
        private const val MUSICU_URL = "http://u.y.qq.com/cgi-bin/musicu.fcg"
        private const val TEMP_URL = "https://cdn.example/song.mp3?vkey=fixture"
        private const val LYRIC_RESPONSE = """{"code":0,"lyric":"[00:01.00]测试歌词"}"""
        private const val SONG = """{"id":123,"mid":"song-mid","name":"测试歌曲","singer":[{"name":"测试歌手"}],"file":{"media_mid":"media-mid"},"album":{"pmid":"album-pmid"}}"""
    }
}
