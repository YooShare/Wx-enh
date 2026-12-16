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
import java.util.concurrent.atomic.AtomicLong

/** QQ Music request shapes follow the workspace's complete request-structure document. */
internal class QQMusicClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
    private val logError: (String, Throwable) -> Unit = { message, error -> HLog.e(message, error) }
) {
    /** Fetches up to [listLength] Desktop search results and resolves the first result for legacy callers. */
    fun search(
        keyword: String,
        account: QQMusicAccountConfig = QQMusicAccountConfig.DEFAULT,
        listLength: Int = DEFAULT_LIST_LENGTH
    ): QQMusicSearchResult {
        return when (val candidates = searchCandidates(keyword, account, listLength)) {
            is QQMusicSearchResult.Success -> resolveTrack(candidates.track, account)
                .let { resolved ->
                    if (resolved is QQMusicSearchResult.Success) resolved.copy(candidates = candidates.candidates)
                    else resolved
                }
            QQMusicSearchResult.NotFound -> QQMusicSearchResult.NotFound
            QQMusicSearchResult.Unavailable -> QQMusicSearchResult.Unavailable
        }
    }

    /** Desktop endpoint only. There is deliberately no smartbox or song-detail fallback. */
    fun searchCandidates(
        keyword: String,
        account: QQMusicAccountConfig,
        listLength: Int
    ): QQMusicSearchResult {
        if (keyword.isBlank()) return QQMusicSearchResult.NotFound
        val normalizedAccount = account.normalized()
        if (!normalizedAccount.isValidForSearch()) {
            logError("QQ点歌账号参数无效", IOException("UIN 必须为数字；账号标识字符过长或格式无效"))
            return QQMusicSearchResult.Unavailable
        }
        val limit = listLength.coerceIn(MIN_LIST_LENGTH, MAX_LIST_LENGTH)
        return try {
            val payload = JSONObject().apply {
                put("comm", JSONObject().apply {
                    put("ct", SEARCH_CT)
                    put("cv", SEARCH_CV)
                    put("uin", normalizedAccount.uin)
                })
                put("searchMusic", JSONObject().apply {
                    put("method", "DoSearchForQQMusicDesktop")
                    put("module", "music.search.SearchCgiService")
                    put("param", JSONObject().apply {
                        put("grp", 1)
                        put("num_per_page", limit)
                        put("page_num", 1)
                        put("query", keyword)
                        put("search_type", 0)
                    })
                })
            }
            val encoded = java.net.URLEncoder.encode(payload.toString(), Charsets.UTF_8.name())
            val response = get("$MUSICU_SEARCH_URL?data=$encoded", qqHeaders(), "QQ 点歌搜索")
            val root = JSONObject(response.removePrefix("\uFEFF"))
            val search = root.optJSONObject("searchMusic")
                ?: throw JSONException("搜索响应缺少 searchMusic")
            checkApiCode(search, "QQ 点歌搜索")
            val list = search.optJSONObject("data")
                ?.optJSONObject("body")
                ?.optJSONObject("song")
                ?.optJSONArray("list")
                ?: return QQMusicSearchResult.NotFound
            val candidates = (0 until minOf(list.length(), limit))
                .mapNotNull { index -> list.optJSONObject(index)?.toCandidate() }
                .filter { it.songId > 0L && it.mid.isNotBlank() && it.mediaMid.isNotBlank() }
            val first = candidates.firstOrNull() ?: return QQMusicSearchResult.NotFound
            QQMusicSearchResult.Success(first, candidates)
        } catch (error: IOException) {
            logError("QQ点歌搜索请求失败", sanitizedError(error))
            QQMusicSearchResult.Unavailable
        } catch (error: JSONException) {
            logError("QQ点歌搜索响应解析失败", sanitizedError(error))
            QQMusicSearchResult.Unavailable
        } catch (error: IllegalArgumentException) {
            logError("QQ点歌搜索参数无效", sanitizedError(error))
            QQMusicSearchResult.Unavailable
        }
    }

    /** Resolve a user-selected Desktop search result through Obtain and the documented Vkey branch. */
    fun resolveTrack(
        candidate: QQMusicTrack,
        account: QQMusicAccountConfig
    ): QQMusicSearchResult {
        return try {
            val normalizedAccount = account.normalized()
            if (!normalizedAccount.isValidForSearch()) {
                throw IOException("QQ 音乐账号参数格式无效")
            }
            if (candidate.songId <= 0L || candidate.mid.isBlank() || candidate.mediaMid.isBlank()) {
                throw IOException("搜索结果缺少可用歌曲标识")
            }
            val playUrl = requestPlayUrl(candidate, normalizedAccount)
                ?: return QQMusicSearchResult.Unavailable
            val lyric = requestLyric(candidate.mid)
            QQMusicSearchResult.Success(candidate.copy(playUrl = playUrl, lyric = lyric))
        } catch (error: IOException) {
            logError("QQ点歌取址请求失败", sanitizedError(error))
            QQMusicSearchResult.Unavailable
        } catch (error: JSONException) {
            logError("QQ点歌取址响应解析失败", sanitizedError(error))
            QQMusicSearchResult.Unavailable
        } catch (error: IllegalArgumentException) {
            logError("QQ点歌取址参数无效", sanitizedError(error))
            QQMusicSearchResult.Unavailable
        }
    }

    /** Read-only Zhongxing account status. Never submits a reward/claim request. */
    fun queryZteAccountStatus(account: QQMusicAccountConfig): QQMusicAccountStatus {
        val normalized = account.normalized()
        if (normalized.uin.isBlank() || !normalized.uin.all(Char::isDigit)) {
            throw IOException("请先在账号设置中填写本人 QQ 号（uin）")
        }
        if (!normalized.isValidForStatus()) {
            throw IOException("账号参数格式无效")
        }
        val statusData = queryStatusMethod(
            method = "QueryHandselVipInfo",
            param = JSONObject().put("music_id", "").put("client_request_time", System.currentTimeMillis()),
            account = normalized.copy(uid = normalized.uid.ifBlank { normalized.uin })
        )
        val remainData = runCatching {
            queryStatusMethod(
                method = "QueryHandselRemainTime",
                param = JSONObject().put("client_request_time", System.currentTimeMillis()),
                account = normalized.copy(uid = normalized.uid.ifBlank { normalized.uin })
            )
        }.onFailure { logError("QQ音乐只读账号状态补充查询失败", sanitizedError(it)) }.getOrNull()
        val merged = JSONObject(statusData.toString())
        remainData?.let { extra ->
            val keys = extra.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (!merged.has(key) || merged.isNull(key)) merged.put(key, extra.opt(key))
            }
        }
        return QQMusicAccountStatus(
            uin = normalized.uin,
            uid = normalized.uid.ifBlank { normalized.uin },
            remainSeconds = merged.optionalLong("vip_remain_time"),
            statusCode = merged.optionalLong("show_status")?.toInt(),
            expireEpochSeconds = merged.optionalLong("vip_end_time"),
            alreadyClaimed = merged.optionalLong("already_handsel_count")?.toInt(),
            claimLimit = merged.optionalLong("max_handsel_count")?.toInt(),
            videoRewardSeconds = merged.optionalLong("video_reward_time"),
            signRewardSeconds = merged.optionalLong("sign_reward_time"),
            canAudition = merged.optionalBoolean("can_auditioned"),
            queriedAtMillis = System.currentTimeMillis(),
            supplementalQuerySucceeded = remainData != null
        )
    }

    private fun queryStatusMethod(method: String, param: JSONObject, account: QQMusicAccountConfig): JSONObject {
        val callback = "__wxenh_dexsql_status_${statusCallbackCounter.incrementAndGet()}"
        val payload = JSONObject().put("comm", account.statusComm()).put(
            "request", JSONObject()
                .put("module", STATUS_MODULE)
                .put("method", method)
                .put("param", param)
        )
        val url = "https://$MUSICU_HOST/$MUSICU_PATH".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("callback", callback)
            ?.addQueryParameter("data", payload.toString())
            ?.build() ?: throw IOException("只读状态查询地址无效")
        val response = get(url.toString(), STATUS_HEADERS, "QQ音乐只读账号状态查询")
        val json = unwrapJsonp(response, callback)
        val request = json.optJSONObject("request") ?: throw JSONException("只读状态响应缺少 request")
        checkApiCode(request, "QQ音乐只读账号状态查询")
        return request.optJSONObject("data") ?: throw JSONException("只读状态响应缺少 data")
    }

    private fun unwrapJsonp(response: String, callback: String): JSONObject {
        val text = response.removePrefix("\uFEFF").trim()
        val prefix = "$callback("
        if (!text.startsWith(prefix)) throw JSONException("只读状态响应 JSONP callback 不匹配")
        val end = text.lastIndexOf(')')
        if (end <= prefix.length || text.substring(end + 1).trim().let { it.isNotEmpty() && it != ";" }) {
            throw JSONException("只读状态响应 JSONP 格式无效")
        }
        return JSONObject(text.substring(prefix.length, end).trim())
    }

    private fun JSONObject.toCandidate(): QQMusicTrack {
        val artists = optJSONArray("singer")
        val singer = artists?.optJSONObject(0)?.optionalString("name")
            ?.ifBlank { optionalString("singer") }
            .orEmpty()
        val album = optJSONObject("album")
        val pmid = album?.optionalString("pmid").orEmpty()
        val file = optJSONObject("file")
        val mid = optionalString("mid")
        return QQMusicTrack(
            title = optionalString("name").ifBlank { optionalString("title") }.ifBlank { "未知歌曲" },
            singer = singer.ifBlank { "未知歌手" },
            mid = mid,
            playUrl = "",
            lyric = "",
            durationSeconds = optInt("interval", 0).coerceAtLeast(0),
            coverUrl = pmid.takeIf(String::isNotBlank)?.let { "$PIC_URL$it.jpg" }.orEmpty(),
            landingUrl = "$SONG_LANDING_URL$mid",
            musicVideoLandingUrl = "$MUSIC_VIDEO_LANDING_URL${java.net.URLEncoder.encode(mid, Charsets.UTF_8.name())}",
            songId = optionalLong("id") ?: 0L,
            mediaMid = file?.optionalString("media_mid").orEmpty()
        )
    }

    private fun requestLyric(mid: String): String = runCatching {
        val url = "https://$LYRIC_HOST/$LYRIC_PATH".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("format", "json")
            ?.addQueryParameter("nobase64", "1")
            ?.addQueryParameter("songmid", mid)
            ?.build() ?: throw IOException("QQ 歌词 URL 无效")
        val response = get(url.toString(), qqHeaders(), "QQ点歌歌词请求")
        JSONObject(response.removePrefix("\uFEFF")).optionalString("lyric")
    }.onFailure { logError("QQ点歌歌词请求失败", sanitizedError(it)) }.getOrDefault("")

    private fun requestPlayUrl(candidate: QQMusicTrack, account: QQMusicAccountConfig): String? {
        val ppurl = requestPpurl(candidate.songId, account)
        return if (ppurl.isNotEmpty()) {
            // The reference contract branches on the server's ppurl value; a failed temp request is not reinterpreted as an empty ppurl.
            requestTempPlayUrl(candidate.mid, ppurl, account)
        } else {
            requestVkeyPlayUrl(candidate.mediaMid, candidate.mid, account)
        }
    }

    private fun requestPpurl(songId: Long, account: QQMusicAccountConfig): String {
        val payload = JSONObject().put("comm", account.liteComm()).put(
            "request", JSONObject()
                .put("module", "music.qqmusiclite.MtLimitFreeSvr")
                .put("method", "Obtain")
                .put("param", JSONObject().put("songid", JSONArray().put(songId)).put("need_ppurl", true))
        )
        return readJson(postRequest(payload), "获取 PPURL") { root ->
            requestData(root, "获取 PPURL")
                .optJSONArray("tracks")
                ?.optJSONObject(0)
                ?.optJSONObject("control")
                ?.optionalString("ppurl")
                .orEmpty()
        }
    }

    private fun requestTempPlayUrl(songMid: String, ppurl: String, account: QQMusicAccountConfig): String? {
        val config = account.normalized()
        val payload = JSONObject().put("comm", config.liteComm()).put(
            "request", JSONObject()
                .put("module", "music.vkey.GetVkey")
                .put("method", "CgiGetTempVkey")
                .put("param", JSONObject().apply {
                    put("guid", config.guid)
                    put("songlist", JSONArray().put(JSONObject().apply {
                        put("mediamid", config.guid)
                        put("tempVkey", ppurl)
                        put("songMID", songMid)
                    }))
                })
        )
        val purl = readJson(postRequest(payload), "获取临时 Vkey") { root ->
            requestData(root, "获取临时 Vkey")
                .optJSONObject("data")
                ?.optJSONObject(config.guid)
                ?.optionalString("purl")
                .orEmpty()
        }
        return validHttpUrl(purl)
    }

    private fun requestVkeyPlayUrl(mediaMid: String, songMid: String, account: QQMusicAccountConfig): String? {
        if (mediaMid.isBlank() || songMid.isBlank()) return null
        val config = account.normalized()
        val payload = JSONObject().put("comm", config.liteComm()).put(
            "request", JSONObject()
                .put("module", "music.vkey.GetVkey")
                .put("method", "UrlGetVkey")
                .put("param", JSONObject().apply {
                    put("guid", config.guid)
                    put("songmid", JSONArray().put(songMid))
                    put("filename", JSONArray().put("M500$mediaMid.mp3"))
                })
        )
        val flowUrl = readJson(postRequest(payload), "获取 Vkey") { root ->
            requestData(root, "获取 Vkey")
                .optJSONArray("midurlinfo")
                ?.optJSONObject(0)
                ?.optionalString("flowurl")
                .orEmpty()
        }
        if (flowUrl.isBlank()) return null
        // Match the supplied request-structure document exactly.
        return validHttpUrl("$NORMAL_STREAM_BASE_URL$flowUrl")
    }

    private fun QQMusicAccountConfig.liteComm(): JSONObject = JSONObject().apply {
        put("ct", LITE_CT)
        put("cv", LITE_CV)
        put("tmeAppID", ZTE_TME_APP_ID)
        put("OpenUDID", openUdid)
        put("uid", uid.ifBlank { uin })
        put("uin", uin)
    }

    /** The provided HTML status flow intentionally omits OpenUDID. */
    private fun QQMusicAccountConfig.statusComm(): JSONObject = JSONObject().apply {
        put("ct", LITE_CT)
        put("cv", LITE_CV)
        put("tmeAppID", ZTE_TME_APP_ID)
        put("uid", uid.ifBlank { uin })
        put("uin", uin)
    }

    private fun QQMusicAccountConfig.isValidForSearch(): Boolean =
        uin.isNotBlank() && uin.all(Char::isDigit) &&
            (uid.isBlank() || uid.all(Char::isDigit)) &&
            guid.length <= MAX_ACCOUNT_FIELD_LENGTH && guid.all(::isAccountIdentifierCharacter) &&
            openUdid.length <= MAX_ACCOUNT_FIELD_LENGTH && openUdid.all(::isAccountIdentifierCharacter)

    private fun QQMusicAccountConfig.isValidForStatus(): Boolean =
        (uid.isBlank() || uid.all(Char::isDigit)) &&
            guid.length <= MAX_ACCOUNT_FIELD_LENGTH && guid.all(::isAccountIdentifierCharacter) &&
            openUdid.length <= MAX_ACCOUNT_FIELD_LENGTH && openUdid.all(::isAccountIdentifierCharacter)

    private fun isAccountIdentifierCharacter(char: Char): Boolean = char.isLetterOrDigit() || char == '_' || char == '-'

    private fun requestData(root: JSONObject, stage: String): JSONObject {
        val request = root.optJSONObject("request") ?: throw JSONException("$stage 响应缺少 request")
        checkApiCode(request, stage)
        return request.optJSONObject("data") ?: throw JSONException("$stage 响应数据缺失")
    }

    private fun checkApiCode(root: JSONObject, stage: String) {
        if (!root.has("code")) return
        val code = root.optInt("code", Int.MIN_VALUE)
        if (code != 0) throw IOException("$stage 接口返回错误码 $code")
    }

    /** Never write request URLs, UIN/UID, query text, temporary keys or audio URLs to logs. */
    private fun sanitizedError(error: Throwable): IOException =
        IOException(error.javaClass.simpleName.ifBlank { "RequestError" })

    private fun validHttpUrl(value: String): String? = value.takeIf {
        it.toHttpUrlOrNull()?.scheme in setOf("http", "https")
    }

    private fun JSONObject.optionalString(key: String): String =
        if (isNull(key)) "" else optString(key).takeUnless { it == "null" }.orEmpty()

    private fun JSONObject.optionalLong(key: String): Long? = when {
        !has(key) || isNull(key) -> null
        else -> optLong(key, Long.MIN_VALUE).takeUnless { it == Long.MIN_VALUE }
    }

    private fun JSONObject.optionalBoolean(key: String): Boolean? = when {
        !has(key) || isNull(key) -> null
        else -> optBoolean(key)
    }

    private fun get(url: String, headers: Map<String, String>, stage: String): String {
        val builder = Request.Builder().url(url).get()
        headers.forEach { (name, value) -> builder.header(name, value) }
        return execute(builder.build(), stage)
    }

    private fun postRequest(payload: JSONObject): Request = Request.Builder()
        .url(MUSICU_POST_URL)
        .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
        .header("Content-Type", "application/json")
        .header("Referer", PLAYBACK_REFERER)
        .header("User-Agent", CHROME_92_UA)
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
        "User-Agent" to SEARCH_ANDROID_UA,
        "Referer" to SEARCH_REFERER,
        "Origin" to SEARCH_ORIGIN,
        "Accept" to SEARCH_ACCEPT
    )

    private fun JSONObject.songTitle(): String = sequenceOf("name", "title", "songname", "song_name")
        .map { optionalString(it).trim() }
        .firstOrNull { it.isNotEmpty() }
        .orEmpty()

    companion object {
        private const val MUSICU_HOST = "u.y.qq.com"
        private const val MUSICU_PATH = "cgi-bin/musicu.fcg"
        private const val MUSICU_SEARCH_URL = "http://u.y.qq.com/cgi-bin/musicu.fcg"
        private const val MUSICU_POST_URL = "https://u.y.qq.com/cgi-bin/musicu.fcg"
        private const val STATUS_MODULE = "music.qqmusiclite.MtHandselVipSvr"
        private const val NORMAL_STREAM_BASE_URL = "http://aqqmusic.tc.qq.com/"
        private const val PIC_URL = "https://y.gtimg.cn/music/photo_new/T002R500x500M000"
        private const val SONG_LANDING_URL = "https://y.qq.com/n/ryqq/songDetail/"
        private const val MUSIC_VIDEO_LANDING_URL = "http://c.y.qq.com/v8/playsong.html?songmid="
        private const val LYRIC_HOST = "c.y.qq.com"
        private const val LYRIC_PATH = "lyric/fcgi-bin/fcg_query_lyric_new.fcg"
        private const val SEARCH_CT = "19"
        private const val SEARCH_CV = "1882"
        private const val LITE_CT = "11"
        private const val LITE_CV = "22060004"
        private const val ZTE_TME_APP_ID = "ztelite"
        private const val MAX_RESPONSE_BYTES = 1024 * 1024
        private const val MIN_LIST_LENGTH = 1
        private const val MAX_LIST_LENGTH = 50
        private const val DEFAULT_LIST_LENGTH = 10
        private const val MAX_ACCOUNT_FIELD_LENGTH = 64
        private const val SEARCH_ANDROID_UA = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Mobile Safari/537.36"
        private const val SEARCH_REFERER = "https://y.qq.com/"
        private const val SEARCH_ORIGIN = "https://y.qq.com"
        private const val SEARCH_ACCEPT = "application/json, text/plain, */*"
        private const val PLAYBACK_REFERER = "http://aqqmusic.tc.qq.com/"
        private const val CHROME_92_UA = "Mozilla/5.0 Chrome/92.0.4515.105 Safari/537.36"
        private const val STATUS_USER_AGENT = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Mobile Safari/537.36"
        private val statusCallbackCounter = AtomicLong()
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()
        private val STATUS_HEADERS = mapOf(
            "User-Agent" to STATUS_USER_AGENT,
            "Referer" to SEARCH_REFERER,
            "Origin" to SEARCH_ORIGIN,
            "Accept" to SEARCH_ACCEPT
        )
    }
}

internal data class QQMusicAccountConfig(
    val uin: String,
    val uid: String,
    val guid: String,
    val openUdid: String
) {
    fun normalized(): QQMusicAccountConfig = copy(
        uin = uin.trim(),
        uid = uid.trim(),
        guid = guid.trim(),
        openUdid = openUdid.trim()
    )

    companion object {
        val DEFAULT = QQMusicAccountConfig(
            uin = "3316236155",
            uid = "3316236155",
            guid = "leaf",
            openUdid = "160036"
        )
    }
}

internal data class QQMusicAccountStatus(
    val uin: String,
    val uid: String,
    val remainSeconds: Long?,
    val statusCode: Int?,
    val expireEpochSeconds: Long?,
    val alreadyClaimed: Int?,
    val claimLimit: Int?,
    val videoRewardSeconds: Long?,
    val signRewardSeconds: Long?,
    val canAudition: Boolean?,
    val queriedAtMillis: Long,
    val supplementalQuerySucceeded: Boolean
)

internal data class QQMusicTrack(
    val title: String,
    val singer: String,
    val mid: String,
    val playUrl: String,
    val lyric: String,
    val durationSeconds: Int,
    val coverUrl: String,
    val landingUrl: String,
    val musicVideoLandingUrl: String,
    val songId: Long = 0L,
    val mediaMid: String = ""
)

internal sealed interface QQMusicSearchResult {
    data class Success(
        val track: QQMusicTrack,
        val candidates: List<QQMusicTrack> = listOf(track)
    ) : QQMusicSearchResult
    data object NotFound : QQMusicSearchResult
    data object Unavailable : QQMusicSearchResult
}
