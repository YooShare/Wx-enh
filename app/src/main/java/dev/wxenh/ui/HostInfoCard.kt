package dev.wxenh.ui

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import h.Hchat.BuildConfig
import h.Hchat.hooks.api.contact.WeChatAccountApi
import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.hooks.api.model.DatabaseChange
import h.Hchat.hooks.api.runtime.WeChatDatabaseListenerApi
import h.Hchat.ui.miuix.SettingsCard
import h.Hchat.utils.HLog
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.lang.ref.WeakReference
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val WECHAT_PACKAGE = "com.tencent.mm"
private const val AVATAR_MAX_BYTES = 1024 * 1024
private const val AVATAR_MAX_SOURCE_EDGE = 4096
private const val AVATAR_MAX_SOURCE_PIXELS = 16_777_216L
private const val AVATAR_THUMBNAIL_EDGE = 192

private data class HostIdentity(
    val wxId: String,
    val name: String,
    val customWxId: String,
    val avatarUrl: String,
    val accountApi: WeChatAccountApi
)

private data class HostIdentityState(
    val loading: Boolean = true,
    val identity: HostIdentity? = null,
    val avatar: ImageBitmap? = null
)

/** A presentation-only card. The caller places it between search and the feature sections. */
@Composable
internal fun HostInfoCard(context: Context) {
    val colors = MiuixTheme.colorScheme
    val state = remember(context) { mutableStateOf(HostIdentityState()) }
    val activity = remember(context) { hostInfoActivity(context) }
    val packageManager = remember(context) { context.packageManager }
    val weChatVersion by produceState("正在读取版本…", packageManager) {
        value = withContext(Dispatchers.IO) { readHostPackageVersion(packageManager) }
    }

    DisposableEffect(context, activity) {
        val session = HostInfoSession { state.value = it }
        val owner = WeakReference(activity)
        val application = activity?.application
        val callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) {
                if (activity === owner.get()) session.resume()
            }
            override fun onActivityPaused(activity: Activity) {
                if (activity === owner.get()) session.pause()
            }
            override fun onActivityStopped(activity: Activity) {
                if (activity === owner.get()) session.pause()
            }
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) {
                if (activity === owner.get()) session.close()
            }
        }
        application?.registerActivityLifecycleCallbacks(callbacks)
        if (context.packageName == WECHAT_PACKAGE && activity != null &&
            !activity.isFinishing && !activity.isDestroyed
        ) {
            session.resume()
        } else {
            session.pause()
        }
        onDispose {
            session.close()
            application?.unregisterActivityLifecycleCallbacks(callbacks)
        }
    }

    val current = state.value
    val identity = current.identity
    val name = hostInfoText(identity?.name).ifBlank {
        if (identity != null) "昵称暂未就绪" else if (current.loading) "正在加载账户…" else "账户暂未就绪"
    }
    val identityLines = hostInfoIdentityLines(identity?.wxId, identity?.customWxId)
    SettingsCard {
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(min = 164.dp).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier.size(64.dp).clip(RoundedCornerShape(16.dp))
                        .background(colors.secondaryVariant),
                    contentAlignment = Alignment.Center
                ) {
                    val avatar = current.avatar
                    if (avatar != null && identity != null) {
                        Image(
                            bitmap = avatar,
                            contentDescription = "当前微信头像",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Text(
                            text = hostInfoInitial(identity?.name, identity?.wxId),
                            color = colors.onSurfaceVariantSummary,
                            fontSize = 25.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = name,
                        color = colors.onSurface,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    identityLines.forEach { line ->
                        Text(
                            text = line,
                            color = colors.onSurfaceVariantSummary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "微信 · $weChatVersion",
                    color = colors.onSurfaceVariantSummary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Android ${hostInfoText(Build.VERSION.RELEASE)} · Wx-enh ${hostInfoText(BuildConfig.VERSION_NAME)}",
                    color = colors.onSurfaceVariantSummary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** Pure display helpers; the raw, unshortened wxId remains the account boundary. */
internal fun hostInfoIdentityLines(wxId: String?, customWxId: String?): List<String> = listOf(
    "微信号：${hostInfoText(customWxId).ifBlank { "暂未就绪" }}",
    "微信 ID：${hostInfoText(wxId).ifBlank { "暂未就绪" }}"
)

internal fun hostInfoInitial(name: String?, wxId: String?): String {
    val value = hostInfoText(name).ifBlank { hostInfoText(wxId) }.ifBlank { "微" }
    return String(Character.toChars(value.codePointAt(0)))
}

internal fun hostInfoPackageVersion(versionName: String?, versionCode: Long): String {
    val name = hostInfoText(versionName)
    return when {
        name.isNotEmpty() && versionCode > 0L -> "$name ($versionCode)"
        name.isNotEmpty() -> name
        versionCode > 0L -> versionCode.toString()
        else -> "版本暂未就绪"
    }
}

private fun hostInfoText(value: String?): String = value.orEmpty()
    .filter { !it.isISOControl() && Character.getType(it) != Character.FORMAT.toInt() }
    .trim().take(160)

private fun hostInfoActivity(context: Context): Activity? {
    var current = context
    repeat(16) {
        if (current is Activity) return current as Activity
        val next = (current as? ContextWrapper)?.baseContext ?: return null
        if (next === current) return null
        current = next
    }
    return null
}

@Suppress("DEPRECATION")
private fun readHostPackageVersion(packageManager: PackageManager): String = try {
    val info = if (Build.VERSION.SDK_INT >= 33) {
        packageManager.getPackageInfo(WECHAT_PACKAGE, PackageManager.PackageInfoFlags.of(0L))
    } else {
        packageManager.getPackageInfo(WECHAT_PACKAGE, 0)
    }
    val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    hostInfoPackageVersion(info.versionName, code)
} catch (_: PackageManager.NameNotFoundException) {
    "版本暂未就绪"
} catch (_: SecurityException) {
    "版本暂未就绪"
} catch (error: Exception) {
    HLog.e("[Wx-enh:HostInfo] 微信版本读取失败", error)
    "版本暂未就绪"
}

/** Holds an erasable UI callback, never an Activity; IO work only captures this session. */
private class HostInfoSession(private var publish: ((HostIdentityState) -> Unit)?) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val closed = AtomicBoolean(false)
    private val foreground = AtomicBoolean(false)
    private val generation = AtomicLong(0L)
    private val currentWxId = AtomicReference<String?>(null)
    private val avatarRequest = AtomicReference<HostAvatarRequest?>(null)
    private var work: Job? = null
    private var observerApi: WeChatDatabaseListenerApi? = null
    private var subscription: WeChatDatabaseListenerApi.Subscription? = null
    private var loggedFailure = false

    fun resume() {
        if (closed.get()) return
        foreground.set(true)
        refresh()
    }

    fun pause() {
        foreground.set(false)
        generation.incrementAndGet()
        avatarRequest.getAndSet(null)?.cancel()
        work?.cancel()
        subscription?.unsubscribe()
        subscription = null
        observerApi = null
        currentWxId.set(null)
        publish?.invoke(HostIdentityState(loading = false))
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        pause()
        // Drop the page callback before waiting for any non-interruptible public API call.
        publish = null
        subscription?.unsubscribe()
        subscription = null
        observerApi = null
        scope.cancel()
    }

    private fun current(revision: Long): Boolean =
        !closed.get() && foreground.get() && generation.get() == revision

    private fun refresh() {
        if (closed.get() || !foreground.get()) return
        val revision = generation.incrementAndGet()
        avatarRequest.getAndSet(null)?.cancel()
        scope.launch {
            if (!current(revision)) return@launch
            work?.cancel()
            currentWxId.set(null)
            publish?.invoke(HostIdentityState())
            observeAvailableApi()
            work = scope.launch {
                try {
                    // A finite readiness window, rather than polling or retrying network failures.
                    var identity: HostIdentity? = null
                    for (attempt in 0..2) {
                        if (!current(revision)) return@launch
                        identity = withContext(Dispatchers.IO) { readHostIdentity() }
                        if (identity != null) break
                        if (attempt < 2) delay(350L * (attempt + 1))
                    }
                    if (!current(revision)) return@launch
                    observeAvailableApi()
                    val ready = identity
                    if (ready == null) {
                        publish?.invoke(HostIdentityState(loading = false))
                        return@launch
                    }
                    // Check again before first publication, including accounts with no avatar URL.
                    val stillCurrent = withContext(Dispatchers.IO) { hostIdentityStillCurrent(ready) }
                    if (!current(revision)) return@launch
                    if (!stillCurrent) {
                        publish?.invoke(HostIdentityState(loading = false))
                        return@launch
                    }
                    currentWxId.set(ready.wxId)
                    publish?.invoke(HostIdentityState(loading = false, identity = ready))
                    if (ready.avatarUrl.isBlank()) return@launch
                    val request = HostAvatarRequest()
                    avatarRequest.set(request)
                    if (!current(revision)) {
                        request.cancel()
                        return@launch
                    }
                    val bitmap = try {
                        request.load(ready.avatarUrl)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Throwable) {
                        if (current(revision) && !loggedFailure) {
                            loggedFailure = true
                            HLog.e("[Wx-enh:HostInfo] 头像读取失败，保留账户文字", error)
                        }
                        null
                    }
                    val sameAccount = withContext(Dispatchers.IO) { hostIdentityStillCurrent(ready) }
                    if (!current(revision)) return@launch
                    if (sameAccount) {
                        publish?.invoke(HostIdentityState(loading = false, identity = ready, avatar = bitmap))
                    } else {
                        currentWxId.set(null)
                        publish?.invoke(HostIdentityState(loading = false))
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    if (current(revision)) {
                        currentWxId.set(null)
                        publish?.invoke(HostIdentityState(loading = false))
                        if (!loggedFailure) {
                            loggedFailure = true
                            HLog.e("[Wx-enh:HostInfo] 账户卡资料读取失败", error)
                        }
                    }
                } finally {
                    // Every request owns its call; cancel also covers calls registered after disposal.
                    if (generation.get() == revision) avatarRequest.getAndSet(null)?.cancel()
                }
            }
        }
    }

    private fun observeAvailableApi() {
        val api = WeChatApis.databaseChanges()
        if (api === observerApi) return
        subscription?.unsubscribe()
        observerApi = api
        subscription = api?.subscribe { change ->
            if (hostInfoChangeRelevant(change, currentWxId.get())) refresh()
        }
    }
}

private val hostInfoUsernamePredicate = Regex("""\s*[`"\[]?username[`"\]]?\s*=\s*\?\s*""", RegexOption.IGNORE_CASE)

private fun hostInfoChangeRelevant(change: DatabaseChange?, wxId: String?): Boolean {
    val table = change?.table ?: return false
    if (table.equals("userinfo", ignoreCase = true)) {
        val field = change.values?.getAsInteger("id")
        return field == null || field == WeChatAccountApi.FIELD_WXID ||
            field == WeChatAccountApi.FIELD_NAME || field == WeChatAccountApi.FIELD_CUSTOM_WXID
    }
    if (wxId.isNullOrBlank() ||
        (!table.equals("rcontact", ignoreCase = true) && !table.equals("img_flag", ignoreCase = true))
    ) return false
    val changedWxId = change.values?.getAsString("username")
    if (!changedWxId.isNullOrBlank()) return changedWxId == wxId
    // UPDATE/DELETE values can omit the username; accept only the exact keyed predicate.
    return hostInfoUsernamePredicate.matches(change.whereClause.orEmpty()) &&
        change.whereArgs?.singleOrNull() == wxId
}

private fun readHostIdentity(): HostIdentity? {
    val account = WeChatApis.account() ?: return null
    if (!account.isAvailable) return null
    // selfWxId() has a process cache. A live field read fails closed during logout/switching.
    val wxId = account.getSelfProfileField(WeChatAccountApi.FIELD_WXID).orEmpty().trim()
    if (wxId.isEmpty()) return null
    val name = account.selfName().orEmpty().trim()
    val alias = account.customWxId().orEmpty().trim()
    val contacts = WeChatApis.contacts()?.takeIf { it.isAvailable }
    val self = contacts?.getContact(wxId)?.takeIf { it.wxId == wxId }
    val avatar = contacts?.getAvatarUrl(wxId, false).orEmpty().trim()
    if (account !== WeChatApis.account() ||
        wxId != account.getSelfProfileField(WeChatAccountApi.FIELD_WXID).orEmpty().trim()
    ) return null
    return HostIdentity(
        wxId = wxId,
        name = name.ifBlank { self?.nickname.orEmpty() },
        customWxId = alias.ifBlank { self?.customWxId.orEmpty() },
        avatarUrl = avatar,
        accountApi = account
    )
}

private fun hostIdentityStillCurrent(identity: HostIdentity): Boolean =
    identity.accountApi === WeChatApis.account() && identity.wxId ==
        identity.accountApi.getSelfProfileField(WeChatAccountApi.FIELD_WXID).orEmpty().trim()

/** One thumbnail request per snapshot. No disk cache, cookies, redirect chain or automatic retry. */
private val hostAvatarClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .writeTimeout(3, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
}

private class HostAvatarRequest {
    private val cancelled = AtomicBoolean(false)
    private val call = AtomicReference<Call?>(null)

    fun cancel() {
        cancelled.set(true)
        call.getAndSet(null)?.cancel()
    }

    suspend fun load(source: String): ImageBitmap? = withContext(Dispatchers.IO) {
        val url = source.toHttpUrlOrNull() ?: return@withContext null
        if (url.username.isNotEmpty() || url.password.isNotEmpty() || cancelled.get()) return@withContext null
        currentCoroutineContext().ensureActive()
        val request = hostAvatarClient.newCall(Request.Builder().url(url).get().build())
        call.set(request)
        // Disposal may happen between constructing the call and publishing it for cancellation.
        if (cancelled.get()) {
            cancel()
            return@withContext null
        }
        try {
            val bytes = request.execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = response.body ?: return@withContext null
                val type = body.contentType()
                if (type != null && type.type != "image") return@withContext null
                if (body.contentLength() > AVATAR_MAX_BYTES) return@withContext null
                body.byteStream().use { input ->
                    val output = ByteArrayOutputStream(16 * 1024)
                    val buffer = ByteArray(8 * 1024)
                    var total = 0
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        if (cancelled.get()) return@withContext null
                        val count = input.read(buffer, 0, minOf(buffer.size, AVATAR_MAX_BYTES + 1 - total))
                        if (count < 0) break
                        total += count
                        if (total > AVATAR_MAX_BYTES) return@withContext null
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
            }
            currentCoroutineContext().ensureActive()
            if (cancelled.get()) return@withContext null
            val bitmap = decodeHostThumbnail(bytes) ?: return@withContext null
            if (cancelled.get() || !currentCoroutineContext()[Job]!!.isActive) {
                bitmap.recycle()
                return@withContext null
            }
            bitmap.asImageBitmap()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: OutOfMemoryError) {
            null
        } finally {
            call.compareAndSet(request, null)
            request.cancel()
        }
    }
}

private fun decodeHostThumbnail(bytes: ByteArray): Bitmap? {
    if (bytes.isEmpty() || bytes.size > AVATAR_MAX_BYTES) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val width = bounds.outWidth
    val height = bounds.outHeight
    if (width <= 0 || height <= 0 || width > AVATAR_MAX_SOURCE_EDGE || height > AVATAR_MAX_SOURCE_EDGE ||
        width.toLong() * height > AVATAR_MAX_SOURCE_PIXELS
    ) return null
    var sample = 1
    while (width / sample > AVATAR_THUMBNAIL_EDGE || height / sample > AVATAR_THUMBNAIL_EDGE) sample *= 2
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
        inSampleSize = sample
        inScaled = false
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }) ?: return null
    if (bitmap.width <= AVATAR_THUMBNAIL_EDGE && bitmap.height <= AVATAR_THUMBNAIL_EDGE) return bitmap
    // Some decoders round sampled dimensions up; enforce the final bound as well.
    val scale = AVATAR_THUMBNAIL_EDGE.toFloat() / maxOf(bitmap.width, bitmap.height)
    return try {
        Bitmap.createScaledBitmap(bitmap, maxOf(1, (bitmap.width * scale).toInt()),
            maxOf(1, (bitmap.height * scale).toInt()), true)
    } finally {
        bitmap.recycle()
    }
}
