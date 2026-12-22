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
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class QQMusicClientTest {
    @Test fun tempPpurlBranchMatchesMarkdownRequestFieldsAndOrdering() {
        val url = "https://cdn.example/song.mp3?vkey=a%2Bb&from=fixture"
        val ppurl = "temp-token\"\\&+"
        val harness = FixtureClient(*tempResponses(url = url, ppurl = ppurl))

        val track = success(harness.subject.search("测试歌曲"))

        assertEquals("测试歌曲", track.title)
        assertEquals("测试歌手", track.singer)
        assertEquals("song-mid", track.mid)
        assertEquals(123L, track.songId)
        assertEquals("media-mid", track.mediaMid)
        assertEquals(url, track.playUrl)
        assertEquals("[00:01.00]测试歌词", track.lyric)
        assertEquals(264, track.durationSeconds)
        assertEquals("https://y.gtimg.cn/music/photo_new/T002R500x500M000album-pmid.jpg", track.coverUrl)
        assertEquals("https://y.qq.com/n/ryqq/songDetail/song-mid", track.landingUrl)
        assertEquals("http://c.y.qq.com/v8/playsong.html?songmid=song-mid", track.musicVideoLandingUrl)
        assertEquals(listOf("POST", "POST", "POST", "GET"), harness.requests.map { it.request.method })

        val searchRequest = harness.requests[0].request
        assertEquals("https", searchRequest.url.scheme)
        assertEquals("u6.y.qq.com", searchRequest.url.host)
        assertEquals("/cgi-bin/musicu.fcg", searchRequest.url.encodedPath)
        assertEquals("DoSearchForQQMusicDesktop", searchRequest.url.queryParameter("_webcgikey"))
        val search = harness.requests[0].payload!!
        assertEquals(setOf("comm", "req_0"), search.keys().asSequence().toSet())
        val searchComm = search.getJSONObject("comm")
        assertEquals(23, searchComm.getInt("ct"))
        assertEquals(0, searchComm.getInt("cv"))
        assertEquals("json", searchComm.getString("format"))
        assertEquals("utf-8", searchComm.getString("inCharset"))
        assertEquals("utf-8", searchComm.getString("outCharset"))
        assertEquals(0, searchComm.getInt("notice"))
        assertEquals("h5", searchComm.getString("platform"))
        assertEquals(1, searchComm.getInt("needNewCode"))
        assertFalse(searchComm.has("uin"))
        assertEquals(setOf("format", "inCharset", "outCharset", "notice", "platform", "needNewCode", "ct", "cv"),
            searchComm.keys().asSequence().toSet())
        listOf("ct", "cv", "notice", "needNewCode").forEach { assertTrue(searchComm.get(it) is Int) }
        val searchCall = search.getJSONObject("req_0")
        assertEquals("DoSearchForQQMusicDesktop", searchCall.getString("method"))
        assertEquals("music.search.SearchCgiService", searchCall.getString("module"))
        val searchParam = searchCall.getJSONObject("param")
        assertEquals("txt.mqq.all", searchParam.getString("remoteplace"))
        assertEquals(20, searchParam.getInt("num_per_page"))
        assertEquals(1, searchParam.getInt("page_num"))
        assertEquals(0, searchParam.getInt("search_type"))
        assertEquals("测试歌曲", searchParam.getString("query"))
        assertEquals(setOf("remoteplace", "search_type", "query", "page_num", "num_per_page"),
            searchParam.keys().asSequence().toSet())
        listOf("search_type", "page_num", "num_per_page").forEach { assertTrue(searchParam.get(it) is Int) }
        assertNull(searchRequest.url.queryParameter("data"))
        assertNull(searchRequest.header("Origin"))
        assertEquals("https://y.qq.com/", searchRequest.header("Referer"))
        assertEquals("application/json", searchRequest.header("Accept"))
        assertEquals("application/json; charset=UTF-8", searchRequest.header("Content-Type"))

        val obtainRequest = harness.requests[1].request
        assertEquals("https://$MUSICU_HOST/$MUSICU_PATH", obtainRequest.url.toString())
        assertEquals("application/json", obtainRequest.header("Content-Type"))
        assertEquals("http://aqqmusic.tc.qq.com/", obtainRequest.header("Referer"))
        val obtain = harness.requests[1].payload!!
        assertLiteComm(obtain, QQMusicAccountConfig.DEFAULT)
        val obtainCall = obtain.getJSONObject("request")
        assertEquals("music.qqmusiclite.MtLimitFreeSvr", obtainCall.getString("module"))
        assertEquals("Obtain", obtainCall.getString("method"))
        val obtainParam = obtainCall.getJSONObject("param")
        assertEquals(123L, obtainParam.getJSONArray("songid").getLong(0))
        assertTrue(obtainParam.getBoolean("need_ppurl"))

        val temp = harness.requests[2].payload!!
        assertLiteComm(temp, QQMusicAccountConfig.DEFAULT)
        val tempCall = temp.getJSONObject("request")
        assertEquals("CgiGetTempVkey", tempCall.getString("method"))
        assertEquals("music.vkey.GetVkey", tempCall.getString("module"))
        val tempParam = tempCall.getJSONObject("param")
        assertEquals("leaf", tempParam.getString("guid"))
        val song = tempParam.getJSONArray("songlist").getJSONObject(0)
        assertEquals("leaf", song.getString("mediamid"))
        assertEquals(ppurl, song.getString("tempVkey"))
        assertEquals("song-mid", song.getString("songMID"))

        val lyricRequest = harness.requests[3].request
        assertEquals("https://$LYRIC_HOST/$LYRIC_PATH", lyricRequest.url.toString().substringBefore('?'))
        assertEquals("json", lyricRequest.url.queryParameter("format"))
        assertEquals("1", lyricRequest.url.queryParameter("nobase64"))
        assertEquals("song-mid", lyricRequest.url.queryParameter("songmid"))
        harness.assertConsumedAndClosed()
    }

    @Test fun emptyPpurlUsesMarkdownOrdinaryVkeyPrefixAndParameterizedAccount() {
        val account = QQMusicAccountConfig("123456789", "987654321", "custom_guid", "custom_device")
        val harness = FixtureClient(*ordinaryResponses("M500media-mid.mp3?vkey=a%2Bb&from=fixture"))

        val candidateResult = harness.subject.searchCandidates("测试歌曲", account, 6)
        assertTrue(candidateResult is QQMusicSearchResult.Success)
        val candidates = candidateResult as QQMusicSearchResult.Success
        assertEquals(1, candidates.candidates.size)
        val track = success(harness.subject.resolveTrack(candidates.track, account))
        assertEquals("http://aqqmusic.tc.qq.com/M500media-mid.mp3?vkey=a%2Bb&from=fixture", track.playUrl)
        assertEquals(listOf("POST", "POST", "POST", "GET"), harness.requests.map { it.request.method })

        val search = harness.requests[0].payload!!
        assertFalse(search.getJSONObject("comm").has("uin"))
        val obtain = harness.requests[1].payload!!
        assertLiteComm(obtain, account)
        val vkey = harness.requests[2].payload!!
        assertLiteComm(vkey, account)
        val call = vkey.getJSONObject("request")
        assertEquals("UrlGetVkey", call.getString("method"))
        val param = call.getJSONObject("param")
        assertEquals("custom_guid", param.getString("guid"))
        assertEquals("song-mid", param.getJSONArray("songmid").getString(0))
        assertEquals("M500media-mid.mp3", param.getJSONArray("filename").getString(0))
        assertFalse(param.has("songlist"))
        harness.assertConsumedAndClosed()
    }

    @Test fun searchCandidatesUsesRequestedLengthAndDoesNotRequestCredentialsUntilSelection() {
        val first = JSONObject(SONG)
        val second = JSONObject(SONG).put("id", 456).put("mid", "second-mid").put("name", "第二首")
            .put("file", JSONObject().put("media_mid", "second-media"))
        val harness = FixtureClient(fixture(searchResponse(songs = JSONArray().put(first).put(second))))

        val candidateResult = harness.subject.searchCandidates("测试歌曲", QQMusicAccountConfig.DEFAULT, 2)
        assertTrue(candidateResult is QQMusicSearchResult.Success)
        val result = candidateResult as QQMusicSearchResult.Success

        assertEquals(listOf("测试歌曲", "第二首"), result.candidates.map { it.title })
        assertEquals("", result.track.playUrl)
        assertEquals(123L, result.track.songId)
        assertEquals("media-mid", result.track.mediaMid)
        assertEquals(1, harness.requests.size)
        val payload = harness.requests.single().payload!!
        assertEquals(20, payload.getJSONObject("req_0").getJSONObject("param").getInt("num_per_page"))
        harness.assertConsumedAndClosed()
    }

    @Test fun searchLengthIsBoundedToTwentyAndBlankKeywordMakesNoRequest() {
        val harness = FixtureClient(fixture(searchResponse()))
        success(harness.subject.searchCandidates("测试", QQMusicAccountConfig.DEFAULT, 999))
        val payload = harness.requests.single().payload!!
        assertEquals(20, payload.getJSONObject("req_0").getJSONObject("param").getInt("num_per_page"))
        harness.assertConsumedAndClosed()

        val blank = FixtureClient()
        assertSame(QQMusicSearchResult.NotFound, blank.subject.searchCandidates("  ", QQMusicAccountConfig.DEFAULT, 10))
        assertTrue(blank.requests.isEmpty())
    }

    @Test fun documentedSearchSchemaHasNoSmartboxOrReqFallback() {
        for (oldKey in listOf("req", "searchMusic")) {
            val harness = FixtureClient(fixture(searchResponse(key = oldKey)))
            assertSame(QQMusicSearchResult.Unavailable, harness.subject.search("测试歌曲"))
            assertEquals(1, harness.requests.size)
            assertEquals("/cgi-bin/musicu.fcg", harness.requests.single().request.url.encodedPath)
            harness.assertConsumedAndClosed()
        }
    }

    @Test fun emptyDesktopListIsNotFoundWithoutSmartboxFallback() {
        val harness = FixtureClient(fixture(searchResponse(songs = JSONArray())))
        assertSame(QQMusicSearchResult.NotFound, harness.subject.searchCandidates("测试歌曲", QQMusicAccountConfig.DEFAULT, 10))
        assertEquals(1, harness.requests.size)
        harness.assertConsumedAndClosed()
    }

    @Test fun malformedDesktopSearchIsUnavailableWithoutFallbackRequests() {
        for (body in listOf("{", "[]", """{"code":0,"data":{}}""")) {
            val harness = FixtureClient(fixture(body))
            assertSame(QQMusicSearchResult.Unavailable, harness.subject.search("测试歌曲"))
            assertEquals(1, harness.requests.size)
            harness.assertConsumedAndClosed()
        }
    }

    @Test fun searchRequiresSuccessfulRootAndNestedCodesAndAListArray() {
        val valid = JSONObject(searchResponse())
        val rootError = JSONObject(valid.toString()).put("code", 8)
        val noRootCode = JSONObject(valid.toString()).apply { remove("code") }
        val noNestedCode = JSONObject(valid.toString()).apply { getJSONObject("req_0").remove("code") }
        val nestedError = JSONObject(valid.toString()).apply { getJSONObject("req_0").put("code", 7) }
        val badList = JSONObject(valid.toString()).apply {
            getJSONObject("req_0").getJSONObject("data").getJSONObject("body")
                .getJSONObject("song").put("list", JSONObject())
        }
        for (response in listOf(rootError, noRootCode, noNestedCode, nestedError, badList)) {
            val harness = FixtureClient(fixture(response.toString()))
            assertSame(QQMusicSearchResult.Unavailable,
                harness.subject.searchCandidates("测试", QQMusicAccountConfig.DEFAULT, 10))
            assertEquals(1, harness.requests.size)
            harness.assertConsumedAndClosed()
        }
    }

    @Test fun searchEscapesReservedTextInPostBodyAndDoesNotRequirePlaybackAccount() {
        val keyword = "中文 \"引号\" \\路径 &+=? #\n🎵"
        val harness = FixtureClient(fixture(searchResponse()))
        val invalidPlaybackAccount = QQMusicAccountConfig("", "invalid", "", "")
        success(harness.subject.searchCandidates("  $keyword  ", invalidPlaybackAccount, 10))
        val captured = harness.requests.single()
        assertEquals(keyword, captured.payload!!.getJSONObject("req_0").getJSONObject("param").getString("query"))
        assertEquals("_webcgikey=DoSearchForQQMusicDesktop", captured.request.url.encodedQuery)
        assertFalse(captured.payload.getJSONObject("comm").has("uin"))
        harness.assertConsumedAndClosed()
    }

    @Test fun candidateSelectionDeduplicatesMidsPreservesPlaybackMetadataAndCapsOnePage() {
        val item = JSONObject(SONG).put("title", "标题优先").put("name", "备用名称")
            .put("singer", JSONArray().put(JSONObject().put("name", "甲"))
                .put(JSONObject().put("name", "")).put(JSONObject().put("name", "乙")))
        val rows = JSONArray().put(item).put(JSONObject(item.toString()))
            .put(JSONObject(SONG).put("id", 0).put("mid", "bad-id"))
            .put(JSONObject(SONG).put("mid", "bad-media").put("file", JSONObject()))
        for (i in 4 until 24) rows.put(JSONObject(SONG).put("id", i + 1).put("mid", "mid-$i"))
        val harness = FixtureClient(fixture(searchResponse(songs = rows)))
        val result = harness.subject.searchCandidates("测试", QQMusicAccountConfig.DEFAULT, 50) as QQMusicSearchResult.Success
        assertEquals(17, result.candidates.size)
        assertEquals("标题优先", result.track.title)
        assertEquals("甲、乙", result.track.singer)
        assertEquals("media-mid", result.track.mediaMid)
        assertEquals(123L, result.track.songId)
        assertEquals(264, result.track.durationSeconds)
        assertEquals("https://y.gtimg.cn/music/photo_new/T002R500x500M000album-pmid.jpg", result.track.coverUrl)
        assertEquals("mid-19", result.candidates.last().mid)
        harness.assertConsumedAndClosed()
    }

    @Test fun searchRejectsMoreThanOneHundredCodePointsWithoutNetwork() {
        val harness = FixtureClient()
        assertSame(QQMusicSearchResult.Unavailable,
            harness.subject.searchCandidates("🎵".repeat(101), QQMusicAccountConfig.DEFAULT, 10))
        assertTrue(harness.requests.isEmpty())
        val boundary = FixtureClient(fixture(searchResponse()))
        success(boundary.subject.searchCandidates("🎵".repeat(100), QQMusicAccountConfig.DEFAULT, 10))
        boundary.assertConsumedAndClosed()
    }

    @Test fun searchResponseIsBoundedToFiveHundredTwelveKiB() {
        for (declared in listOf(-1L, (512 * 1024 + 1).toLong())) {
            val harness = FixtureClient(fixture(" ".repeat(512 * 1024 + 1), declaredLength = declared))
            assertSame(QQMusicSearchResult.Unavailable,
                harness.subject.searchCandidates("测试", QQMusicAccountConfig.DEFAULT, 10))
            harness.assertConsumedAndClosed()
        }
    }

    @Test fun readOnlyZteStatusQueriesOnlyStatusMethodsAndUsesConfiguredAccount() {
        val account = QQMusicAccountConfig("123456789", "987654321", "ignored", "ignored")
        val harness = FixtureClient(
            dynamicFixture { request -> jsonpStatusResponse(request, JSONObject()
                .put("vip_remain_time", 7200)
                .put("show_status", 2)
                .put("vip_end_time", 1_900_000_000L)
                .put("already_handsel_count", 4)
                .put("max_handsel_count", 10)
                .put("video_reward_time", 600)
                .put("sign_reward_time", 300)) },
            dynamicFixture { request -> jsonpStatusResponse(request, JSONObject()
                .put("can_auditioned", true)) }
        )

        val status = harness.subject.queryZteAccountStatus(account)

        assertEquals("123456789", status.uin)
        assertEquals("987654321", status.uid)
        assertEquals(7200L, status.remainSeconds)
        assertEquals(2, status.statusCode)
        assertEquals(1_900_000_000L, status.expireEpochSeconds)
        assertEquals(4, status.alreadyClaimed)
        assertEquals(10, status.claimLimit)
        assertEquals(600L, status.videoRewardSeconds)
        assertEquals(300L, status.signRewardSeconds)
        assertEquals(true, status.canAudition)
        assertEquals(2, harness.requests.size)
        val methods = harness.requests.map { statusMethod(it.request) }
        assertEquals(listOf("QueryHandselVipInfo", "QueryHandselRemainTime"), methods)
        assertFalse(methods.contains("HandselVipListenTime"))
        harness.requests.forEach { captured ->
            assertEquals("https", captured.request.url.scheme)
            assertEquals("123456789", JSONObject(captured.request.url.queryParameter("data")!!)
                .getJSONObject("comm").getString("uin"))
            assertEquals("987654321", JSONObject(captured.request.url.queryParameter("data")!!)
                .getJSONObject("comm").getString("uid"))
            assertFalse(JSONObject(captured.request.url.queryParameter("data")!!).getJSONObject("comm").has("OpenUDID"))
        }
        harness.assertConsumedAndClosed()
    }

    @Test fun invalidUinStopsReadOnlyStatusQueryBeforeNetwork() {
        val harness = FixtureClient()
        val error = runCatching {
            harness.subject.queryZteAccountStatus(QQMusicAccountConfig("not-a-number", "", "", ""))
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertTrue(harness.requests.isEmpty())
    }

    @Test fun supplementalStatusFailureReturnsPrimaryReadOnlyStatus() {
        val harness = FixtureClient(
            dynamicFixture { request -> jsonpStatusResponse(request, JSONObject().put("show_status", 2).put("vip_remain_time", 120)) },
            fixture("{", code = 500)
        )
        val status = harness.subject.queryZteAccountStatus(QQMusicAccountConfig.DEFAULT)
        assertEquals(2, status.statusCode)
        assertEquals(120L, status.remainSeconds)
        assertFalse(status.supplementalQuerySucceeded)
        harness.assertConsumedAndClosed()
    }

    @Test fun lyricFailureDoesNotBlockResolvedTrack() {
        val responses = tempResponses().toMutableList()
        responses[3] = fixture("{", code = 500)
        val harness = FixtureClient(*responses.toTypedArray())
        val track = success(harness.subject.search("测试歌曲"))
        assertEquals("", track.lyric)
        assertEquals(TEMP_URL, track.playUrl)
        assertEquals("GET", harness.requests.last().request.method)
        harness.assertConsumedAndClosed()
    }

    @Test fun ordinaryVkeyBranchIsUsedOnlyWhenServerReturnsEmptyPpurl() {
        val obtainFailure = FixtureClient(fixture(searchResponse()), fixture(rpcResponse(JSONObject(), code = 8)))
        assertSame(QQMusicSearchResult.Unavailable, obtainFailure.subject.search("测试歌曲"))
        assertEquals(2, obtainFailure.requests.size)
        obtainFailure.assertConsumedAndClosed()

        val tempFailure = FixtureClient(
            fixture(searchResponse()),
            fixture(ppurlResponse("ppurl")),
            fixture(tempResponse("file:///not-a-network-audio"))
        )
        assertSame(QQMusicSearchResult.Unavailable, tempFailure.subject.search("测试歌曲"))
        assertEquals(listOf("POST", "POST", "POST"), tempFailure.requests.map { it.request.method })
        tempFailure.assertConsumedAndClosed()
    }

    @Test fun nonemptyWhitespacePpurlUsesTemporaryBranchExactlyAsDocumented() {
        val harness = FixtureClient(*tempResponses(url = TEMP_URL, ppurl = " "))
        success(harness.subject.search("测试歌曲"))
        assertEquals("CgiGetTempVkey", harness.requests[2].payload!!.getJSONObject("request").getString("method"))
        assertEquals(" ", harness.requests[2].payload!!.getJSONObject("request").getJSONObject("param")
            .getJSONArray("songlist").getJSONObject(0).getString("tempVkey"))
        harness.assertConsumedAndClosed()
    }

    @Test fun accountDefaultsMatchRequestMarkdown() {
        assertEquals("3316236155", QQMusicAccountConfig.DEFAULT.uin)
        assertEquals("3316236155", QQMusicAccountConfig.DEFAULT.uid)
        assertEquals("leaf", QQMusicAccountConfig.DEFAULT.guid)
        assertEquals("160036", QQMusicAccountConfig.DEFAULT.openUdid)
        val harness = FixtureClient(*tempResponses())
        success(harness.subject.search("测试歌曲"))
        assertFalse(harness.requests[0].payload!!.getJSONObject("comm").has("uin"))
        harness.assertConsumedAndClosed()
    }

    @Test fun blankUidFallsBackToUinAndOpenUdidRemainsOptional() {
        val account = QQMusicAccountConfig("123456789", "", "leaf", "")
        val harness = FixtureClient(*tempResponses())
        success(harness.subject.search("测试歌曲", account))
        val obtainComm = harness.requests[1].payload!!.getJSONObject("comm")
        assertEquals("123456789", obtainComm.getString("uin"))
        assertEquals("123456789", obtainComm.getString("uid"))
        assertEquals("", obtainComm.getString("OpenUDID"))
        val vkeyComm = harness.requests[2].payload!!.getJSONObject("comm")
        assertEquals("123456789", vkeyComm.getString("uin"))
        assertEquals("123456789", vkeyComm.getString("uid"))
        assertEquals("", vkeyComm.getString("OpenUDID"))
        harness.assertConsumedAndClosed()
    }

    @Test fun unsuccessfulHttpResponsesAreRejectedAndAlwaysClosed() {
        for (code in listOf(403, 404, 500)) {
            val response = fixture("{}", code = code)
            val harness = FixtureClient(response)
            assertSame(QQMusicSearchResult.Unavailable, harness.subject.search("测试歌曲"))
            assertEquals(0, response.body.bytesRead)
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
        assertTrue(response.body.bytesRead >= RESPONSE_LIMIT)
        assertTrue(response.body.bytesRead <= RESPONSE_LIMIT + 8192L)
        assertTrue(response.body.bytesRead < RESPONSE_LIMIT + 65536L)
        harness.assertConsumedAndClosed()
    }

    @Test fun emptyBodyAndIoFailureReturnUnavailableAndReleaseResponse() {
        for (body in listOf(TrackingBody(""), TrackingBody("{}", readFailure = IOException("fixture read failure")))) {
            val harness = FixtureClient(Fixture(200, body))
            assertSame(QQMusicSearchResult.Unavailable, harness.subject.search("测试歌曲"))
            harness.assertConsumedAndClosed()
        }
    }

    private fun success(result: QQMusicSearchResult): QQMusicTrack {
        assertTrue("Expected a successful fixture result, got $result", result is QQMusicSearchResult.Success)
        return (result as QQMusicSearchResult.Success).track
    }

    private fun assertLiteComm(payload: JSONObject, account: QQMusicAccountConfig = QQMusicAccountConfig.DEFAULT) {
        val comm = payload.getJSONObject("comm")
        assertEquals("11", comm.getString("ct"))
        assertEquals("22060004", comm.getString("cv"))
        assertEquals("ztelite", comm.getString("tmeAppID"))
        assertEquals(account.openUdid, comm.getString("OpenUDID"))
        assertEquals(account.uid, comm.getString("uid"))
        assertEquals(account.uin, comm.getString("uin"))
    }

    private fun tempResponses(url: String = TEMP_URL, ppurl: String = "temp-token"): Array<Fixture> = arrayOf(
        fixture(searchResponse()),
        fixture(ppurlResponse(ppurl)),
        fixture(tempResponse(url)),
        fixture(LYRIC_RESPONSE)
    )

    private fun ordinaryResponses(flowurl: String): Array<Fixture> = arrayOf(
        fixture(searchResponse()),
        fixture(ppurlResponse("")),
        fixture(rpcResponse(JSONObject().put("midurlinfo", JSONArray().put(JSONObject().put("flowurl", flowurl))))),
        fixture(LYRIC_RESPONSE)
    )

    private fun searchResponse(key: String = "req_0", songs: JSONArray = JSONArray().put(JSONObject(SONG))): String {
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
        JSONObject().put("data", JSONObject().put("leaf", JSONObject().put("purl", url)))
    )

    private fun rpcResponse(data: JSONObject, code: Int = 0): String = JSONObject()
        .put("code", 0)
        .put("request", JSONObject().put("code", code).put("data", data))
        .toString()

    private fun statusMethod(request: Request): String = JSONObject(request.url.queryParameter("data")!!)
        .getJSONObject("request").getString("method")

    private fun jsonpStatusResponse(request: Request, data: JSONObject): String {
        val callback = request.url.queryParameter("callback")!!
        val method = statusMethod(request)
        val requestData = JSONObject().put("code", 0).put("data", data)
        return "$callback(${JSONObject().put("request", requestData)});"
    }

    private fun fixture(text: String, code: Int = 200, declaredLength: Long? = null): Fixture =
        Fixture(code, TrackingBody(text, declaredLength))

    private fun dynamicFixture(code: Int = 200, body: (Request) -> String): Fixture =
        Fixture(code, TrackingBody("dynamic response"), body)

    private data class Fixture(
        val code: Int,
        val body: TrackingBody,
        val bodyForRequest: ((Request) -> String)? = null
    )
    private data class CapturedRequest(val request: Request, val payload: JSONObject?)

    private class FixtureClient(private vararg val responses: Fixture) {
        val requests = mutableListOf<CapturedRequest>()
        private val bodies = mutableListOf<TrackingBody>()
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
                check(consumed < responses.size) { "Unexpected extra request: ${request.method} ${request.url.encodedPath}" }
                val fixture = responses[consumed++]
                val body = fixture.bodyForRequest?.invoke(request)?.let(::TrackingBody) ?: fixture.body
                bodies += body
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(fixture.code)
                    .message("Fixture")
                    .body(body)
                    .build()
            }.build(),
            logError = { message, error -> loggedErrors += "$message ${error.message.orEmpty()}" }
        )

        fun assertConsumedAndClosed() {
            assertEquals("Expected every queued fixture to be consumed", responses.size, consumed)
            bodies.forEachIndexed { index, body -> assertTrue("Response body $index should be closed", body.closed) }
            responses.filter { it.bodyForRequest == null }.forEach { assertTrue("Static response body should be closed", it.body.closed) }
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
            override fun close() { closed = true; super.close() }
        }.buffer()
        override fun contentType(): MediaType = "application/json; charset=utf-8".toMediaType()
        override fun contentLength(): Long = length
        override fun source(): BufferedSource = stream
    }

    companion object {
        private const val RESPONSE_LIMIT = 512 * 1024
        private const val MUSICU_HOST = "u.y.qq.com"
        private const val MUSICU_PATH = "cgi-bin/musicu.fcg"
        private const val LYRIC_HOST = "c.y.qq.com"
        private const val LYRIC_PATH = "lyric/fcgi-bin/fcg_query_lyric_new.fcg"
        private const val TEMP_URL = "https://cdn.example/song.mp3?vkey=fixture"
        private const val LYRIC_RESPONSE = """{"code":0,"lyric":"[00:01.00]测试歌词"}"""
        private const val SONG = """{"id":123,"mid":"song-mid","name":"测试歌曲","interval":264,"singer":[{"name":"测试歌手"}],"file":{"media_mid":"media-mid"},"album":{"pmid":"album-pmid"}}"""
    }
}
