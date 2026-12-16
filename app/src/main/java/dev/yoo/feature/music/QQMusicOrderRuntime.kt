package dev.yoo.feature.music


import dev.yoo.hooks.items.musicorder.QQMusicOrderSettings
import android.content.Context
import android.media.MediaMetadataRetriever
import dev.yoo.hooks.api.core.WeChatApis
import dev.yoo.hooks.api.message.WeChatMessageChangeApi
import dev.yoo.hooks.items.script.ScriptSendButtonHook
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

internal class QQMusicOrderRuntime(
    context: Context,
    private val logError: (String, Throwable?) -> Unit,
    private val searchMusic: ((String) -> QQMusicSearchResult)? = null,
    private val searchCandidates: ((String, QQMusicAccountConfig, Int) -> QQMusicSearchResult)? = null,
    private val resolveMusic: ((QQMusicTrack, QQMusicAccountConfig) -> QQMusicSearchResult)? = null,
    private val commandGate: QQMusicCommandGate = QQMusicCommandGate(),
    private val thumbnailLoader: ((String) -> ByteArray?)? = null
) {
    private val hostContext = context.applicationContext ?: context
    private val settings = QQMusicOrderSettings(context)
    private val musicClient = QQMusicClient(logError = { message, error -> logError(message, error) })
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "Yoo-Music").apply { isDaemon = true }
    }
    private val destroyed = AtomicBoolean(false)
    private val nextIdentityWarningAt = AtomicLong(0L)
    private val selectionLock = Any()
    private val selectionCache = LinkedHashMap<SelectionKey, PendingSelection>()

    fun install(track: (Any) -> Unit) {
        WeChatApis.message().changes()?.let { changes ->
            runCatching { changes.install() }
                .onFailure { logError("QQ点歌数据库监听安装失败", it) }
            changes.subscribe(::onMessageChanged)?.let(track)
        }
        track(ScriptSendButtonHook.registerHandler(QQMusicOrderFeature.ID, ::onSendButton))
    }

    fun destroy() {
        if (!destroyed.compareAndSet(false, true)) return
        synchronized(selectionLock) { selectionCache.clear() }
        executor.shutdownNow()
    }

    private fun onSendButton(text: String): Boolean {
        if (isCancelled() || !settings.isEnabled()) return false
        val talker = WeChatApis.interaction().chatPage()?.currentTalker().orEmpty()
        if (talker.isBlank()) return false
        when (text.trim()) {
            ENABLE_CURRENT_CHAT_COMMAND -> {
                setCurrentChatAllowed(talker, true)
                return true
            }
            DISABLE_CURRENT_CHAT_COMMAND -> {
                setCurrentChatAllowed(talker, false)
                return true
            }
        }
        val selfWxId = WeChatApis.contact().account()?.selfWxId().orEmpty().trim()
        if (!settings.interceptOwnCommand()) return false
        val command = parseCommand(text, talker, selfWxId) ?: return false
        if (selfWxId.isBlank()) {
            logIdentityFailure("当前账号身份不可用，已放行输入框原始发送")
            return false
        }
        submit(talker, 0L, selfWxId, command)
        return true
    }

    private fun setCurrentChatAllowed(talker: String, allowed: Boolean) {
        val next = settings.allowedTalkers().toMutableSet().apply {
            if (allowed) add(talker) else remove(talker)
        }
        settings.saveAllowedTalkers(next)
        val content = if (allowed) {
            "该聊天点歌开关已开启，其他人可以点歌了"
        } else {
            "该聊天点歌开关已关闭，只有你能点歌了"
        }
        WeChatApis.message().local()?.insertSystemMessage(talker, content, System.currentTimeMillis())
    }

    private fun onMessageChanged(change: WeChatMessageChangeApi.MessageChange) {
        if (destroyed.get() || !change.isInsert) return
        val message = change.message ?: return
        if (!settings.isEnabled() || !message.isText()) return
        if (message.isSystem()) return
        val createTime = message.createTime
        if (createTime > 0L && System.currentTimeMillis() - normalizeTime(createTime) >= MESSAGE_MAX_AGE_MS) return
        val talker = message.talker.trim()
        if (talker.isBlank()) return
        val outgoing = message.isOutgoing()
        if (!outgoing && !settings.allowedTalkers().contains(talker)) return

        val account = WeChatApis.contact().account()?.selfWxId().orEmpty().trim()
        if (account.isBlank()) {
            logIdentityFailure("当前账号身份不可用")
            return
        }
        val sender = if (outgoing) account else message.getSendTalker().trim()
        if (sender.isBlank() || (message.isGroupChat() && !outgoing && sender == talker)) {
            logIdentityFailure("消息发送者身份不可用")
            return
        }

        val content = normalizeContent(message.content, message.isGroupChat(), sender, outgoing)
            ?: return
        val command = parseCommand(content, talker, sender) ?: return
        if (message.msgSvrId <= 0L && message.msgId <= 0L) {
            logIdentityFailure("消息缺少稳定 ID")
            return
        }
        if (!commandGate.claim(account, talker, outgoing, message.msgSvrId, message.msgId)) return
        submit(talker, message.msgId, sender, command)
    }

    private fun submit(talker: String, msgId: Long, sender: String, command: MusicCommand) {
        if (isCancelled()) return
        try {
            executor.execute {
                if (isCancelled()) return@execute
                runCatching {
                    process(talker, msgId, sender, command)
                }.onFailure {
                    if (isCancelled()) return@onFailure
                    logError("QQ点歌处理异常", it)
                    sendReply(talker, msgId, "处理失败")
                }
            }
        } catch (_: RejectedExecutionException) {
            // A teardown racing a callback must not turn cancellation into a reply.
            if (!destroyed.get()) logIdentityFailure("点歌任务队列不可用，已跳过")
        }
    }

    private fun process(talker: String, msgId: Long, sender: String, command: MusicCommand) {
        if (isCancelled()) return
        val accountId = WeChatApis.contact().account()?.selfWxId().orEmpty().trim()
        if (accountId.isBlank()) {
            logIdentityFailure("当前账号身份不可用")
            return
        }
        val selectionIndex = command.selectionIndex
        if (selectionIndex != null) {
            processSelection(talker, msgId, sender, accountId, selectionIndex)
            return
        }
        processSearch(talker, msgId, sender, accountId, command)
    }

    private fun processSearch(talker: String, msgId: Long, sender: String, accountId: String, command: MusicCommand) {
        val keyword = command.keyword ?: return
        val accountConfig = settings.accountConfig()
        val result = searchMusic?.invoke(keyword)
            ?: searchCandidates?.invoke(keyword, accountConfig, settings.searchListLength())
            ?: musicClient.searchCandidates(keyword, accountConfig, settings.searchListLength())
        if (isCancelled()) return
        val candidates = when (result) {
            is QQMusicSearchResult.Success -> result.candidates
                .ifEmpty { listOf(result.track) }
                .map { candidate ->
                    if (candidate.playUrl.isNotBlank()) candidate
                    else candidate.copy(
                        landingUrl = candidate.mid.takeIf(String::isNotBlank)
                            ?.let { "https://y.qq.com/n/ryqq/songDetail/$it" }
                            .orEmpty(),
                        musicVideoLandingUrl = candidate.mid.takeIf(String::isNotBlank)
                            ?.let { "http://c.y.qq.com/v8/playsong.html?songmid=$it" }
                            .orEmpty()
                    )
                }
            QQMusicSearchResult.NotFound -> {
                sendReply(talker, msgId, "未搜到")
                return
            }
            QQMusicSearchResult.Unavailable -> {
                sendReply(talker, msgId, "获取失败，可能是版权限制或数字专辑")
                return
            }
        }.take(settings.searchListLength())
        if (candidates.isEmpty()) {
            sendReply(talker, msgId, "未找到可用歌曲")
            return
        }
        if (settings.listSelectionMode()) {
            val key = SelectionKey(accountId, talker, sender)
            val pending = PendingSelection(accountConfig, candidates, System.currentTimeMillis() + SELECTION_TTL_MS)
            if (!putSelection(key, pending) || isCancelled()) return
            val listText = buildSelectionList(candidates)
            if (isCancelled()) return
            val sent = if (settings.xmlListMode()) {
                WeChatApis.message().sender()?.sendXml(talker, buildSelectionXml(listText)) == true
            } else {
                WeChatApis.message().sender()?.sendText(talker, listText) == true
            }
            if (!sent && !isCancelled()) sendReply(talker, msgId, "选歌列表发送失败")
            return
        }
        val selected = candidates.first()
        val resolved = resolveSelectedTrack(selected, accountConfig, alreadyResolved = selected.playUrl.isNotBlank())
        if (resolved == null) {
            if (!isCancelled()) sendReply(talker, msgId, "获取失败，可能是版权限制或数字专辑")
            return
        }
        sendTrack(talker, msgId, sender, command.customSinger, resolved)
    }

    private fun processSelection(talker: String, msgId: Long, sender: String, accountId: String, index: Int) {
        val pending = getSelection(SelectionKey(accountId, talker, sender))
        if (pending == null) {
            sendReply(talker, msgId, "选歌列表已过期，请重新点歌")
            return
        }
        val candidate = pending.candidates.getOrNull(index - 1)
        if (candidate == null) {
            sendReply(talker, msgId, "序号无效，请输入 1-${pending.candidates.size}")
            return
        }
        val resolved = resolveSelectedTrack(candidate, pending.accountConfig, alreadyResolved = candidate.playUrl.isNotBlank())
        if (resolved == null) {
            if (!isCancelled()) sendReply(talker, msgId, "获取失败，可能是版权限制或数字专辑")
            return
        }
        sendTrack(talker, msgId, sender, null, resolved)
    }

    private fun resolveSelectedTrack(
        candidate: QQMusicTrack,
        accountConfig: QQMusicAccountConfig,
        alreadyResolved: Boolean
    ): QQMusicTrack? {
        if (alreadyResolved) return candidate
        return when (val result = resolveMusic?.invoke(candidate, accountConfig)
            ?: musicClient.resolveTrack(candidate, accountConfig)) {
            is QQMusicSearchResult.Success -> result.track
            QQMusicSearchResult.NotFound, QQMusicSearchResult.Unavailable -> null
        }
    }

    private fun sendTrack(talker: String, msgId: Long, sender: String, customSinger: String?, track: QQMusicTrack) {
        if (isCancelled()) return
        val sendCard = settings.sendAsCard()
        val sendVoice = settings.sendAsVoice()
        if (!sendCard && !sendVoice) {
            sendReply(talker, msgId, "请至少开启音乐卡片或歌曲语音发送")
            return
        }
        val sentCard = if (sendCard) {
            val singer = resolveSinger(talker, sender, customSinger, track.singer)
            val albumUrl = if (settings.replaceCoverWithAvatar()) {
                WeChatApis.contact().contacts()?.getAvatarUrl(sender, true).orEmpty().ifBlank { track.coverUrl }
            } else {
                track.coverUrl
            }
            val thumbUrl = albumUrl.replace("R500x500", "R300x300")
            val thumbData = if (thumbnailLoader != null) {
                thumbnailLoader.invoke(thumbUrl)
            } else {
                downloadThumb(thumbUrl)
            }
            if (isCancelled()) return
            val mediaApi = WeChatApis.interaction().media()
            if (settings.useMusicVideoCard()) {
                mediaApi?.shareMusicVideoWithAlbumUrl(
                    talker,
                    track.title,
                    singer,
                    track.musicVideoLandingUrl,
                    track.playUrl,
                    singer,
                    track.durationSeconds,
                    track.lyric.ifBlank { "[99:99.99]暂无歌词" },
                    albumUrl,
                    thumbData,
                    settings.appId()
                ) == true
            } else {
                mediaApi?.shareMusicWithMetadata(
                    talker,
                    track.title,
                    singer,
                    track.landingUrl,
                    track.playUrl,
                    track.lyric.ifBlank { "[99:99.99]暂无歌词" },
                    albumUrl,
                    thumbData,
                    settings.appId()
                ) == true
            }
        } else {
            null
        }
        val sentVoice = if (sendVoice) {
            sendTrackAsVoice(talker, track)
        } else {
            null
        }
        when {
            sentCard != false && sentVoice != false -> Unit
            sentCard == false && sentVoice == false -> sendReply(talker, msgId, "音乐卡片和歌曲语音发送失败")
            sentCard == false -> sendReply(talker, msgId, "音乐卡片发送失败")
            sentVoice == false -> sendReply(talker, msgId, "歌曲语音发送失败")
        }
    }

    private fun buildSelectionList(candidates: List<QQMusicTrack>): String = buildString {
        candidates.forEachIndexed { index, track ->
            if (index > 0) append('\n')
            append(index + 1).append(". ").append(track.title).append(" - ").append(track.singer)
        }
        append("\n\n").append(SELECTION_TTL_MINUTES).append("分钟内输入序号选择")
    }

    private fun buildSelectionXml(listText: String): String {
        val accountId = WeChatApis.contact().account()?.selfWxId().orEmpty()
        val sourceName = runCatching { WeChatApis.contact().contacts()?.getContact(accountId)?.nickname.orEmpty() }
            .getOrDefault("")
            .ifBlank { "QQ音乐" }
        val avatar = runCatching { WeChatApis.contact().contacts()?.getAvatarUrl(accountId, true).orEmpty() }
            .getOrDefault("")
        val timestamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
            .format(java.util.Date())
        val recordInfo = buildString {
            append("<recordinfo><title>输入序号(1-").append(settings.searchListLength()).append(")进行选歌</title>")
            append("<desc>查看 QQ 音乐列表</desc><datalist count=\"1\"><dataitem datatype=\"1\" dataid=\"1\" datasourceid=\"\">")
            append("<datadesc>").append(xmlEscape(listText)).append("</datadesc>")
            append("<sourcename>").append(xmlEscape(sourceName)).append("</sourcename>")
            append("<sourceheadurl>").append(xmlEscape(avatar)).append("</sourceheadurl>")
            append("<sourcetime>").append(xmlEscape(timestamp)).append("</sourcetime>")
            append("</dataitem></datalist></recordinfo>")
        }.replace("]]>", "]]]]><![CDATA[>")
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><msg><appmsg>" +
            "<title>QQ音乐</title><des>${xmlEscape("点击查看列表，$timestamp")}</des><action>view</action><type>19</type>" +
            "<recorditem><![CDATA[$recordInfo]]></recorditem></appmsg></msg>"
    }

    private fun xmlEscape(value: String): String = buildString(value.length) {
        var index = 0
        while (index < value.length) {
            val char = value[index]
            when {
                Character.isHighSurrogate(char) -> {
                    val low = value.getOrNull(index + 1)
                    if (low != null && Character.isLowSurrogate(low)) {
                        append(char).append(low)
                        index += 2
                    } else {
                        index++
                    }
                }
                Character.isLowSurrogate(char) || char == '\uFFFE' || char == '\uFFFF' -> index++
                else -> {
                    when (char) {
                        '&' -> append("&amp;")
                        '<' -> append("&lt;")
                        '>' -> append("&gt;")
                        '"' -> append("&quot;")
                        '\'' -> append("&apos;")
                        else -> if (char == '\t' || char == '\n' || char == '\r' || char.code >= 0x20) append(char)
                    }
                    index++
                }
            }
        }
    }

    private fun putSelection(key: SelectionKey, pending: PendingSelection): Boolean = synchronized(selectionLock) {
        if (isCancelled()) return@synchronized false
        pruneSelectionsLocked(System.currentTimeMillis())
        selectionCache.remove(key)
        selectionCache[key] = pending
        while (selectionCache.size > MAX_SELECTION_CACHE_ENTRIES) {
            selectionCache.remove(selectionCache.keys.firstOrNull() ?: break)
        }
        true
    }

    private fun getSelection(key: SelectionKey): PendingSelection? = synchronized(selectionLock) {
        val now = System.currentTimeMillis()
        pruneSelectionsLocked(now)
        selectionCache[key]?.takeIf { it.expiresAtMillis > now }
    }

    private fun pruneSelectionsLocked(now: Long) {
        val iterator = selectionCache.entries.iterator()
        while (iterator.hasNext()) if (iterator.next().value.expiresAtMillis <= now) iterator.remove()
    }

    private fun sendTrackAsVoice(talker: String, track: QQMusicTrack): Boolean {
        val voiceApi = WeChatApis.media()?.voices()
        if (voiceApi == null || !voiceApi.canSendSilently()) {
            return false
        }
        val cacheDir = File(hostContext.cacheDir, VOICE_CACHE_DIR)
        if ((!cacheDir.isDirectory && !cacheDir.mkdirs()) || !cacheDir.canWrite()) {
            return false
        }
        val target = File(cacheDir, "qq_music_${System.currentTimeMillis()}_${System.nanoTime()}${audioSuffix(track.playUrl)}")
        val part = File(target.absolutePath + ".part")
        return try {
            downloadAudio(track.playUrl, part, target) &&
                !isCancelled() && voiceApi.send(talker, target.absolutePath)
        } finally {
            deleteFile(part)
            deleteFile(target)
        }
    }

    private fun resolveSinger(talker: String, sender: String, customSinger: String?, sourceSinger: String): String {
        if (!customSinger.isNullOrBlank()) return customSinger
        if (settings.customSingerEnabled() && settings.defaultSinger().isNotBlank()) return settings.defaultSinger()
        if (settings.replaceSingerWithNickname() && sender.isNotBlank()) {
            val contacts = WeChatApis.contact().contacts()
            val contact = contacts?.getContact(sender)
            val nickname = if (isGroup(talker)) {
                WeChatApis.contact().chatrooms()?.getRoomDisplayName(talker, sender).orEmpty()
                    .ifBlank { contacts?.getGroupMemberDisplayName(talker, sender).orEmpty() }
            } else {
                ""
            }.ifBlank { contact?.remarkName.orEmpty() }
                .ifBlank { contact?.nickname.orEmpty() }
            if (nickname.isNotBlank() && nickname != sender) return nickname
        }
        return sourceSinger
    }

    private fun parseCommand(text: String, talker: String, sender: String): MusicCommand? {
        val clean = text.trim()
        if (settings.listSelectionMode()) {
            val index = clean.toIntOrNull()
            if (index != null && index > 0) {
                val account = WeChatApis.contact().account()?.selfWxId().orEmpty().trim()
                val pending = getSelection(SelectionKey(account, talker, sender))
                if (pending?.candidates?.getOrNull(index - 1) != null) {
                    return MusicCommand(selectionIndex = index)
                }
            }
        }
        val trigger = settings.triggers().firstOrNull { clean.startsWith(it) } ?: return null
        var keyword = clean.removePrefix(trigger).trim()
        var customSinger: String? = null
        if (settings.customSingerEnabled()) {
            val separator = keyword.indexOf('&')
            if (separator >= 0) {
                customSinger = keyword.substring(separator + 1).trim().takeIf { it.isNotEmpty() }
                keyword = keyword.substring(0, separator).trim()
            }
        }
        return keyword.takeIf { it.isNotEmpty() }?.let { MusicCommand(keyword = it, customSinger = customSinger) }
    }

    private fun sendReply(talker: String, msgId: Long, content: String) {
        if (isCancelled()) return
        val sender = WeChatApis.message().sender() ?: return
        if (msgId > 0L && sender.sendQuote(talker, msgId, content)) return
        if (!isCancelled()) sender.sendText(talker, content)
    }

    private fun normalizeContent(
        content: String,
        group: Boolean,
        sender: String,
        outgoing: Boolean
    ): String? {
        val clean = content.trim()
        if (!group) return clean
        if (sender.isBlank()) return null
        val actualPrefix = "$sender:\n"
        if (clean.startsWith(actualPrefix)) return clean.removePrefix(actualPrefix).trim()
        val escapedPrefix = "$sender:\\n"
        if (clean.startsWith(escapedPrefix)) return clean.removePrefix(escapedPrefix).trim()
        // Incoming group commands need an authenticated sender prefix. An outgoing
        // manually typed command may legitimately be stored without that prefix.
        return if (outgoing) clean else null
    }

    private fun isCancelled(): Boolean = destroyed.get() || Thread.currentThread().isInterrupted

    private fun logIdentityFailure(reason: String) {
        val now = System.currentTimeMillis()
        while (true) {
            val next = nextIdentityWarningAt.get()
            if (now < next) return
            if (nextIdentityWarningAt.compareAndSet(next, now + IDENTITY_WARNING_INTERVAL_MS)) {
                logError("QQ点歌身份/事件不可用，已失败关闭: $reason", null)
                return
            }
        }
    }

    /** OkHttp/URL exceptions may embed a Vkey-bearing URL; never persist that text. */
    private fun logMediaError(stage: String, error: Throwable) {
        logError("$stage (${error.javaClass.simpleName})", null)
    }

    private fun downloadThumb(url: String): ByteArray? {
        if (url.isBlank()) return null
        var connection: HttpURLConnection? = null
        return runCatching {
            connection = URL(url).openConnection() as HttpURLConnection
            connection?.connectTimeout = 10_000
            connection?.readTimeout = 10_000
            connection?.instanceFollowRedirects = true
            connection?.setRequestProperty("User-Agent", "MicroMessenger Client")
            val responseCode = connection?.responseCode ?: return@runCatching null
            if (responseCode !in 200..299) return@runCatching null
            connection?.inputStream?.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_THUMB_BYTES) return@use null
                    output.write(buffer, 0, read)
                }
                output.toByteArray()
            }
        }.onFailure { logMediaError("QQ点歌封面下载失败", it) }
            .getOrNull()
            .also { connection?.disconnect() }
    }

    private fun downloadAudio(url: String, part: File, target: File): Boolean {
        if (url.isBlank()) return false
        var connection: HttpURLConnection? = null
        return runCatching {
            connection = URL(url).openConnection() as HttpURLConnection
            connection?.connectTimeout = AUDIO_CONNECT_TIMEOUT_MS
            connection?.readTimeout = AUDIO_READ_TIMEOUT_MS
            connection?.instanceFollowRedirects = true
            connection?.setRequestProperty("User-Agent", "MicroMessenger Client")
            connection?.setRequestProperty("Referer", "https://y.qq.com/")
            val responseCode = connection?.responseCode ?: return@runCatching false
            if (responseCode !in 200..299) return@runCatching false
            val contentType = connection?.contentType.orEmpty().substringBefore(';').lowercase()
            if (contentType.startsWith("text/") || contentType.contains("json") || contentType.contains("xml")) {
                return@runCatching false
            }
            val contentLength = connection?.contentLengthLong ?: -1L
            if (contentLength > MAX_AUDIO_BYTES) return@runCatching false
            var total = 0L
            var oversized = false
            connection?.inputStream?.use { input ->
                FileOutputStream(part, false).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_AUDIO_BYTES) {
                            oversized = true
                            break
                        }
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            } ?: return@runCatching false
            if (oversized || !part.isFile || part.length() <= 0L) return@runCatching false
            if (target.exists() && !target.delete()) return@runCatching false
            part.renameTo(target) && target.isFile && target.length() > 0L && isAudioFile(target)
        }.onFailure { logMediaError("QQ点歌歌曲音频下载失败", it) }
            .getOrDefault(false)
            .also { connection?.disconnect() }
    }

    private fun isAudioFile(file: File): Boolean {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.let { it > 0L } == true
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun audioSuffix(url: String): String {
        val path = runCatching { URL(url).path.lowercase() }.getOrDefault("")
        return SUPPORTED_AUDIO_SUFFIXES.firstOrNull(path::endsWith) ?: ".audio"
    }

    private fun deleteFile(file: File) {
        if (file.exists() && !file.delete()) file.deleteOnExit()
    }

    private fun normalizeTime(value: Long): Long = if (value < 100_000_000_000L) value * 1000L else value

    private fun isGroup(talker: String): Boolean = talker.endsWith("@chatroom") || talker.endsWith("@im.chatroom")

    private data class MusicCommand(
        val keyword: String? = null,
        val customSinger: String? = null,
        val selectionIndex: Int? = null
    )
    private data class SelectionKey(val account: String, val talker: String, val sender: String)
    private data class PendingSelection(
        val accountConfig: QQMusicAccountConfig,
        val candidates: List<QQMusicTrack>,
        val expiresAtMillis: Long
    )

    companion object {
        private const val ENABLE_CURRENT_CHAT_COMMAND = "开启点歌"
        private const val DISABLE_CURRENT_CHAT_COMMAND = "关闭点歌"
        private const val MESSAGE_MAX_AGE_MS = 30_000L
        private const val IDENTITY_WARNING_INTERVAL_MS = 30_000L
        private const val MAX_THUMB_BYTES = 128 * 1024
        private const val VOICE_CACHE_DIR = "Yoo_qq_music_order_voice"
        private const val AUDIO_CONNECT_TIMEOUT_MS = 15_000
        private const val AUDIO_READ_TIMEOUT_MS = 30_000
        private const val MAX_AUDIO_BYTES = 128L * 1024L * 1024L
        private const val SELECTION_TTL_MINUTES = 3
        private const val SELECTION_TTL_MS = SELECTION_TTL_MINUTES * 60_000L
        private const val MAX_SELECTION_CACHE_ENTRIES = 64
        private val SUPPORTED_AUDIO_SUFFIXES = listOf(".mp3", ".m4a", ".mp4", ".flac", ".ogg", ".wav")
    }
}
