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
import java.util.concurrent.TimeUnit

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
            val mid = detail.requiredString("mid")
            // The supplied script uses Integer.parseInt(id), not a 64-bit songid.
            val songId = detail.optString("id").toIntOrNull()
                ?: throw JSONException("歌曲 id 必须为 32 位整数")
            val title = detail.optionalString("name").ifBlank { keyword }
            val singer = detail.optJSONArray("singer")
                ?.optJSONObject(0)
                ?.optionalString("name")
                .orEmpty()
            val albumMid = detail.optJSONObject("album")?.optionalString("pmid").orEmpty()
            val mediaMid = detail.optJSONObject("file")?.optionalString("media_mid").orEmpty()

            // 顺序和分支沿用用户脚本：Obtain -> 歌词 -> 临时 vkey 或普通 vkey。
            val ppurl = requestPpurl(songId)
            val lyric = requestLyric(mid)
            val playUrl = if (ppurl.isNotEmpty()) {
                requestTempPlayUrl(mid, ppurl)
            } else {
                requestVkeyPlayUrl(mediaMid, mid)
            } ?: return QQMusicSearchResult.Unavailable
            QQMusicSearchResult.Success(
                QQMusicTrack(
                    title = title,
                    singer = singer,
                    mid = mid,
                    playUrl = playUrl,
                    lyric = lyric,
                    coverUrl = albumMid.takeIf { it.isNotBlank() }
                        ?.let { "$PIC_URL$it.jpg" }
                        .orEmpty(),
                    landingUrl = "https://y.qq.com/n/ryqq/songDetail/$mid"
                )
            )
        } catch (error: IOException) {
            logError("QQ点歌接口请求失败", error)
            QQMusicSearchResult.Unavailable
        } catch (error: JSONException) {
            logError("QQ点歌歌曲数据解析失败", error)
            QQMusicSearchResult.Unavailable
        }
    }

    private fun searchDetail(keyword: String): JSONObject? {
        val payload = JSONObject().apply {
            put("comm", JSONObject().apply {
                put("ct", "19")
                put("cv", "1882")
                put("uin", "3449496653")
            })
            put("searchMusic", JSONObject().apply {
                put("method", "DoSearchForQQMusicDesktop")
                put("module", "music.search.SearchCgiService")
                put("param", JSONObject().apply {
                    put("grp", "1")
                    put("num_per_page", "1")
                    put("page_num", "1")
                    put("query", keyword)
                    put("search_type", "0")
                })
            })
        }
        // Match the supplied script's raw JSON URL construction and absent headers.
        // Request.Builder applies its normal URL canonicalization; do not form-encode again.
        return readJson(getRequest("$MUSICU_URL?data=$payload", emptyMap()), "搜索") { root ->
            // searchMusic 是脚本键；req 是旧客户端使用的响应键。
            val search = root.optJSONObject("searchMusic") ?: root.optJSONObject("req")
                ?: throw JSONException("缺少 searchMusic/req 搜索响应")
            checkApiCode(search, "搜索")
            val songs = search.getJSONObject("data")
                .getJSONObject("body")
                .getJSONObject("song")
                .getJSONArray("list")
            if (songs.length() == 0) null else songs.getJSONObject(0)
        }
    }

    private fun requestPpurl(songId: Int): String {
        val payload = JSONObject().apply {
            put("comm", liteComm())
            put("request", JSONObject().apply {
                put("module", "music.qqmusiclite.MtLimitFreeSvr")
                put("method", "Obtain")
                put("param", JSONObject().apply {
                    put("songid", JSONArray().put(songId))
                    put("need_ppurl", true)
                })
            })
        }
        return readJson(postRequest(payload), "获取 PPURL") { root ->
            val tracks = requestData(root, "获取 PPURL").getJSONArray("tracks")
            if (tracks.length() == 0) {
                ""
            } else {
                tracks.getJSONObject(0).getJSONObject("control").optionalString("ppurl")
            }
        }
    }

    private fun requestLyric(mid: String): String {
        return readJson(getRequest("$LYRIC_URL&songmid=$mid", LYRIC_HEADERS), "获取歌词") { root ->
            root.optionalString("lyric")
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
                .getJSONObject("data")
                .getJSONObject("Yun")
                .optionalString("purl")
        }
        // 临时 purl 已经是播放地址；保留其 HTTP/HTTPS 协议和签名参数。
        return purl.takeIf { it.toHttpUrlOrNull() != null }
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
            val urls = requestData(root, "获取 Vkey").getJSONArray("midurlinfo")
            if (urls.length() == 0) "" else urls.getJSONObject(0).optionalString("flowurl")
        }
        if (flowUrl.isEmpty()) return null
        // The supplied QQ branch always prefixes flowurl; preserve that construction.
        val playUrl = "$STREAM_BASE_URL$flowUrl"
        return playUrl.takeIf { it.toHttpUrlOrNull() != null }
    }

    private fun liteComm(): JSONObject = JSONObject().apply {
        put("ct", "11")
        put("cv", "22060004")
        put("tmeAppID", "ztelite")
        put("OpenUDID", "nouid")
        put("uid", "3449496653")
    }

    private fun requestData(root: JSONObject, stage: String): JSONObject {
        val request = root.getJSONObject("request")
        checkApiCode(request, stage)
        return request.getJSONObject("data")
    }

    private fun checkApiCode(root: JSONObject, stage: String) {
        if (root.has("code")) {
            val code = root.getInt("code")
            if (code != 0) throw IOException("$stage 接口返回错误码 $code")
        }
    }

    private fun JSONObject.optionalString(key: String): String =
        if (isNull(key)) "" else getString(key)

    private fun JSONObject.requiredString(key: String): String =
        getString(key).takeIf { it.isNotBlank() && !isNull(key) }
            ?: throw JSONException("缺少非空字段 $key")

    private fun getRequest(url: String, headers: Map<String, String>): Request {
        val builder = Request.Builder().url(url).get()
        headers.forEach { (name, value) -> builder.addHeader(name, value) }
        return builder.build()
    }

    private fun postRequest(payload: JSONObject): Request = Request.Builder()
        .url(MUSICU_URL)
        .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
        .build()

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

    private fun execute(request: Request, stage: String): String {
        return client.newCall(request).execute().use { response ->
            if (response.code != 200) throw IOException("$stage HTTP 状态码 ${response.code}")
            val body = response.body ?: throw IOException("$stage 响应体缺失")
            if (body.contentLength() > MAX_RESPONSE_BYTES) {
                throw IOException("$stage 响应体超过 $MAX_RESPONSE_BYTES 字节")
            }
            val charset = body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
            body.byteStream().use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0
                while (true) {
                    // 未声明长度或压缩传输也最多读取上限加一个检测字节。
                    val count = input.read(buffer, 0, minOf(buffer.size, MAX_RESPONSE_BYTES - total + 1))
                    if (count < 0) break
                    total += count
                    if (total > MAX_RESPONSE_BYTES) {
                        throw IOException("$stage 响应体超过 $MAX_RESPONSE_BYTES 字节")
                    }
                    output.write(buffer, 0, count)
                }
                if (total == 0) throw IOException("$stage 响应体为空")
                String(output.toByteArray(), charset)
            }
        }
    }

    companion object {
        // Request constants and headers below match the supplied QQ script branch.
        private const val STREAM_BASE_URL = "http://sjy.stream.qqmusic.qq.com/"
        private const val MUSICU_URL = "http://u.y.qq.com/cgi-bin/musicu.fcg"
        private const val PIC_URL = "http://y.gtimg.cn/music/photo_new/T002R500x500M000"
        private const val LYRIC_URL =
            "http://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?format=json&nobase64=1"
        private const val MAX_RESPONSE_BYTES = 1024 * 1024
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()
        private val LYRIC_HEADERS = hashMapOf(
            "user-agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/92.0.4515.105 Safari/537.36",
            "referer" to "https://y.qq.com/"
        )
    }
}

internal data class QQMusicTrack(
    val title: String,
    val singer: String,
    val mid: String,
    val playUrl: String,
    val lyric: String,
    val coverUrl: String,
    val landingUrl: String
)

internal sealed interface QQMusicSearchResult {
    data class Success(val track: QQMusicTrack) : QQMusicSearchResult
    data object NotFound : QQMusicSearchResult
    data object Unavailable : QQMusicSearchResult
}
