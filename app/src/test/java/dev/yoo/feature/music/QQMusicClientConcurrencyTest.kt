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
import org.junit.Test
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class QQMusicClientConcurrencyTest {
    @Test fun independentClientsKeepConcurrentTemporaryVkeyFlowsIsolated() {
        val server = ConcurrentMusicServer(barrierParticipants = 2)
        val first = QQMusicClient(
            client = server.newClient(),
            logError = { _, error -> throw AssertionError("Unexpected fixture error", error) },
            guidFactory = { "request-guid-alpha" }
        )
        val second = QQMusicClient(
            client = server.newClient(),
            logError = { _, error -> throw AssertionError("Unexpected fixture error", error) },
            guidFactory = { "request-guid-beta" }
        )
        val executor = Executors.newFixedThreadPool(2)
        try {
            val alphaFuture = executor.submit(Callable { first.search("alpha") })
            val betaFuture = executor.submit(Callable { second.search("beta") })
            val alpha = success(alphaFuture.get(10, TimeUnit.SECONDS))
            val beta = success(betaFuture.get(10, TimeUnit.SECONDS))

            assertEquals("https://cdn.example/mid-alpha.mp3", alpha.playUrl)
            assertEquals("https://cdn.example/mid-beta.mp3", beta.playUrl)
            val bySongMid = server.vkeyRequests.associateBy { it.songMid }
            assertEquals(setOf("mid-alpha", "mid-beta"), bySongMid.keys)
            assertEquals("request-guid-alpha", bySongMid.getValue("mid-alpha").guid)
            assertEquals("request-guid-beta", bySongMid.getValue("mid-beta").guid)
            assertEquals("ppurl-101", bySongMid.getValue("mid-alpha").ppurl)
            assertEquals("ppurl-202", bySongMid.getValue("mid-beta").ppurl)
            assertEquals(setOf("request-guid-alpha", "request-guid-beta"), server.vkeyRequests.map { it.guid }.toSet())
            assertTrue(server.vkeyRequests.all { it.mediaId == "yun" })
            assertEquals(setOf("nouid"), server.obtainRequests.map { it.openUdid }.toSet())
            assertEquals(setOf("3449496653"), server.obtainRequests.map { it.uid }.toSet())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test fun repeatedConcurrentAndLaterSearchesOnOneClientGetFreshGuids() {
        val server = ConcurrentMusicServer(barrierParticipants = 2)
        val client = QQMusicClient(
            client = server.newClient(),
            logError = { _, error -> throw AssertionError("Unexpected fixture error", error) }
        )
        val executor = Executors.newFixedThreadPool(2)
        try {
            val alphaFuture = executor.submit(Callable { client.search("alpha") })
            val betaFuture = executor.submit(Callable { client.search("beta") })
            val alpha = success(alphaFuture.get(10, TimeUnit.SECONDS))
            val beta = success(betaFuture.get(10, TimeUnit.SECONDS))
            val gamma = success(client.search("gamma"))

            assertEquals("https://cdn.example/mid-alpha.mp3", alpha.playUrl)
            assertEquals("https://cdn.example/mid-beta.mp3", beta.playUrl)
            assertEquals("https://cdn.example/mid-gamma.mp3", gamma.playUrl)
            val guidsBySongMid = server.vkeyRequests.associate { it.songMid to it.guid }
            assertEquals(setOf("mid-alpha", "mid-beta", "mid-gamma"), guidsBySongMid.keys)
            assertEquals(3, guidsBySongMid.values.toSet().size)
            assertEquals("ppurl-101", server.vkeyRequests.single { it.songMid == "mid-alpha" }.ppurl)
            assertEquals("ppurl-202", server.vkeyRequests.single { it.songMid == "mid-beta" }.ppurl)
            assertEquals("ppurl-303", server.vkeyRequests.single { it.songMid == "mid-gamma" }.ppurl)
            assertTrue(guidsBySongMid.values.all { it.matches(Regex("[0-9a-f]{32}")) })
            assertTrue(server.vkeyRequests.all { it.mediaId == "yun" })
            assertEquals(3, server.obtainRequests.size)
            assertTrue(server.obtainRequests.all { it.openUdid == "nouid" && it.uid == "3449496653" })
        } finally {
            executor.shutdownNow()
        }
    }

    private fun success(result: QQMusicSearchResult): QQMusicTrack {
        assertTrue("Expected successful fixture result, got $result", result is QQMusicSearchResult.Success)
        return (result as QQMusicSearchResult.Success).track
    }

    /**
     * Contract mock deliberately associates temporary URLs by request GUID, then releases
     * overlapping calls together. This verifies client-side isolation only; it does not assert
     * that the live QQ service uses this server-side association behavior.
     */
    private class ConcurrentMusicServer(private val barrierParticipants: Int) {
        private val arrived = CountDownLatch(barrierParticipants)
        private val vkeyCount = java.util.concurrent.atomic.AtomicInteger()
        private val temporaryUrlByGuid = ConcurrentHashMap<String, String>()
        val vkeyRequests = CopyOnWriteArrayList<VkeyCapture>()
        val obtainRequests = CopyOnWriteArrayList<ObtainCapture>()
        private val songsById = ConcurrentHashMap<Long, Song>()

        fun newClient(): OkHttpClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val request = chain.request()
                val responseBody = route(request)
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("Fixture")
                    .body(responseBody.toString().toResponseBody(JSON_MEDIA_TYPE))
                    .build()
            }
            .build()

        private fun route(request: Request): JSONObject {
            if (request.method == "GET" && request.url.queryParameter("data") != null) {
                val root = JSONObject(request.url.queryParameter("data")!!)
                val keyword = root.getJSONObject("searchMusic").getJSONObject("param").getString("query")
                val song = songFor(keyword)
                songsById[song.id] = song
                return searchResponse(song)
            }
            if (request.method == "GET" && request.url.encodedPath.contains("fcg_query_lyric_new")) {
                return JSONObject().put("code", 0).put("lyric", "[00:01.00]fixture lyric")
            }
            if (request.method == "POST") {
                val requestBuffer = Buffer()
                request.body!!.writeTo(requestBuffer)
                val payload = JSONObject(requestBuffer.readUtf8())
                val call = payload.getJSONObject("request")
                return when (call.getString("method")) {
                    "Obtain" -> obtainResponse(payload, call)
                    "CgiGetTempVkey" -> temporaryVkeyResponse(call)
                    else -> throw IOException("Unexpected fixture method ${call.getString("method")}")
                }
            }
            throw IOException("Unexpected fixture request ${request.method} ${request.url.encodedPath}")
        }

        private fun obtainResponse(payload: JSONObject, call: JSONObject): JSONObject {
            val songId = call.getJSONObject("param").getJSONArray("songid").getLong(0)
            val comm = payload.getJSONObject("comm")
            obtainRequests += ObtainCapture(
                songId = songId,
                openUdid = comm.getString("OpenUDID"),
                uid = comm.getString("uid")
            )
            val data = JSONObject().put(
                "tracks",
                JSONArray().put(
                    JSONObject().put("control", JSONObject().put("ppurl", "ppurl-$songId"))
                )
            )
            return rpcResponse(data)
        }

        private fun temporaryVkeyResponse(call: JSONObject): JSONObject {
            val param = call.getJSONObject("param")
            val guid = param.getString("guid")
            val entry = param.getJSONArray("songlist").getJSONObject(0)
            val songMid = entry.getString("songMID")
            val song = songsById.values.singleOrNull { it.mid == songMid }
                ?: throw IOException("No fixture song for $songMid")
            val url = "https://cdn.example/${song.mid}.mp3"
            vkeyRequests += VkeyCapture(
                guid = guid,
                mediaId = entry.getString("mediamid"),
                songMid = songMid,
                ppurl = entry.getString("tempVkey")
            )
            temporaryUrlByGuid[guid] = url

            if (vkeyCount.incrementAndGet() <= barrierParticipants) {
                arrived.countDown()
                if (!arrived.await(5, TimeUnit.SECONDS)) {
                    throw IOException("Fixture concurrency barrier timed out")
                }
            }
            val correlatedUrl = temporaryUrlByGuid[guid]
                ?: throw IOException("No temporary URL for request GUID")
            return rpcResponse(
                JSONObject().put("data", JSONObject().put("yun", JSONObject().put("purl", correlatedUrl)))
            )
        }

        private fun searchResponse(song: Song): JSONObject {
            val item = JSONObject()
                .put("id", song.id)
                .put("mid", song.mid)
                .put("name", song.title)
                .put("singer", JSONArray().put(JSONObject().put("name", "Fixture Singer")))
                .put("file", JSONObject().put("media_mid", "media-${song.title}"))
                .put("album", JSONObject().put("pmid", "album-${song.title}"))
            return JSONObject().put(
                "code", 0
            ).put(
                "searchMusic",
                JSONObject().put(
                    "code", 0
                ).put(
                    "data",
                    JSONObject().put("body", JSONObject().put("song", JSONObject().put("list", JSONArray().put(item))))
                )
            )
        }

        private fun songFor(keyword: String): Song = when (keyword) {
            "alpha" -> Song(101L, "mid-alpha", "alpha")
            "beta" -> Song(202L, "mid-beta", "beta")
            "gamma" -> Song(303L, "mid-gamma", "gamma")
            else -> throw IOException("Unexpected fixture keyword")
        }

        private fun rpcResponse(data: JSONObject): JSONObject = JSONObject()
            .put("code", 0)
            .put("request", JSONObject().put("code", 0).put("data", data))

        private data class Song(val id: Long, val mid: String, val title: String)
    }

    private data class VkeyCapture(val guid: String, val mediaId: String, val songMid: String, val ppurl: String)
    private data class ObtainCapture(val songId: Long, val openUdid: String, val uid: String)

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
