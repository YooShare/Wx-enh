package dev.yoo.feature.music

import dev.yoo.utils.HLog
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** QQ request flow restored from Hchat-dev/Hchat-alt-entry@fed1f77e8e8c45f333a32dc62a92c453320d20bb. */
internal class QQMusicClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
    private val logError: (String, Throwable) -> Unit = { message, error -> HLog.e(message, error) }
) {
    fun search(keyword: String): QQMusicSearchResult {
        if (keyword.isBlank()) return QQMusicSearchResult.NotFound
        return try {
            val detail = searchDetail(keyword) ?: return QQMusicSearchResult.NotFound
            val mid = detail.optionalString("mid")
            if (mid.isBlank()) return QQMusicSearchResult.NotFound
            val albumMid = detail.optJSONObject("album")?.optionalString("pmid").orEmpty()
            val mediaMid = detail.optJSONObject("file")?.optionalString("media_mid").orEmpty()
            val title = detail.songTitle().ifBlank { keyword }
            val singer = detail.optJSONArray("singer")
                ?.optJSONObject(0)
                ?.optionalString("name")
                .orEmpty()
            val songId = detail.optLong("id", 0L)
            val durationSeconds = detail.optInt("interval", 0).coerceAtLeast(0)

            // Upstream order: Desktop/smartbox search -> lyric -> Obtain/temp Vkey or ordinary Vkey.
            val lyric = requestLyric(mid)
            val playUrl = requestPlayUrl(songId, mediaMid, mid)
                ?: return QQMusicSearchResult.Unavailable
            QQMusicSearchResult.Success(
                QQMusicTrack(
                    title = title,
                    singer = singer,
                    mid = mid,
                    playUrl = playUrl,
                    lyric = lyric,
                    durationSeconds = durationSeconds,
                    coverUrl = albumMid.takeIf { it.isNotBlank() }
                        ?.let { "$PIC_URL$it.jpg" }
                        .orEmpty(),
                    landingUrl = "https://y.qq.com/n/ryqq/songDetail/$mid",
                    musicVideoLandingUrl = "http://c.y.qq.com/v8/playsong.html?songmid=$mid"
                )
            )
        } catch (error: IOException) {
            logError("QQ点歌接口请求失败", error)
            QQMusicSearchResult.Unavailable
        } catch (error: JSONException) {
            logError("QQ点歌歌曲数据解析失败", error)
            QQMusicSearchResult.Unavailable
        } catch (error: IllegalArgumentException) {
            logError("QQ点歌请求参数无效", error)
            QQMusicSearchResult.Unavailable
        }
    }

    /** Desktop search remains preferred; smartbox + detail is the upstream fallback. */
    private fun searchDetail(keyword: String): JSONObject? {
        val headers = qqHeaders()
        var desktopFailure: IOException? = null
        val desktop = try {
            val payload = JSONObject().apply {
                put("comm", JSONObject().put("ct", "19").put("cv", "1882"))
                put("req", JSONObject().apply {
                    put("method", "DoSearchForQQMusicDesktop")
                    put("module", "music.search.SearchCgiService")
                    put("param", JSONObject().apply {
                        put("num_per_page", 10)
                        put("page_num", 1)
                        put("query", keyword)
                        put("search_type", 0)
                    })
                })
            }
            parseSearchSong(requestDetailUrl(payload, headers), keyword)
        } catch (error: IOException) {
            desktopFailure = error
            logError("QQ点歌 Desktop 搜索失败，尝试 smartbox", error)
            null
        } catch (error: JSONException) {
            desktopFailure = IOException("Desktop 搜索数据解析失败", error)
            logError("QQ点歌 Desktop 搜索数据解析失败，尝试 smartbox", error)
            null
        }
        if (desktop != null) return desktop
        return try {
            searchBySmartbox(keyword, headers)
        } catch (error: IOException) {
            desktopFailure?.let(error::addSuppressed)
            logError("QQ点歌 smartbox/歌曲详情回退失败", error)
            throw error
        } catch (error: JSONException) {
            desktopFailure?.let(error::addSuppressed)
            val wrapped = IOException("smartbox/歌曲详情响应解析失败", error)
            logError("QQ点歌 smartbox/歌曲详情回退失败", wrapped)
            throw wrapped
        }
    }

    private fun parseSearchSong(response: String, keyword: String): JSONObject? {
        val root = JSONObject(response)
        checkApiCode(root, "Desktop 搜索")
        val search = root.optJSONObject("req") ?: root.optJSONObject("searchMusic") ?: return null
        checkApiCode(search, "Desktop 搜索")
        val songs = search.optJSONObject("data")
            ?.optJSONObject("body")
            ?.optJSONObject("song")
            ?.optJSONArray("list")
            ?: return null
        val candidates = (0 until songs.length()).mapNotNull(songs::optJSONObject)
        val index = QQMusicSongMatcher.selectIndex(keyword, candidates.map { it.songTitle() })
        return candidates.getOrNull(index)
    }

    private fun searchBySmartbox(keyword: String, headers: Map<String, String>): JSONObject? {
        val encoded = URLEncoder.encode(keyword, Charsets.UTF_8.name())
        val response = get(
            "$SMARTBOX_URL?format=json&inCharset=utf8&outCharset=utf-8&key=$encoded",
            headers
        )
        val root = JSONObject(response)
        checkApiCode(root, "smartbox 搜索")
        val data = root.optJSONObject("data") ?: throw JSONException("smartbox 缺少 data")
        val songData = data.optJSONObject("song") ?: throw JSONException("smartbox 缺少 song")
        val songs = songData.optJSONArray("itemlist") ?: throw JSONException("smartbox 缺少 itemlist")
        val candidates = (0 until songs.length()).mapNotNull(songs::optJSONObject)
        val index = QQMusicSongMatcher.selectIndex(keyword, candidates.map { it.songTitle() })
        val mid = candidates.getOrNull(index)?.optionalString("mid").orEmpty()
        if (mid.isBlank()) return null

        val detailRequest = JSONObject().apply {
            put("comm", JSONObject().put("ct", "19").put("cv", "1882"))
            put("req", JSONObject().apply {
                put("module", "music.pf_song_detail_svr")
                put("method", "get_song_detail")
                put("param", JSONObject().put("song_mid", mid))
            })
        }
        val detailRoot = JSONObject(requestDetailUrl(detailRequest, headers))
        checkApiCode(detailRoot, "smartbox 歌曲详情")
        val detailCall = detailRoot.optJSONObject("req") ?: return null
        checkApiCode(detailCall, "smartbox 歌曲详情")
        return detailCall.optJSONObject("data")?.optJSONObject("track_info")
    }

    private fun JSONObject.songTitle(): String = sequenceOf("name", "title", "songname", "song_name")
        .map { optionalString(it).trim() }
        .firstOrNull { it.isNotEmpty() }
        .orEmpty()

    private fun requestLyric(mid: String): String = runCatching {
        val response = get("$LYRIC_URL&songmid=$mid", LYRIC_HEADERS)
        JSONObject(response).optionalString("lyric")
    }.onFailure { logError("QQ点歌歌词请求失败", it) }.getOrDefault("")

    private fun requestPlayUrl(songId: Long, mediaMid: String, songMid: String): String? {
        if (songId > 0L) {
            val ppurl = runCatching { requestPpurl(songId) }
                .onFailure { logError("QQ点歌 Obtain 请求失败，回退普通 Vkey", it) }
                .getOrDefault("")
            if (ppurl.isNotBlank()) {
                val temporary = runCatching { requestTempPlayUrl(songMid, ppurl) }
                    .onFailure { logError("QQ点歌临时 Vkey 失败，回退普通 Vkey", it) }
                    .getOrNull()
                if (!temporary.isNullOrBlank()) return temporary
            }
        }
        if (mediaMid.isBlank()) return null
        return runCatching { requestVkeyPlayUrl(mediaMid, songMid) }
            .onFailure { logError("QQ点歌普通 Vkey 请求失败", it) }
            .getOrNull()
    }

    private fun requestPpurl(songId: Long): String {
        val payload = JSONObject().apply {
            put("comm", liteComm())
            put("request", JSONObject().apply {
                put("module", "music.qqmusiclite.MtLimitFreeSvr")
                put("method", "Obtain")
                put("param", JSONObject().put("songid", JSONArray().put(songId)).put("need_ppurl", true))
            })
        }
        return readJson(postRequest(payload), "获取 PPURL") { root ->
            requestData(root, "获取 PPURL")
                .optJSONArray("tracks")
                ?.optJSONObject(0)
                ?.optJSONObject("control")
                ?.optionalString("ppurl")
                .orEmpty()
        }
    }

    private fun requestTempPlayUrl(songMid: String, ppurl: String): String? {
        val payload = JSONObject().put("request", JSONObject().apply {
            put("module", "music.vkey.GetVkey")
            put("method", "CgiGetTempVkey")
            put("param", JSONObject().apply {
                put("guid", "Yun")
                put("songlist", JSONArray().put(JSONObject().apply {
                    put("mediamid", "Yun")
                    put("tempVkey", ppurl)
                    put("songMID", songMid)
                }))
            })
        })
        val purl = readJson(postRequest(payload), "获取临时 Vkey") { root ->
            requestData(root, "获取临时 Vkey")
                .optJSONObject("data")
                ?.optJSONObject("Yun")
                ?.optionalString("purl")
                .orEmpty()
        }
        return purl.takeIf { it.toHttpUrlOrNull()?.scheme in setOf("http", "https") }
    }

    private fun requestVkeyPlayUrl(mediaMid: String, songMid: String): String? {
        val payload = JSONObject().apply {
            put("comm", liteComm())
            put("request", JSONObject().apply {
                put("module", "music.vkey.GetVkey")
                put("method", "UrlGetVkey")
                put("param", JSONObject().apply {
                    put("guid", "Yun")
                    put("songmid", JSONArray().put(songMid))
                    put("filename", JSONArray().put("M500$mediaMid.mp3"))
                })
            })
        }
        val flowUrl = readJson(postRequest(payload), "获取 Vkey") { root ->
            requestData(root, "获取 Vkey")
                .optJSONArray("midurlinfo")
                ?.optJSONObject(0)
                ?.optionalString("flowurl")
                .orEmpty()
        }
        if (flowUrl.isBlank()) return null
        val playUrl = "$STREAM_BASE_URL$flowUrl"
        return playUrl.takeIf { it.toHttpUrlOrNull()?.scheme in setOf("http", "https") }
    }

    private fun liteComm(): JSONObject = JSONObject().apply {
        put("ct", "11")
        put("cv", "22060004")
        put("tmeAppID", "ztelite")
        put("OpenUDID", "nouid")
        put("uid", "3449496653")
    }

    private fun requestData(root: JSONObject, stage: String): JSONObject {
        val request = root.optJSONObject("request") ?: throw JSONException("$stage 缺少 request")
        checkApiCode(request, stage)
        return request.optJSONObject("data") ?: throw JSONException("$stage 缺少 data")
    }

    private fun checkApiCode(root: JSONObject, stage: String) {
        if (!root.has("code")) return
        val code = root.optInt("code", Int.MIN_VALUE)
        if (code != 0) throw IOException("$stage 接口返回错误码 $code")
    }

    private fun JSONObject.optionalString(key: String): String =
        if (isNull(key)) "" else optString(key).takeUnless { it == "null" }.orEmpty()

    private fun get(url: String, headers: Map<String, String>): String {
        val builder = Request.Builder().url(url).get()
        headers.forEach { (name, value) -> builder.addHeader(name, value) }
        return execute(builder.build(), "GET")
    }

    private fun postRequest(payload: JSONObject): Request = Request.Builder()
        .url(MUSICU_URL)
        .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
        .build()

    private fun execute(request: Request, stage: String): String {
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("$stage HTTP 状态码 ${response.code}")
            val body = response.body ?: throw IOException("$stage 响应体缺失")
            if (body.contentLength() > MAX_RESPONSE_BYTES) throw IOException("$stage 响应体超限")
            val charset = body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
            body.byteStream().use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0
                while (true) {
                    val count = input.read(buffer, 0, minOf(buffer.size, MAX_RESPONSE_BYTES - total + 1))
                    if (count < 0) break
                    total += count
                    if (total > MAX_RESPONSE_BYTES) throw IOException("$stage 响应体超限")
                    output.write(buffer, 0, count)
                }
                if (total == 0) throw IOException("$stage 响应体为空")
                String(output.toByteArray(), charset)
            }
        }
    }

    private fun <T> readJson(request: Request, stage: String, read: (JSONObject) -> T): T {
        val response = execute(request, stage)
        return try {
            val root = JSONObject(response.removePrefix("\uFEFF"))
            checkApiCode(root, stage)
            read(root)
        } catch (error: JSONException) {
            throw IOException("$stage 响应 JSON 解析失败", error)
        }
    }

    private fun qqHeaders(): Map<String, String> = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Mobile Safari/537.36",
        "Referer" to "https://y.qq.com/",
        "Origin" to "https://y.qq.com",
        "Accept" to "application/json, text/plain, */*"
    )

    private fun requestDetailUrl(payload: JSONObject, headers: Map<String, String>): String {
        val encoded = URLEncoder.encode(payload.toString(), Charsets.UTF_8.name())
        return get("$MUSICU_URL?data=$encoded", headers)
    }

    companion object {
        private const val MUSICU_URL = "https://u.y.qq.com/cgi-bin/musicu.fcg"
        private const val SMARTBOX_URL = "https://c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg"
        private const val STREAM_BASE_URL = "https://sjy.stream.qqmusic.qq.com/"
        private const val PIC_URL = "https://y.gtimg.cn/music/photo_new/T002R500x500M000"
        private const val LYRIC_URL = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?format=json&nobase64=1"
        private const val MAX_RESPONSE_BYTES = 1024 * 1024
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val LYRIC_HEADERS = mapOf("User-Agent" to "Mozilla/5.0", "Referer" to "https://y.qq.com/")
    }
}

internal data class QQMusicTrack(
    val title: String,
    val singer: String,
    val mid: String,
    val playUrl: String,
    val lyric: String,
    val durationSeconds: Int,
    val coverUrl: String,
    val landingUrl: String,
    val musicVideoLandingUrl: String
)

internal sealed interface QQMusicSearchResult {
    data class Success(val track: QQMusicTrack) : QQMusicSearchResult
    data object NotFound : QQMusicSearchResult
    data object Unavailable : QQMusicSearchResult
}
