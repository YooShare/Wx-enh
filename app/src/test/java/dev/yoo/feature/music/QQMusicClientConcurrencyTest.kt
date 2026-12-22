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
    @Test fun independentClientsKeepAccountAndResponseInputsSeparate() {
        val server = ConcurrentMusicServer(barrierParticipants = 2)
        val first = QQMusicClient(
            client = server.newClient(),
            logError = { _, error -> throw AssertionError("Unexpected fixture error", error) }
        )
        val second = QQMusicClient(
            client = server.newClient(),
            logError = { _, error -> throw AssertionError("Unexpected fixture error", error) }
        )
        val executor = Executors.newFixedThreadPool(2)
        try {
            val accountA = QQMusicAccountConfig("111111111", "111111112", "alpha-guid", "alpha-device")
            val accountB = QQMusicAccountConfig("222222221", "222222222", "beta-guid", "beta-device")
            val alphaFuture = executor.submit(Callable { first.search("alpha", accountA) })
            val betaFuture = executor.submit(Callable { second.search("beta", accountB) })
            val alpha = success(alphaFuture.get(10, TimeUnit.SECONDS))
            val beta = success(betaFuture.get(10, TimeUnit.SECONDS))

            assertEquals("https://cdn.example/mid-alpha.mp3", alpha.playUrl)
            assertEquals("https://cdn.example/mid-beta.mp3", beta.playUrl)
            val bySongMid = server.vkeyRequests.associateBy { it.songMid }
            assertEquals(setOf("mid-alpha", "mid-beta"), bySongMid.keys)
            assertEquals("alpha-guid", bySongMid.getValue("mid-alpha").guid)
            assertEquals("beta-guid", bySongMid.getValue("mid-beta").guid)
            assertEquals("ppurl-101", bySongMid.getValue("mid-alpha").ppurl)
            assertEquals("ppurl-202", bySongMid.getValue("mid-beta").ppurl)
            assertEquals(mapOf("mid-alpha" to "111111111", "mid-beta" to "222222221"), server.obtainRequests.associate { it.songMid to it.uin })
            assertEquals(mapOf("mid-alpha" to "111111112", "mid-beta" to "222222222"), server.obtainRequests.associate { it.songMid to it.uid })
            assertEquals(mapOf("mid-alpha" to "alpha-device", "mid-beta" to "beta-device"), server.obtainRequests.associate { it.songMid to it.openUdid })
            assertEquals(mapOf("mid-alpha" to "alpha-guid", "mid-beta" to "beta-guid"), server.vkeyRequests.associate { it.songMid to it.mediaId })
        } finally {
            executor.shutdownNow()
        }
    }

    @Test fun oneClientUsesPerRequestAccountConfigWithoutCrossRequestMixing() {
        val server = ConcurrentMusicServer(barrierParticipants = 2)
        val client = QQMusicClient(
            client = server.newClient(),
            logError = { _, error -> throw AssertionError("Unexpected fixture error", error) }
        )
        val executor = Executors.newFixedThreadPool(2)
        try {
            val alphaConfig = QQMusicAccountConfig("111111111", "111111112", "alpha-guid", "alpha-device")
            val betaConfig = QQMusicAccountConfig("222222221", "222222222", "beta-guid", "beta-device")
            val alphaFuture = executor.submit(Callable { client.search("alpha", alphaConfig) })
            val betaFuture = executor.submit(Callable { client.search("beta", betaConfig) })
            val alpha = success(alphaFuture.get(10, TimeUnit.SECONDS))
            val beta = success(betaFuture.get(10, TimeUnit.SECONDS))
            val gamma = success(client.search("gamma", QQMusicAccountConfig("333333331", "333333332", "gamma-guid", "gamma-device")))

            assertEquals("https://cdn.example/mid-alpha.mp3", alpha.playUrl)
            assertEquals("https://cdn.example/mid-beta.mp3", beta.playUrl)
            assertEquals("https://cdn.example/mid-gamma.mp3", gamma.playUrl)
            val guidsBySongMid = server.vkeyRequests.associate { it.songMid to it.guid }
            assertEquals(setOf("mid-alpha", "mid-beta", "mid-gamma"), guidsBySongMid.keys)
            assertEquals(mapOf("mid-alpha" to "alpha-guid", "mid-beta" to "beta-guid", "mid-gamma" to "gamma-guid"), guidsBySongMid)
            assertEquals("ppurl-101", server.vkeyRequests.single { it.songMid == "mid-alpha" }.ppurl)
            assertEquals("ppurl-202", server.vkeyRequests.single { it.songMid == "mid-beta" }.ppurl)
            assertEquals("ppurl-303", server.vkeyRequests.single { it.songMid == "mid-gamma" }.ppurl)
            assertEquals(mapOf("mid-alpha" to "alpha-guid", "mid-beta" to "beta-guid", "mid-gamma" to "gamma-guid"), server.vkeyRequests.associate { it.songMid to it.mediaId })
            assertEquals(3, server.obtainRequests.size)
            assertEquals(setOf("111111112", "222222222", "333333332"), server.obtainRequests.map { it.uid }.toSet())
            assertEquals(setOf("111111111", "222222221", "333333331"), server.obtainRequests.map { it.uin }.toSet())
            assertEquals(setOf("alpha-device", "beta-device", "gamma-device"), server.obtainRequests.map { it.openUdid }.toSet())
        } finally {
            executor.shutdownNow()
        }
    }

    private fun success(result: QQMusicSearchResult): QQMusicTrack {
        assertTrue("Expected successful fixture result, got $result", result is QQMusicSearchResult.Success)
        return (result as QQMusicSearchResult.Success).track
    }

    /**
     * Releases overlapping calls together, returning each request's local song URL.
     * This checks only local parameter/response ownership while retaining the script's fixed GUID.
     * It does not model QQ server-side GUID state or prove live service/account coexistence.
     */
    private class ConcurrentMusicServer(private val barrierParticipants: Int) {
        private val arrived = CountDownLatch(barrierParticipants)
        private val vkeyCount = java.util.concurrent.atomic.AtomicInteger()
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
            if (request.method == "POST" && request.url.host == "u6.y.qq.com" &&
                request.url.queryParameter("_webcgikey") == "DoSearchForQQMusicDesktop") {
                val buffer = Buffer()
                request.body!!.writeTo(buffer)
                val root = JSONObject(buffer.readUtf8())
                val search = root.getJSONObject("req_0")
                val keyword = search.getJSONObject("param").getString("query")
                check(search.getJSONObject("param").getInt("num_per_page") == 20)
                check(!root.getJSONObject("comm").has("uin"))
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
            val song = songsById[songId] ?: throw IOException("No fixture song for $songId")
            obtainRequests += ObtainCapture(
                songId = songId,
                openUdid = comm.getString("OpenUDID"),
                uid = comm.getString("uid"),
                uin = comm.getString("uin"),
                songMid = song.mid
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
            if (entry.getString("tempVkey") != "ppurl-${song.id}") {
                throw IOException("Local song/ppurl ownership mismatch")
            }

            if (vkeyCount.incrementAndGet() <= barrierParticipants) {
                arrived.countDown()
                if (!arrived.await(5, TimeUnit.SECONDS)) {
                    throw IOException("Fixture concurrency barrier timed out")
                }
            }
            return rpcResponse(JSONObject().put("data", JSONObject().put(guid, JSONObject().put("purl", url))))
        }

        private fun searchResponse(song: Song): JSONObject {
            val item = JSONObject()
                .put("id", song.id)
                .put("mid", song.mid)
                .put("name", song.title)
                .put("singer", JSONArray().put(JSONObject().put("name", "Fixture Singer")))
                .put("file", JSONObject().put("media_mid", "media-${song.title}"))
                .put("album", JSONObject().put("pmid", "album-${song.title}"))
            return JSONObject().put("code", 0).put(
                "req_0",
                JSONObject().put("code", 0).put(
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
    private data class ObtainCapture(val songId: Long, val openUdid: String, val uid: String, val uin: String, val songMid: String)

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
