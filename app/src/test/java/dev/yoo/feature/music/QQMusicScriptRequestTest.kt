package dev.yoo.feature.music

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.InvocationTargetException

/**
 * Expected Requests come from four pure methods extracted from the supplied source
 * by run_qq_music_script_contract_tests.py, not from a handwritten parameter fixture.
 * Interceptors supply every response; no socket, original plugin or host data is used.
 */
class QQMusicScriptRequestTest {
    private lateinit var oracleClass: Class<*>

    @Before fun requireExplicitSourceDerivedOracle() {
        val generated = try {
            Class.forName("dev.yoo.feature.music.ScriptOracle")
        } catch (_: ClassNotFoundException) {
            null
        }
        assumeTrue("Opt-in contract suite: run scripts/run_qq_music_script_contract_tests.py with --source or --zip", generated != null)
        oracleClass = generated!!
    }

    @Suppress("UNCHECKED_CAST")
    private fun sourceRequests(keyword: String, id: String, mid: String, mediaMid: String, ppurl: String): List<Request> {
        try {
            return oracleClass.getMethod("requests", String::class.java, String::class.java,
                String::class.java, String::class.java, String::class.java)
                .invoke(null, keyword, id, mid, mediaMid, ppurl) as List<Request>
        } catch (error: InvocationTargetException) {
            throw error.targetException
        }
    }

    @Test fun temporaryBranchMatchesEverySourceRequestFieldAndJsonType() {
        checkContract("测试歌曲", "123", "song-mid", "media-mid", "temp-token\"\\&+")
    }

    @Test fun ordinaryBranchMatchesEverySourceRequestFieldAndJsonType() {
        checkContract("测试歌曲", "123", "song-mid", "media-mid", "")
    }

    @Test fun rawSearchAndLyricUrlsMatchSourceCanonicalizationForReservedCharacters() {
        checkContract("中文 \"引号\" \\路径 &+=? #\n🎵", "123", "mid&+=?#中文", "media-mid", "token", parseSearch = false)
    }

    @Test fun whitespacePpurlRemainsTemporaryAndMaximumIntegerSongIdIsPreserved() {
        checkContract("测试歌曲", Int.MAX_VALUE.toString(), "song-mid", "media-mid", " ")
    }

    @Test fun integerOverflowIsRejectedBeforeObtainWithoutChangingSourceIntegerType() {
        val overflow = "2147483648"
        var oracleRejected = false
        try {
            sourceRequests("测试歌曲", overflow, "song-mid", "media-mid", "")
        } catch (_: NumberFormatException) {
            oracleRejected = true
        }
        assertTrue("The source Integer.parseInt must reject overflow", oracleRejected)
        val fixture = CaptureFixture("测试歌曲", overflow, "song-mid", "media-mid", "")
        assertEquals(QQMusicSearchResult.Unavailable, fixture.client.search("测试歌曲"))
        assertEquals(1, fixture.requests.size)
    }

    private fun checkContract(
        keyword: String,
        id: String,
        mid: String,
        mediaMid: String,
        ppurl: String,
        parseSearch: Boolean = true
    ) {
        val expected = sourceRequests(keyword, id, mid, mediaMid, ppurl)
        val fixture = CaptureFixture(keyword, id, mid, mediaMid, ppurl)
        val result = fixture.client.search(keyword)
        assertTrue("Expected fixture success, got $result", result is QQMusicSearchResult.Success)
        val actual = fixture.requests
        assertEquals("search -> Obtain -> lyric -> selected vkey", 4, actual.size)
        assertEquals(expected.size, actual.size)
        for (index in expected.indices) {
            val source = expected[index]
            val production = actual[index]
            assertEquals("method[$index]", source.method, production.method)
            assertEquals("canonical URL[$index]", source.url, production.url)
            assertEquals("explicit headers[$index]", source.headers, production.headers)
            assertEquals("body media type[$index]", source.body?.contentType(), production.body?.contentType())
            val expectedBody = body(source)
            val actualBody = body(production)
            assertEquals("serialized body[$index]", expectedBody, actualBody)
            if (expectedBody != null) {
                assertJsonStrict("body[$index]", JSONObject(expectedBody), JSONObject(actualBody!!))
            }
        }
        if (parseSearch) {
            assertJsonStrict("search.data", JSONObject(expected[0].url.queryParameter("data")!!),
                JSONObject(actual[0].url.queryParameter("data")!!))
        }
        val obtain = JSONObject(body(actual[1])!!).getJSONObject("request").getJSONObject("param")
        assertTrue("songid is Integer, not a numeric string or Long", obtain.getJSONArray("songid").get(0) is Int)
        val temp = ppurl != ""
        val expectedPlayUrl = if (temp) "https://cdn.example/temporary.mp3?vkey=a%2Bb" else
            "http://sjy.stream.qqmusic.qq.com/M500$mediaMid.mp3?vkey=a%2Bb"
        assertEquals(expectedPlayUrl, (result as QQMusicSearchResult.Success).track.playUrl)
        assertEquals(4, fixture.consumed)
    }

    private fun body(request: Request): String? = request.body?.let {
        val buffer = Buffer()
        it.writeTo(buffer)
        buffer.readUtf8()
    }

    private fun assertJsonStrict(path: String, expected: Any, actual: Any) {
        when (expected) {
            is JSONObject -> {
                assertTrue("$path is JSONObject", actual is JSONObject)
                actual as JSONObject
                val keys = expected.keys().asSequence().toSet()
                assertEquals("$path complete key set", keys, actual.keys().asSequence().toSet())
                keys.forEach { assertJsonStrict("$path.$it", expected.get(it), actual.get(it)) }
            }
            is JSONArray -> {
                assertTrue("$path is JSONArray", actual is JSONArray)
                actual as JSONArray
                assertEquals("$path length", expected.length(), actual.length())
                for (index in 0 until expected.length()) {
                    assertJsonStrict("$path[$index]", expected.get(index), actual.get(index))
                }
            }
            else -> {
                assertEquals("$path exact JSON value type", expected.javaClass, actual.javaClass)
                assertEquals("$path value", expected, actual)
            }
        }
    }

    private class CaptureFixture(keyword: String, id: String, mid: String, mediaMid: String, ppurl: String) {
        val requests = mutableListOf<Request>()
        var consumed = 0
            private set
        private val rpc: (JSONObject) -> String = { data ->
            JSONObject().put("code", 0).put("request", JSONObject().put("code", 0).put("data", data)).toString()
        }
        private val song = JSONObject().put("id", id).put("mid", mid).put("name", keyword)
            .put("singer", JSONArray().put(JSONObject().put("name", "测试歌手")))
            .put("album", JSONObject().put("pmid", "album-pmid"))
            .put("file", JSONObject().put("media_mid", mediaMid))
        private val responses = listOf(
            JSONObject().put("code", 0).put("searchMusic", JSONObject().put("code", 0)
                .put("data", JSONObject().put("body", JSONObject().put("song", JSONObject()
                    .put("list", JSONArray().put(song)))))).toString(),
            rpc(JSONObject().put("tracks", JSONArray().put(JSONObject().put("control", JSONObject().put("ppurl", ppurl))))),
            """{"code":0,"lyric":"[00:01.00]fixture"}""",
            if (ppurl != "") rpc(JSONObject().put("data", JSONObject().put("Yun", JSONObject()
                .put("purl", "https://cdn.example/temporary.mp3?vkey=a%2Bb")))) else
                rpc(JSONObject().put("midurlinfo", JSONArray().put(JSONObject().put("flowurl", "M500$mediaMid.mp3?vkey=a%2Bb"))))
        )
        val client = QQMusicClient(
            client = OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                requests += request
                check(consumed < responses.size) { "Unexpected request" }
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("Fixture")
                    .body(responses[consumed++].toResponseBody("application/json".toMediaType())).build()
            }.build(),
            logError = { _, _ -> }
        )
    }
}
