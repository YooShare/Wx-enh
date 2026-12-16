package dev.yoo.ui.miuix

import android.app.Activity
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.SharedPreferences
import android.widget.DatePicker
import android.widget.TimePicker
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yoo.hooks.items.antirecall.AntiRecallSettings
import dev.yoo.hooks.items.chattime.ChatTimeStyleSettings
import dev.yoo.hooks.items.gameemoji.GameEmojiSettings
import dev.yoo.feature.music.QQMusicAccountConfig
import dev.yoo.feature.music.QQMusicAccountStatus
import dev.yoo.feature.music.QQMusicClient
import dev.yoo.hooks.items.musicorder.QQMusicOrderSettings
import dev.yoo.hooks.items.scheduledtask.ScheduledTaskContentItem
import dev.yoo.hooks.items.scheduledtask.ScheduledTaskItem
import dev.yoo.hooks.items.scheduledtask.ScheduledTaskRuntimeCoordinator
import dev.yoo.hooks.items.scheduledtask.ScheduledTaskSettings
import dev.yoo.hooks.items.selectedmessages.SelectedMessageSnapshot
import dev.yoo.hooks.items.selectedmessages.SelectedMessagesRuntimeCoordinator
import dev.yoo.hooks.items.swipequote.SwipeQuoteSettings
import dev.yoo.preferences.YooStorage
import dev.yoo.ui.FeatureSettingsProvider
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Calendar
import java.util.Locale

internal sealed class QQMusicOrderRoute {
    object Main : QQMusicOrderRoute()
    data class ContactPicker(val request: ContactPickerRequest) : QQMusicOrderRoute()
    object AccountSettings : QQMusicOrderRoute()
    object ListSettings : QQMusicOrderRoute()
}

@Composable
internal fun QQMusicOrderMiuixPage(
    context: Context,
    provider: FeatureSettingsProvider,
    onBack: () -> Unit
) {
    val settings = remember { QQMusicOrderSettings(context) }
    val sp = remember { YooStorage.preferences(context, QQMusicOrderSettings.PREFS_NAME) }
    var route by remember { mutableStateOf<QQMusicOrderRoute>(QQMusicOrderRoute.Main) }
    var allowedTalkers by remember { mutableStateOf(settings.allowedTalkers()) }

    SettingsRouteTransition(
        targetState = route,
        label = "QQMusicOrderRoute",
        depthOf = { if (it is QQMusicOrderRoute.Main) 0 else 1 }
    ) { currentRoute ->
        when (currentRoute) {
            QQMusicOrderRoute.Main -> QQMusicOrderMainPage(
                provider = provider,
                sp = sp,
                allowedTalkers = allowedTalkers,
                onBack = onBack,
                onOpenAccountSettings = { route = QQMusicOrderRoute.AccountSettings },
                onOpenListSettings = { route = QQMusicOrderRoute.ListSettings },
                onPickTalkers = {
                    route = QQMusicOrderRoute.ContactPicker(
                        ContactPickerRequest(
                            title = "允许他人点歌的聊天",
                            mode = ContactPickerMode.ALL_CHATS,
                            multiSelect = true,
                            existingValue = allowedTalkers.joinToString("|"),
                            onValue = {},
                            enableLabels = true,
                            useHomeSearchStyle = true
                        )
                    )
                }
            )
            is QQMusicOrderRoute.ContactPicker -> ContactPickerPage(
                context = context,
                request = currentRoute.request,
                onBack = { route = QQMusicOrderRoute.Main },
                onConfirm = { picked ->
                    allowedTalkers = picked.map { it.id }.filter { it.isNotBlank() }.toSet()
                    settings.saveAllowedTalkers(allowedTalkers)
                    Toast.makeText(context, "点歌范围已保存", Toast.LENGTH_SHORT).show()
                    route = QQMusicOrderRoute.Main
                }
            )
            QQMusicOrderRoute.AccountSettings -> QQMusicOrderAccountPage(
                context = context,
                settings = settings,
                onBack = { route = QQMusicOrderRoute.Main }
            )
            QQMusicOrderRoute.ListSettings -> QQMusicOrderListPage(
                settings = settings,
                sp = sp,
                onBack = { route = QQMusicOrderRoute.Main }
            )
        }
    }
}

@Composable
internal fun QQMusicOrderMainPage(
    provider: FeatureSettingsProvider,
    sp: SharedPreferences,
    allowedTalkers: Set<String>,
    onBack: () -> Unit,
    onOpenAccountSettings: () -> Unit,
    onOpenListSettings: () -> Unit,
    onPickTalkers: () -> Unit
) {
    val listState = rememberLazyListState()
    val scrollBehavior = MiuixScrollBehavior()
    var customSingerEnabled by remember {
        mutableStateOf(sp.getBoolean(QQMusicOrderSettings.KEY_CUSTOM_SINGER, QQMusicOrderSettings.DEFAULT_CUSTOM_SINGER))
    }
    var defaultSinger by remember {
        mutableStateOf(sp.getString(QQMusicOrderSettings.KEY_DEFAULT_SINGER, QQMusicOrderSettings.DEFAULT_SINGER).orEmpty())
    }
    var appId by remember {
        mutableStateOf(sp.getString(QQMusicOrderSettings.KEY_APP_ID, "").orEmpty())
    }

    PageScaffold(
        title = provider.title(),
        largeTitle = provider.title(),
        scrollBehavior = scrollBehavior,
        onBack = onBack
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            state = listState,
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp
            )
        ) {
            item { SmallTitle(text = "点歌") }
            item {
                SettingsCard {
                    SwitchRow(
                        sp,
                        QQMusicOrderSettings.KEY_ENABLE,
                        "启用 QQ 点歌",
                        "在聊天中响应点歌指令",
                        QQMusicOrderSettings.DEFAULT_ENABLE
                    )
                    InsetDivider()
                    SwitchRow(
                        sp,
                        QQMusicOrderSettings.KEY_INTERCEPT_OWN_COMMAND,
                        "拦截自己的点歌指令",
                        "点击发送后不发送原指令，直接执行点歌",
                        QQMusicOrderSettings.DEFAULT_INTERCEPT_OWN_COMMAND
                    )
                    InsetDivider()
                    SwitchRow(
                        sp,
                        QQMusicOrderSettings.KEY_SEND_AS_CARD,
                        "点歌发送卡片",
                        "开启后发送音乐卡片，可与歌曲语音同时发送",
                        QQMusicOrderSettings.DEFAULT_SEND_AS_CARD
                    )
                    InsetDivider()
                    SwitchRow(
                        sp,
                        QQMusicOrderSettings.KEY_SEND_AS_VOICE,
                        "点歌发送语音",
                        "开启后发送歌曲语音，可与音乐卡片同时发送",
                        QQMusicOrderSettings.DEFAULT_SEND_AS_VOICE
                    )
                    InsetDivider()
                    SettingsActionRow(
                        "允许他人点歌的聊天",
                        if (allowedTalkers.isEmpty()) "未选择" else "已选 ${allowedTalkers.size} 个聊天",
                        onPickTalkers
                    )
                }
            }
            item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "选歌与请求") }
            item {
                SettingsCard {
                    SettingsActionRow(
                        "选歌列表与触发词",
                        "列表选择、普通/XML 格式、列表长度和触发词",
                        onOpenListSettings
                    )
                    InsetDivider()
                    SettingsActionRow(
                        "QQ 音乐账号参数",
                        "配置 UIN、UID、GUID、OpenUDID，并查询本人只读状态",
                        onOpenAccountSettings
                    )
                }
            }
            item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "音乐卡片") }
            item {
                SettingsCard {
                    SwitchRow(
                        sp,
                        QQMusicOrderSettings.KEY_USE_MUSIC_VIDEO_CARD,
                        "切换为 type=76 音乐视频卡片",
                        "开启后使用 type=76切歌模式",
                        QQMusicOrderSettings.DEFAULT_USE_MUSIC_VIDEO_CARD
                    )
                    InsetDivider()
                    SwitchRow(
                        sp,
                        QQMusicOrderSettings.KEY_REPLACE_COVER_WITH_AVATAR,
                        "封面使用点歌人头像",
                        "头像不可用时保留歌曲封面",
                        QQMusicOrderSettings.DEFAULT_REPLACE_COVER_WITH_AVATAR
                    )
                    InsetDivider()
                    SwitchRow(
                        sp,
                        QQMusicOrderSettings.KEY_REPLACE_SINGER_WITH_NICKNAME,
                        "歌手使用点歌人昵称",
                        "昵称不可用时保留原歌手",
                        QQMusicOrderSettings.DEFAULT_REPLACE_SINGER_WITH_NICKNAME
                    )
                    InsetDivider()
                    SwitchRow(
                        checked = customSingerEnabled,
                        title = "自定义 singer",
                        summary = "允许通过 & 指定歌手显示名称",
                        onCheckedChange = {
                            customSingerEnabled = it
                            sp.edit().putBoolean(QQMusicOrderSettings.KEY_CUSTOM_SINGER, it).commit()
                        }
                    )
                    if (customSingerEnabled) {
                        InsetDivider()
                        InputRow(
                            title = "默认 singer",
                            summary = "留空时使用原歌手或点歌人昵称",
                            value = defaultSinger,
                            useSecondaryVariantSurface = true,
                            useSettingsRowTypography = true
                        ) {
                            defaultSinger = it
                            sp.edit().putString(QQMusicOrderSettings.KEY_DEFAULT_SINGER, it).commit()
                        }
                    }
                    InsetDivider()
                    InputRow(
                        title = "AppID",
                        summary = "留空时使用 QQ 音乐默认 AppID",
                        value = appId,
                        useSecondaryVariantSurface = true,
                        useSettingsRowTypography = true,
                        placeholder = QQMusicOrderSettings.DEFAULT_APP_ID
                    ) {
                        appId = it
                        sp.edit().putString(QQMusicOrderSettings.KEY_APP_ID, it).commit()
                    }
                }
            }
        }
    }
}

@Composable
internal fun QQMusicOrderListPage(
    settings: QQMusicOrderSettings,
    sp: SharedPreferences,
    onBack: () -> Unit
) {
    val scrollBehavior = MiuixScrollBehavior()
    var listSelection by remember {
        mutableStateOf(settings.listSelectionMode())
    }
    var xmlList by remember {
        mutableStateOf(settings.xmlListMode())
    }
    var listLength by remember {
        mutableStateOf(settings.searchListLength().toString())
    }
    var triggers by remember {
        mutableStateOf(sp.getString(QQMusicOrderSettings.KEY_TRIGGERS, QQMusicOrderSettings.DEFAULT_TRIGGERS).orEmpty())
    }

    PageScaffold(
        title = "选歌列表",
        largeTitle = "选歌列表",
        scrollBehavior = scrollBehavior,
        onBack = onBack
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp
            )
        ) {
            item { SmallTitle(text = "列表选歌") }
            item {
                SettingsCard {
                    SwitchRow(
                        checked = listSelection,
                        title = "列表选歌模式",
                        summary = "开启后发送候选列表，3分钟内回复序号选择；关闭时直接处理第一首",
                        onCheckedChange = { enabled ->
                            listSelection = enabled
                            sp.edit().putBoolean(QQMusicOrderSettings.KEY_LIST_SELECTION_MODE, enabled)
                                .putBoolean(QQMusicOrderSettings.KEY_XML_LIST_MODE, enabled && xmlList).commit()
                            if (!enabled) xmlList = false
                        }
                    )
                    InsetDivider()
                    SwitchRow(
                        checked = xmlList,
                        title = "XML 列表",
                        summary = "关闭时发送普通文本列表",
                        enabled = listSelection,
                        onCheckedChange = { enabled ->
                            xmlList = enabled
                            sp.edit().putBoolean(QQMusicOrderSettings.KEY_XML_LIST_MODE, enabled).commit()
                        }
                    )
                    InsetDivider()
                    InputRow(
                        title = "列表长度",
                        summary = "搜索候选数量，1–50 首；默认 10 首",
                        value = listLength,
                        useSecondaryVariantSurface = true,
                        useSettingsRowTypography = true,
                        placeholder = QQMusicOrderSettings.DEFAULT_SEARCH_LIST_LENGTH.toString()
                    ) { value ->
                        val digits = value.filter(Char::isDigit).take(6)
                        if (digits.isEmpty()) {
                            listLength = ""
                            sp.edit().remove(QQMusicOrderSettings.KEY_SEARCH_LIST_LENGTH).commit()
                        } else {
                            val bounded = digits.toIntOrNull()?.coerceIn(
                                QQMusicOrderSettings.MIN_SEARCH_LIST_LENGTH,
                                QQMusicOrderSettings.MAX_SEARCH_LIST_LENGTH
                            ) ?: QQMusicOrderSettings.DEFAULT_SEARCH_LIST_LENGTH
                            listLength = bounded.toString()
                            sp.edit().putInt(QQMusicOrderSettings.KEY_SEARCH_LIST_LENGTH, bounded).commit()
                        }
                    }
                }
            }
            item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "指令") }
            item {
                SettingsCard {
                    InputRow(
                        title = "触发词",
                        summary = "多个触发词用逗号分隔",
                        value = triggers,
                        useSecondaryVariantSurface = true,
                        useSettingsRowTypography = true
                    ) {
                        triggers = it
                        sp.edit().putString(QQMusicOrderSettings.KEY_TRIGGERS, it).commit()
                    }
                }
            }
        }
    }
}

@Composable
internal fun QQMusicOrderAccountPage(
    context: Context,
    settings: QQMusicOrderSettings,
    onBack: () -> Unit
) {
    val sp = remember { YooStorage.preferences(context, QQMusicOrderSettings.PREFS_NAME) }
    val scrollBehavior = MiuixScrollBehavior()
    val scope = rememberCoroutineScope()
    var account by remember { mutableStateOf(settings.accountConfig()) }
    var querying by remember { mutableStateOf(false) }
    var statusRequestGeneration by remember { mutableStateOf(0L) }
    var queryError by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<QQMusicAccountStatus?>(null) }

    fun saveAccount(next: QQMusicAccountConfig) {
        statusRequestGeneration += 1L
        querying = false
        account = next
        sp.edit()
            .putString(QQMusicOrderSettings.KEY_ACCOUNT_UIN, next.uin)
            .putString(QQMusicOrderSettings.KEY_ACCOUNT_UID, next.uid)
            .putString(QQMusicOrderSettings.KEY_ACCOUNT_GUID, next.guid)
            .putString(QQMusicOrderSettings.KEY_ACCOUNT_OPEN_UDID, next.openUdid)
            .commit()
        status = null
        queryError = ""
    }

    PageScaffold(
        title = "QQ音乐账号",
        largeTitle = "QQ音乐账号",
        scrollBehavior = scrollBehavior,
        onBack = onBack
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp
            )
        ) {
            item { SmallTitle(text = "中兴版请求参数") }
            item {
                SettingsCard {
                    InputRow(
                        title = "账号 UIN",
                        summary = "真实 QQ 号；搜索请求会发送此值给 QQ 音乐",
                        value = account.uin,
                        useSecondaryVariantSurface = true,
                        useSettingsRowTypography = true,
                        placeholder = QQMusicOrderSettings.DEFAULT_ACCOUNT_CONFIG.uin
                    ) { value -> saveAccount(account.copy(uin = value.filter(Char::isDigit).take(20))) }
                    InsetDivider()
                    InputRow(
                        title = "账号 UID",
                        summary = "播放请求中的 UID；留空时使用 UIN",
                        value = account.uid,
                        useSecondaryVariantSurface = true,
                        useSettingsRowTypography = true,
                        placeholder = QQMusicOrderSettings.DEFAULT_ACCOUNT_CONFIG.uid
                    ) { value -> saveAccount(account.copy(uid = value.filter(Char::isDigit).take(20))) }
                    InsetDivider()
                    InputRow(
                        title = "GUID",
                        summary = "CgiGetTempVkey 与 UrlGetVkey 共用此值",
                        value = account.guid,
                        useSecondaryVariantSurface = true,
                        useSettingsRowTypography = true,
                        placeholder = QQMusicOrderSettings.DEFAULT_ACCOUNT_CONFIG.guid
                    ) { value ->
                        saveAccount(account.copy(guid = value.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(64)))
                    }
                    InsetDivider()
                    InputRow(
                        title = "OpenUDID",
                        summary = "中兴版播放请求设备标识；可留空",
                        value = account.openUdid,
                        useSecondaryVariantSurface = true,
                        useSettingsRowTypography = true,
                        placeholder = QQMusicOrderSettings.DEFAULT_ACCOUNT_CONFIG.openUdid
                    ) { value ->
                        saveAccount(account.copy(openUdid = value.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(64)))
                    }
                    Text(
                        text = "QQ 搜索按参考结构使用 HTTP；歌曲关键词和 UIN 会发送给腾讯，请只填写本人账号信息。",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
            }
            item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "账号状态（只读）") }
            item {
                SettingsCard {
                    SettingsActionRow(
                        title = if (querying) "正在查询" else "查询本人账号状态",
                        summary = "仅读取当前 UIN 的状态和剩余时长；不会提交领取/刷取请求",
                        onClick = {
                            if (!querying) {
                                querying = true
                                queryError = ""
                                status = null
                                val snapshot = settings.accountConfig()
                                val requestGeneration = ++statusRequestGeneration
                                scope.launch {
                                    val outcome = runCatching {
                                        withContext(Dispatchers.IO) {
                                            QQMusicClient().queryZteAccountStatus(snapshot)
                                        }
                                    }
                                    if (requestGeneration == statusRequestGeneration && settings.accountConfig() == snapshot) {
                                        outcome.onSuccess { status = it }
                                            .onFailure { queryError = "查询失败，请检查网络或本人账号参数后重试" }
                                        querying = false
                                    }
                                }
                            }
                        }
                    )
                }
            }
            if (queryError.isNotBlank()) {
                item {
                    SettingsCard {
                        Text(
                            text = "查询失败：$queryError",
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                        )
                    }
                }
            }
            status?.let { result ->
                item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "查询结果") }
                item {
                    SettingsCard {
                        Text(
                            text = "UIN ${maskQQAccount(result.uin)} · UID ${maskQQAccount(result.uid)}",
                            color = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                        InsetDivider()
                        Text(
                            text = "状态：${qqMusicStatusLabel(result.statusCode)}",
                            color = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                        Text(
                            text = "剩余时长：${result.remainSeconds?.let(::formatQQMusicDuration) ?: "--"}",
                            color = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                        Text(
                            text = "权益到期：${result.expireEpochSeconds?.let(::formatQQMusicExpiry) ?: "--"}",
                            color = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                        Text(
                            text = "设备次数：${result.alreadyClaimed?.toString() ?: "--"} / ${result.claimLimit?.toString() ?: "--"} · 可试听：${result.canAudition?.let { if (it) "是" else "否" } ?: "--"}",
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                        Text(
                            text = "视频奖励：${result.videoRewardSeconds?.let(::formatQQMusicDuration) ?: "--"} · 签到奖励：${result.signRewardSeconds?.let(::formatQQMusicDuration) ?: "--"}",
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                        Text(
                            text = "状态查询未成功时不代表账号无权益；结果以 QQ 音乐客户端为准。",
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun maskQQAccount(value: String): String = if (value.length <= 4) value else "••••${value.takeLast(4)}"

private fun formatQQMusicDuration(value: Long): String {
    val seconds = value.coerceAtLeast(0L)
    val days = seconds / 86_400
    val hours = seconds % 86_400 / 3_600
    val minutes = seconds % 3_600 / 60
    return when {
        days > 0 -> "${days}天 ${hours}小时 ${minutes}分"
        hours > 0 -> "${hours}小时 ${minutes}分"
        else -> "${minutes}分 ${seconds % 60}秒"
    }
}

private fun formatQQMusicExpiry(value: Long): String = runCatching {
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(value * 1000L))
}.getOrDefault("--")

private fun qqMusicStatusLabel(code: Int?): String = when (code) {
    1 -> "无畅听权益"
    2 -> "账号正常"
    4 -> "免费畅听不可用"
    5 -> "账号未登录或不存在"
    0 -> "无状态或未查询"
    null -> "未知"
    else -> "状态 $code"
}

@Composable
internal fun SwipeQuoteMiuixPage(
    context: Context,
    provider: FeatureSettingsProvider,
    onBack: () -> Unit
) {
    val sp = remember { YooStorage.preferences(context, SwipeQuoteSettings.PREFS_NAME) }
    val listState = rememberLazyListState()
    val scrollBehavior = MiuixScrollBehavior()

    PageScaffold(
        title = provider.title(),
        largeTitle = provider.title(),
        scrollBehavior = scrollBehavior,
        onBack = onBack
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            state = listState,
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp
            )
        ) {
            item { SmallTitle(text = "引用") }
            item {
                SettingsCard {
                    SwitchRow(
                        sp,
                        SwipeQuoteSettings.KEY_ENABLE,
                        "左滑引用回复",
                        "左滑消息后调用微信原生引用入口",
                        SwipeQuoteSettings.DEFAULT_ENABLE
                    )
                }
            }
            item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "复读触发方式") }
            item {
                SettingsCard {
                    SwitchRow(
                        sp,
                        SwipeQuoteSettings.KEY_REPEAT_ENABLE,
                        "右滑复读",
                        "右滑消息后复读到当前聊天",
                        SwipeQuoteSettings.DEFAULT_REPEAT_ENABLE
                    )
                    InsetDivider()
                    SwitchRow(
                        sp,
                        SwipeQuoteSettings.KEY_REPEAT_MENU_ENABLE,
                        "长按菜单复读",
                        "长按消息后点击 +1 复读到当前聊天",
                        SwipeQuoteSettings.DEFAULT_REPEAT_MENU_ENABLE
                    )
                }
            }
        }
    }
}

@Composable
internal fun GameEmojiMiuixPage(
    context: Context,
    provider: FeatureSettingsProvider,
    onBack: () -> Unit
) {
    val sp = remember { YooStorage.preferences(context, GameEmojiSettings.PREFS_NAME) }
    var fixedResult by remember {
        mutableStateOf(
            sp.getBoolean(
                GameEmojiSettings.KEY_FIXED_RESULT,
                GameEmojiSettings.DEFAULT_FIXED_RESULT
            )
        )
    }
    var pickBeforeSend by remember {
        mutableStateOf(
            sp.getBoolean(
                GameEmojiSettings.KEY_PICK_BEFORE_SEND,
                GameEmojiSettings.DEFAULT_PICK_BEFORE_SEND
            )
        )
    }
    var diceResult by remember {
        mutableStateOf(
            sp.getInt(GameEmojiSettings.KEY_DICE_RESULT, GameEmojiSettings.DEFAULT_DICE_RESULT)
                .coerceIn(1, 6)
        )
    }
    var rpsResult by remember {
        mutableStateOf(
            sp.getInt(GameEmojiSettings.KEY_RPS_RESULT, GameEmojiSettings.DEFAULT_RPS_RESULT)
                .coerceIn(GameEmojiSettings.RPS_SCISSORS, GameEmojiSettings.RPS_PAPER)
        )
    }
    val listState = rememberLazyListState()
    val scrollBehavior = MiuixScrollBehavior()

    PageScaffold(
        title = provider.title(),
        largeTitle = provider.title(),
        scrollBehavior = scrollBehavior,
        bottomBar = { BottomActionBar("返回", onBack) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            state = listState,
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 84.dp
            )
        ) {
            item { SmallTitle(text = "发送方式") }
            item {
                SettingsCard {
                    SwitchRow(
                        checked = fixedResult,
                        title = "使用固定结果",
                        summary = "直接发送下方设置的骰子点数或猜拳结果",
                        onCheckedChange = { checked ->
                            fixedResult = checked
                            if (checked) pickBeforeSend = false
                            sp.edit()
                                .putBoolean(GameEmojiSettings.KEY_FIXED_RESULT, checked)
                                .putBoolean(
                                    GameEmojiSettings.KEY_PICK_BEFORE_SEND,
                                    if (checked) false else pickBeforeSend
                                )
                                .apply()
                        }
                    )
                    InsetDivider()
                    SwitchRow(
                        checked = pickBeforeSend,
                        title = "发送时选择",
                        summary = "每次发送骰子或猜拳前弹出结果选择",
                        onCheckedChange = { checked ->
                            pickBeforeSend = checked
                            if (checked) fixedResult = false
                            sp.edit()
                                .putBoolean(GameEmojiSettings.KEY_PICK_BEFORE_SEND, checked)
                                .putBoolean(
                                    GameEmojiSettings.KEY_FIXED_RESULT,
                                    if (checked) false else fixedResult
                                )
                                .apply()
                        }
                    )
                }
            }
            if (fixedResult) {
                item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "固定结果") }
                item {
                    SettingsCard {
                        PopupChoiceRow(
                            title = "骰子点数",
                            summary = "$diceResult 点",
                            options = (1..6).map { PopupChoice("$it 点", it.toString()) },
                            currentValue = diceResult.toString(),
                            onValueChanged = { value ->
                                val result = value.toIntOrNull()?.takeIf { it in 1..6 }
                                    ?: return@PopupChoiceRow
                                diceResult = result
                                sp.edit().putInt(GameEmojiSettings.KEY_DICE_RESULT, result).apply()
                            },
                            useSettingsRowTypography = true
                        )
                        InsetDivider()
                        PopupChoiceRow(
                            title = "猜拳结果",
                            summary = GameEmojiSettings.rpsLabel(rpsResult),
                            options = listOf(
                                PopupChoice("剪刀", GameEmojiSettings.RPS_SCISSORS.toString()),
                                PopupChoice("石头", GameEmojiSettings.RPS_ROCK.toString()),
                                PopupChoice("布", GameEmojiSettings.RPS_PAPER.toString())
                            ),
                            currentValue = rpsResult.toString(),
                            onValueChanged = { value ->
                                val result = value.toIntOrNull()?.takeIf {
                                    it in GameEmojiSettings.RPS_SCISSORS..GameEmojiSettings.RPS_PAPER
                                } ?: return@PopupChoiceRow
                                rpsResult = result
                                sp.edit().putInt(GameEmojiSettings.KEY_RPS_RESULT, result).apply()
                            },
                            useSettingsRowTypography = true
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ChatTimeStyleMiuixPage(
    context: Context,
    provider: FeatureSettingsProvider,
    onBack: () -> Unit
) {
    val sp = remember { YooStorage.preferences(context, ChatTimeStyleSettings.PREFS_NAME) }
    var enabled by remember {
        mutableStateOf(
            sp.getBoolean(
                ChatTimeStyleSettings.KEY_ENABLE,
                ChatTimeStyleSettings.DEFAULT_ENABLE
            )
        )
    }
    var mode by remember {
        mutableStateOf(
            ChatTimeStyleSettings.normalizeMode(
                sp.getString(ChatTimeStyleSettings.KEY_MODE, ChatTimeStyleSettings.DEFAULT_MODE)
            )
        )
    }
    var timeFormat by remember {
        mutableStateOf(
            sp.getString(
                ChatTimeStyleSettings.KEY_TIME_FORMAT,
                ChatTimeStyleSettings.DEFAULT_TIME_FORMAT
            ).orEmpty().ifBlank { ChatTimeStyleSettings.DEFAULT_TIME_FORMAT }
        )
    }
    val listState = rememberLazyListState()
    val scrollBehavior = MiuixScrollBehavior()

    PageScaffold(
        title = provider.title(),
        largeTitle = provider.title(),
        scrollBehavior = scrollBehavior,
        bottomBar = { BottomActionBar("返回", onBack) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            state = listState,
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 84.dp
            )
        ) {
            item { SmallTitle(text = "聊天时间") }
            item {
                SettingsCard {
                    SwitchRow(
                        checked = enabled,
                        title = "启用会话时间样式",
                        summary = "关闭后完全交给微信原生处理",
                        onCheckedChange = {
                            enabled = it
                            sp.edit().putBoolean(ChatTimeStyleSettings.KEY_ENABLE, it).apply()
                        }
                    )
                    if (enabled) {
                        InsetDivider()
                        PopupChoiceRow(
                            title = "显示方式",
                            summary = chatTimeModeLabel(mode),
                            options = chatTimeModeChoices(),
                            currentValue = mode,
                            onValueChanged = {
                                mode = ChatTimeStyleSettings.normalizeMode(it)
                                sp.edit().putString(ChatTimeStyleSettings.KEY_MODE, mode).apply()
                            },
                            useSettingsRowTypography = true
                        )
                        if (mode == ChatTimeStyleSettings.MODE_CUSTOM ||
                            mode == ChatTimeStyleSettings.MODE_EVERY
                        ) {
                            InsetDivider()
                            InputRow(
                                title = "时间格式",
                                summary = "例如 yyyy-MM-dd HH:mm:ss",
                                value = timeFormat,
                                onValueChange = {
                                    timeFormat = it
                                    sp.edit()
                                        .putString(ChatTimeStyleSettings.KEY_TIME_FORMAT, it)
                                        .apply()
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun chatTimeModeChoices(): List<PopupChoice<String>> = listOf(
    PopupChoice("微信原样", ChatTimeStyleSettings.MODE_ORIGINAL),
    PopupChoice("自定义", ChatTimeStyleSettings.MODE_CUSTOM),
    PopupChoice("每条消息都显示", ChatTimeStyleSettings.MODE_EVERY),
    PopupChoice("隐藏", ChatTimeStyleSettings.MODE_HIDDEN)
)

internal fun chatTimeModeLabel(mode: String): String = when (mode) {
    ChatTimeStyleSettings.MODE_CUSTOM -> "自定义格式（微信原生间隔）"
    ChatTimeStyleSettings.MODE_EVERY -> "每条消息都显示时间"
    ChatTimeStyleSettings.MODE_HIDDEN -> "隐藏微信原生聊天时间"
    else -> "保持微信原样（间隔显示）"
}

@Composable
internal fun ScheduledTaskMiuixPage(
    context: Context,
    provider: FeatureSettingsProvider,
    onBack: () -> Unit
) {
    val settings = remember { ScheduledTaskSettings(context) }
    var route by remember { mutableStateOf<ScheduledTaskRoute>(ScheduledTaskRoute.Main) }
    var tasks by remember { mutableStateOf(settings.tasks()) }
    var draft by remember { mutableStateOf(ScheduledTaskSettings.newDraft()) }
    var editingTaskId by remember { mutableStateOf<String?>(null) }
    val mainListState = rememberLazyListState()
    val editorListState = rememberLazyListState()

    fun reloadTasks() {
        tasks = settings.tasks()
    }

    fun persistTasks(next: List<ScheduledTaskItem>) {
        settings.saveTasks(next)
        reloadTasks()
        ScheduledTaskRuntimeCoordinator.reload()
    }

    fun saveDraft(closeAfterSave: Boolean = true): Boolean {
        if (!ScheduledTaskSettings.isSupportedTask(draft)) {
            Toast.makeText(context, "定时任务配置无效", Toast.LENGTH_SHORT).show()
            return false
        }
        var target = ScheduledTaskSettings.normalizeForSave(draft)
        val now = System.currentTimeMillis()
        val normalizedItems = if (target.targetType == ScheduledTaskSettings.TARGET_MOMENTS) {
            ScheduledTaskSettings.normalizedMomentsItems(target)
        } else {
            ScheduledTaskSettings.normalizedItems(target)
        }
        val momentsError = if (target.targetType == ScheduledTaskSettings.TARGET_MOMENTS) {
            ScheduledTaskSettings.momentsValidationError(target)
        } else {
            null
        }
        val channelError = if (
            target.targetType == ScheduledTaskSettings.TARGET_CHAT &&
            target.sendChannel == ScheduledTaskSettings.SEND_CHANNEL_OFFICIAL
        ) {
            if (normalizedItems.all { it.type == ScheduledTaskSettings.TYPE_SELECTED_MESSAGE }) {
                val snapshots = normalizedItems.mapNotNull { SelectedMessageSnapshot.decode(it.value) }
                if (snapshots.size != normalizedItems.size) {
                    "定时转发消息快照无效"
                } else {
                    SelectedMessagesRuntimeCoordinator.snapshotValidationError(
                        target.sendChannel,
                        snapshots
                    )
                }
            } else {
                SelectedMessagesRuntimeCoordinator.validationError(target.sendChannel, normalizedItems)
            }
        } else {
            null
        }
        val planTimes = ScheduledTaskSettings.normalizedPlanTimes(target)
        val error = when {
            momentsError != null -> momentsError
            target.targetType == ScheduledTaskSettings.TARGET_CHAT && target.targetIds.isEmpty() -> "请选择发送对象"
            normalizedItems.isEmpty() -> "请配置发送内容"
            channelError != null -> channelError
            planTimes.isEmpty() -> "请添加计划时间"
            target.repeatType == ScheduledTaskSettings.REPEAT_WEEKLY && target.repeatDays.isEmpty() -> "请选择每周重复日期"
            target.repeatType == ScheduledTaskSettings.REPEAT_NONE && planTimes.any { it <= now } -> "计划时间需要晚于当前时间"
            else -> null
        }
        if (error != null) {
            Toast.makeText(context, error, Toast.LENGTH_SHORT).show()
            return false
        }
        if (target.repeatType != ScheduledTaskSettings.REPEAT_NONE) {
            val nextPlanTimes = planTimes.map { planTime ->
                ScheduledTaskSettings.resolveNextPlanTime(
                    planTime,
                    target.repeatType,
                    target.repeatDays,
                    now
                )
            }.filter { it > 0L }
            if (nextPlanTimes.isEmpty()) {
                Toast.makeText(context, "无法计算下次执行时间", Toast.LENGTH_SHORT).show()
                return false
            }
            target = updateScheduledTaskPlanTimes(target, nextPlanTimes)
        }
        val nextTasks = tasks.filterNot { it.id == target.id } + target
        persistTasks(nextTasks)
        draft = target
        if (closeAfterSave) {
            route = ScheduledTaskRoute.Main
        }
        Toast.makeText(context, "任务已保存", Toast.LENGTH_SHORT).show()
        return true
    }

    SettingsRouteTransition(
        targetState = route,
        label = "ScheduledTaskRoute",
        depthOf = { it.depth() }
    ) { currentRoute ->
        when (currentRoute) {
            ScheduledTaskRoute.Main -> {
                ScheduledTaskMainPage(
                    provider = provider,
                    tasks = tasks,
                    listState = mainListState,
                    onBack = onBack,
                    onAdd = {
                        editingTaskId = null
                        draft = ScheduledTaskSettings.newDraft()
                        route = ScheduledTaskRoute.Editor
                    },
                    onEdit = { task ->
                        editingTaskId = task.id
                        draft = task
                        route = ScheduledTaskRoute.Editor
                    }
                )
            }
            ScheduledTaskRoute.Editor -> {
                ScheduledTaskEditorPage(
                    context = context,
                    task = draft,
                    isEditing = editingTaskId != null,
                    listState = editorListState,
                    onBack = { route = ScheduledTaskRoute.Main },
                    onTaskChange = { draft = it },
                    onPickTargets = { route = ScheduledTaskRoute.ContactPicker },
                    onPickFiles = { itemIndex, itemType ->
                        val activity = context as? Activity
                        if (activity == null) {
                            Toast.makeText(context, "当前页面无法打开文件选择器", Toast.LENGTH_SHORT).show()
                        } else {
                            val momentsLimit = if (draft.targetType == ScheduledTaskSettings.TARGET_MOMENTS) {
                                when (itemType) {
                                    ScheduledTaskSettings.TYPE_IMAGE -> 9
                                    ScheduledTaskSettings.TYPE_VIDEO -> 1
                                    else -> null
                                }
                            } else null
                            ScheduledTaskFilePickerBridge.launch(activity, itemType, maxItems = momentsLimit) { paths ->
                                draft = if (draft.targetType == ScheduledTaskSettings.TARGET_MOMENTS) {
                                    updateScheduledTaskMomentsMedia(draft, itemType, paths)
                                } else {
                                    updateScheduledTaskMediaItem(draft, itemIndex, itemType, paths)
                                }
                            }
                        }
                    },
                    onPickFavorite = { itemIndex ->
                        scheduledTaskEditableItems(draft).getOrNull(itemIndex)?.let { item ->
                            route = ScheduledTaskRoute.FavoritePicker(
                                itemIndex,
                                FavoritePickerRequest(
                                    title = scheduledTaskPickerTitle(item.type),
                                    existingValue = item.value,
                                    onValue = { value ->
                                        draft = updateScheduledTaskContentItemValue(draft, itemIndex, value)
                                    },
                                    multiSelect = false,
                                    delimiter = "|",
                                    useHomeSearchStyle = true
                                )
                            )
                        }
                    },
                    onSave = { saveDraft() },
                    onDelete = if (editingTaskId == null) {
                        null
                    } else {
                        {
                            persistTasks(tasks.filterNot { it.id == draft.id })
                            route = ScheduledTaskRoute.Main
                            Toast.makeText(context, "任务已删除", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onExecuteNow = if (editingTaskId == null) {
                        null
                    } else {
                        {
                            if (saveDraft(closeAfterSave = false)) {
                                if (ScheduledTaskRuntimeCoordinator.executeNow(draft.id)) {
                                    Toast.makeText(context, "任务已加入立即执行队列", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, "立即执行失败", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                )
            }
            ScheduledTaskRoute.ContactPicker -> {
                val official = draft.sendChannel == ScheduledTaskSettings.SEND_CHANNEL_OFFICIAL
                ContactPickerPage(
                    context = context,
                    request = ContactPickerRequest(
                        title = if (official) "选择原生群发好友" else "选择发送对象",
                        mode = if (official) ContactPickerMode.FRIENDS else ContactPickerMode.ALL_CHATS,
                        multiSelect = true,
                        existingValue = formatIds(draft.targetIds),
                        onValue = {},
                        enableLabels = true,
                        useHomeSearchStyle = true
                    ),
                    onBack = { route = ScheduledTaskRoute.Editor },
                    onConfirm = { selected ->
                        draft = draft.copy(targetIds = selected.map { it.id })
                        route = ScheduledTaskRoute.Editor
                    }
                )
            }
            is ScheduledTaskRoute.FavoritePicker -> {
                FavoritePickerPage(
                    request = currentRoute.request,
                    onBack = { route = ScheduledTaskRoute.Editor }
                )
            }
        }
    }
}

@Composable
internal fun ScheduledTaskMainPage(
    provider: FeatureSettingsProvider,
    tasks: List<ScheduledTaskItem>,
    listState: LazyListState,
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onEdit: (ScheduledTaskItem) -> Unit
) {
    val scrollBehavior = MiuixScrollBehavior()
    PageScaffold(
        title = provider.title(),
        largeTitle = provider.title(),
        scrollBehavior = scrollBehavior,
        onBack = onBack
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            state = listState,
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp
            )
        ) {
            item {
                SmallTitle(
                    text = if (tasks.isEmpty()) "任务列表(0)" else "任务列表(${tasks.size})"
                )
            }
            if (tasks.isEmpty()) {
                item {
                    SettingsCard {
                        EmptyText("还没有任务，点击下方加号创建定时任务。")
                    }
                }
            } else {
                tasks.forEach { task ->
                    item {
                        SettingsCard {
                            SettingsActionRow(
                                scheduledTaskTitle(task),
                                scheduledTaskSummary(task)
                            ) {
                                onEdit(task)
                            }
                        }
                    }
                }
            }
            item {
                ScheduledTaskAddButton(onClick = onAdd)
            }
        }
    }
}

@Composable
private fun ScheduledTaskAddButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier.size(56.dp)
                .clip(CircleShape)
                .background(MiuixTheme.colorScheme.secondaryVariant)
                .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
                .semantics { contentDescription = "新增任务" },
            contentAlignment = Alignment.Center
        ) {
            val plusColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
            Canvas(Modifier.size(22.dp)) {
                val stroke = 2.dp.toPx()
                val center = Offset(size.width / 2f, size.height / 2f)
                val radius = size.minDimension * 0.34f
                drawLine(
                    color = plusColor,
                    start = Offset(center.x - radius, center.y),
                    end = Offset(center.x + radius, center.y),
                    strokeWidth = stroke,
                    cap = androidx.compose.ui.graphics.StrokeCap.Round
                )
                drawLine(
                    color = plusColor,
                    start = Offset(center.x, center.y - radius),
                    end = Offset(center.x, center.y + radius),
                    strokeWidth = stroke,
                    cap = androidx.compose.ui.graphics.StrokeCap.Round
                )
            }
        }
    }
}

@Composable
internal fun ScheduledTaskEditorPage(
    context: Context,
    task: ScheduledTaskItem,
    isEditing: Boolean,
    listState: LazyListState,
    onBack: () -> Unit,
    onTaskChange: (ScheduledTaskItem) -> Unit,
    onPickTargets: () -> Unit,
    onPickFiles: (Int, Int) -> Unit,
    onPickFavorite: (Int) -> Unit,
    onSave: () -> Unit,
    onDelete: (() -> Unit)?,
    onExecuteNow: (() -> Unit)?
) {
    val scrollBehavior = MiuixScrollBehavior()
    PageScaffold(
        title = if (isEditing) "编辑任务" else "新增任务",
        largeTitle = if (isEditing) "编辑任务" else "新增任务",
        scrollBehavior = scrollBehavior,
        onBack = onBack,
        floatingActions = {
            PageActionColumn(
                primaryText = "保存任务",
                onPrimaryClick = onSave,
                secondaryText = onExecuteNow?.let { "立即执行" },
                onSecondaryClick = onExecuteNow,
                middleText = onDelete?.let { "删除任务" },
                onMiddleClick = onDelete
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            state = listState,
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp
            )
        ) {
            item { SmallTitle(text = "备注") }
            item {
                SettingsCard {
                    InputRow(
                        title = "任务备注",
                        summary = "用于在任务列表区分任务，可留空",
                        value = task.remark,
                        useSecondaryVariantSurface = true,
                        useSettingsRowTypography = true,
                        onValueChange = { onTaskChange(task.copy(remark = it)) }
                    )
                }
            }
            item { SmallTitle(text = "任务目标") }
            item {
                SettingsCard {
                    PopupChoiceRow(
                        title = "发送到",
                        summary = scheduledTaskTargetTypeLabel(task.targetType),
                        options = scheduledTaskTargetTypeChoices(),
                        currentValue = task.targetType.toString(),
                        useSettingsRowTypography = true,
                        onValueChanged = { value ->
                            val targetType = value.toIntOrNull() ?: return@PopupChoiceRow
                            if (ScheduledTaskSettings.targetTypeIsValid(targetType)) {
                                onTaskChange(switchScheduledTaskTarget(task, targetType))
                            }
                        }
                    )
                    if (task.targetType == ScheduledTaskSettings.TARGET_CHAT) {
                        InsetDivider()
                        PopupChoiceRow(
                            title = "发送通道",
                            summary = scheduledTaskSendChannelLabel(task.sendChannel),
                            options = scheduledTaskSendChannelChoices(),
                            currentValue = task.sendChannel.toString(),
                            useSettingsRowTypography = true,
                            onValueChanged = { value ->
                                val channel = value.toIntOrNull()
                                    ?.takeIf { ScheduledTaskSettings.sendChannelIsValid(it) }
                                    ?: ScheduledTaskSettings.SEND_CHANNEL_MODULE
                                onTaskChange(
                                    task.copy(
                                        sendChannel = channel,
                                        targetIds = if (channel == task.sendChannel) {
                                            task.targetIds
                                        } else {
                                            emptyList()
                                        }
                                    )
                                )
                            }
                        )
                        InsetDivider()
                        SettingsActionRow(
                            if (task.sendChannel == ScheduledTaskSettings.SEND_CHANNEL_OFFICIAL) {
                                "选择好友"
                            } else {
                                "选择聊天"
                            },
                            scheduledTaskTargetSummary(task.targetIds)
                        ) {
                            onPickTargets()
                        }
                    }
                }
            }
            item {
                SmallTitle(
                    modifier = Modifier.padding(top = 10.dp),
                    text = if (task.targetType == ScheduledTaskSettings.TARGET_MOMENTS) "朋友圈内容" else "发送内容"
                )
            }
            item {
                SettingsCard {
                    if (task.targetType == ScheduledTaskSettings.TARGET_MOMENTS) {
                        ScheduledTaskMomentsContentRows(
                            task = task,
                            onTaskChange = onTaskChange,
                            onPickFiles = onPickFiles
                        )
                    } else {
                        ScheduledTaskChatContentRows(
                            task = task,
                            onTaskChange = onTaskChange,
                            onPickFiles = onPickFiles,
                            onPickFavorite = onPickFavorite,
                            massSendOnly = task.sendChannel == ScheduledTaskSettings.SEND_CHANNEL_OFFICIAL,
                            useSettingsRowTypography = true
                        )
                    }
                }
            }
            item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "执行计划") }
            item {
                SettingsCard {
                    val planTimes = ScheduledTaskSettings.normalizedPlanTimes(task)
                    planTimes.forEachIndexed { index, planTime ->
                        if (index > 0) InsetDivider()
                        SettingsActionRow("计划时间 ${index + 1}", scheduledTaskTimeText(planTime)) {
                            val activity = context as? Activity
                            if (activity == null) {
                                Toast.makeText(context, "当前页面无法打开时间选择器", Toast.LENGTH_SHORT).show()
                            } else {
                                showScheduledTaskTimeActionPicker(
                                    activity = activity,
                                    canDelete = planTimes.size > 1,
                                    onEdit = {
                                        showScheduledTaskDateTimePicker(activity, planTime) { picked ->
                                            val next = planTimes.toMutableList().apply { set(index, picked) }
                                            onTaskChange(updateScheduledTaskPlanTimes(task, next))
                                        }
                                    },
                                    onDelete = {
                                        onTaskChange(
                                            updateScheduledTaskPlanTimes(
                                                task,
                                                planTimes.filterIndexed { currentIndex, _ -> currentIndex != index }
                                            )
                                        )
                                    }
                                )
                            }
                        }
                    }
                    InsetDivider()
                    SettingsActionRow("新增计划时间", "同一任务可在多个时间分别执行") {
                        val activity = context as? Activity
                        if (activity == null) {
                            Toast.makeText(context, "当前页面无法打开时间选择器", Toast.LENGTH_SHORT).show()
                        } else {
                            val initialTime = planTimes.lastOrNull()
                                ?.let { it + 5 * 60 * 1000L }
                                ?: (System.currentTimeMillis() + 5 * 60 * 1000L)
                            showScheduledTaskDateTimePicker(activity, initialTime) { picked ->
                                onTaskChange(updateScheduledTaskPlanTimes(task, planTimes + picked))
                            }
                        }
                    }
                    InsetDivider()
                    PopupChoiceRow(
                        title = "重复方式",
                        summary = scheduledTaskRepeatLabel(task.repeatType),
                        options = scheduledTaskRepeatChoices(),
                        currentValue = task.repeatType.toString(),
                        useSettingsRowTypography = true,
                        onValueChanged = { value ->
                            val repeatType = value.toIntOrNull() ?: ScheduledTaskSettings.REPEAT_NONE
                            onTaskChange(
                                task.copy(
                                    repeatType = repeatType,
                                    repeatDays = if (repeatType == ScheduledTaskSettings.REPEAT_WEEKLY) {
                                        task.repeatDays.ifEmpty { setOf(Calendar.MONDAY) }
                                    } else {
                                        emptySet()
                                    }
                                )
                            )
                        }
                    )
                    if (task.repeatType == ScheduledTaskSettings.REPEAT_WEEKLY) {
                        InsetDivider()
                        ScheduledTaskWeekdayRow(task.repeatDays) { day ->
                            val next = if (task.repeatDays.contains(day)) {
                                task.repeatDays - day
                            } else {
                                task.repeatDays + day
                            }
                            onTaskChange(task.copy(repeatDays = next))
                        }
                    }
                    InsetDivider()
                    SwitchRow(
                        checked = task.sendOnTimeout,
                        title = "超时补发",
                        summary = "微信进程错过执行时间后，恢复时自动补发"
                    ) {
                        onTaskChange(task.copy(sendOnTimeout = it))
                    }
                }
            }
            if (
                task.targetType == ScheduledTaskSettings.TARGET_CHAT &&
                task.sendChannel == ScheduledTaskSettings.SEND_CHANNEL_MODULE
            ) {
                item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "发送节奏") }
                item {
                    SettingsCard {
                        NumberInputRow(
                            title = "聊天间隔",
                            summary = "单位秒，多个聊天之间的等待时间",
                            value = task.intervalSeconds.toString(),
                            useSecondaryVariantSurface = true,
                            useSettingsRowTypography = true
                        ) {
                            onTaskChange(task.copy(intervalSeconds = it.toIntOrNull()?.coerceIn(0, 3600) ?: 0))
                        }
                        if (scheduledTaskHasOrderedItems(task)) {
                            InsetDivider()
                            NumberInputRow(
                                title = scheduledTaskItemIntervalTitle(),
                                summary = "单位秒，同一聊天连续发送的等待时间",
                                value = task.mediaIntervalSeconds.toString(),
                                useSecondaryVariantSurface = true,
                                useSettingsRowTypography = true
                            ) {
                                onTaskChange(task.copy(mediaIntervalSeconds = it.toIntOrNull()?.coerceIn(0, 3600) ?: 0))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScheduledTaskInfoRow(label: String, summary: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            color = MiuixTheme.colorScheme.onSurface,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = summary,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            fontSize = 12.sp
        )
    }
}

@Composable
internal fun ScheduledTaskWeekdayRow(
    selectedDays: Set<Int>,
    onToggle: (Int) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        scheduledTaskWeekdayOptions().forEach { (day, label) ->
            ContactFilterChip(
                text = label,
                selected = selectedDays.contains(day),
                onClick = { onToggle(day) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
internal fun ScheduledTaskChatContentRows(
    task: ScheduledTaskItem,
    onTaskChange: (ScheduledTaskItem) -> Unit,
    onPickFiles: (Int, Int) -> Unit,
    onPickFavorite: (Int) -> Unit,
    massSendOnly: Boolean = false,
    useSettingsRowTypography: Boolean = false
) {
    val items = scheduledTaskEditableItems(task)
    items.forEachIndexed { index, item ->
        if (index > 0) InsetDivider()
        if (item.type == ScheduledTaskSettings.TYPE_SELECTED_MESSAGE) {
            ScheduledTaskInfoRow(
                label = if (items.size == 1) "发送类型" else "发送类型 ${index + 1}",
                summary = scheduledTaskTypeLabel(item.type)
            )
            InsetDivider()
            ScheduledTaskInfoRow(
                label = "消息",
                summary = SelectedMessageSnapshot.decode(item.value)?.label() ?: "不可用"
            )
        } else {
            PopupChoiceRow(
                title = if (items.size == 1) "发送类型" else "发送类型 ${index + 1}",
                summary = if (massSendOnly) {
                    selectedMessagesContentTypeLabel(item.type)
                } else {
                    scheduledTaskTypeLabel(item.type)
                },
                options = if (massSendOnly) selectedMessagesContentTypeChoices() else scheduledTaskTypeChoices(),
                currentValue = item.type.toString(),
                useSettingsRowTypography = useSettingsRowTypography,
                onValueChanged = { value ->
                    val type = value.toIntOrNull() ?: if (massSendOnly) {
                        ScheduledTaskSettings.TYPE_TEXT
                    } else {
                        ScheduledTaskSettings.TYPE_TEXT
                    }
                    onTaskChange(updateScheduledTaskContentItemType(task, index, type))
                }
            )
            InsetDivider()
        }
        if (item.type != ScheduledTaskSettings.TYPE_SELECTED_MESSAGE && scheduledTaskUsesText(item.type)) {
            VariableInputRow(
                title = if (massSendOnly && item.type == ScheduledTaskSettings.TYPE_XML) {
                    "视频号内容"
                } else {
                    scheduledTaskContentTitle(item.type)
                },
                summary = if (item.type == ScheduledTaskSettings.TYPE_XML) {
                    if (massSendOnly) "输入视频号分享消息 XML" else "输入 <msg><appmsg>...</appmsg></msg>"
                } else {
                    "输入要发送的内容"
                },
                value = item.value,
                variables = if (massSendOnly) emptyList() else scheduledTaskTemplateVariables,
                minLines = 1,
                useSettingsRowTypography = true
            ) {
                onTaskChange(updateScheduledTaskContentItemValue(task, index, it))
            }
        } else if (item.type != ScheduledTaskSettings.TYPE_SELECTED_MESSAGE &&
            item.type == ScheduledTaskSettings.TYPE_FAVORITE
        ) {
            SettingsActionRow(scheduledTaskPickerTitle(item.type), favoriteSummary(item.value)) {
                onPickFavorite(index)
            }
            if (item.value.isNotBlank()) {
                InsetDivider()
                SettingsActionRow("清空收藏", "移除当前收藏") {
                    onTaskChange(updateScheduledTaskContentItemValue(task, index, ""))
                }
            }
        } else if (item.type != ScheduledTaskSettings.TYPE_SELECTED_MESSAGE) {
            SettingsActionRow("选择文件", scheduledTaskMediaSummary(item.type, listOf(item.value))) {
                onPickFiles(index, item.type)
            }
            if (item.value.isNotBlank()) {
                InsetDivider()
                SettingsActionRow("清空文件", "移除当前文件") {
                    onTaskChange(updateScheduledTaskContentItemValue(task, index, ""))
                }
            }
        }
        if (items.size > 1) {
            InsetDivider()
            SettingsActionRow("删除本条", "移除第 ${index + 1} 条内容") {
                onTaskChange(removeScheduledTaskContentItem(task, index))
            }
        }
    }
    if (items.none { it.type == ScheduledTaskSettings.TYPE_SELECTED_MESSAGE }) {
        InsetDivider()
        SettingsActionRow("新增内容", "添加一条按顺序发送的内容") {
            onTaskChange(
                appendScheduledTaskContentItem(
                    task,
                    ScheduledTaskSettings.TYPE_TEXT
                )
            )
        }
    }
}

@Composable
internal fun ScheduledTaskMomentsContentRows(
    task: ScheduledTaskItem,
    onTaskChange: (ScheduledTaskItem) -> Unit,
    onPickFiles: (Int, Int) -> Unit
) {
    val items = scheduledTaskEditableItems(task)
    val text = items.firstOrNull { it.type == ScheduledTaskSettings.TYPE_TEXT }?.value.orEmpty()
    val images = items.filter { it.type == ScheduledTaskSettings.TYPE_IMAGE }.map { it.value }
    val video = items.firstOrNull { it.type == ScheduledTaskSettings.TYPE_VIDEO }?.value.orEmpty()
    val type = task.momentsType.takeIf { ScheduledTaskSettings.momentsTypeIsValid(it) }
        ?: ScheduledTaskSettings.MOMENTS_TEXT

    PopupChoiceRow(
        title = "朋友圈形式",
        summary = scheduledTaskMomentsTypeLabel(type),
        options = scheduledTaskMomentsTypeChoices(),
        currentValue = type.toString(),
        useSettingsRowTypography = true,
        onValueChanged = { value ->
            val nextType = value.toIntOrNull()
                ?.takeIf { ScheduledTaskSettings.momentsTypeIsValid(it) }
                ?: return@PopupChoiceRow
            val nextTask = task.copy(
                targetType = ScheduledTaskSettings.TARGET_MOMENTS,
                momentsType = nextType,
                sendChannel = ScheduledTaskSettings.SEND_CHANNEL_MODULE,
                targetIds = emptyList()
            )
            val permitted = when (nextType) {
                ScheduledTaskSettings.MOMENTS_TEXT -> setOf(ScheduledTaskSettings.TYPE_TEXT)
                ScheduledTaskSettings.MOMENTS_TEXT_IMAGE -> setOf(
                    ScheduledTaskSettings.TYPE_TEXT, ScheduledTaskSettings.TYPE_IMAGE
                )
                ScheduledTaskSettings.MOMENTS_TEXT_VIDEO -> setOf(
                    ScheduledTaskSettings.TYPE_TEXT, ScheduledTaskSettings.TYPE_VIDEO
                )
                ScheduledTaskSettings.MOMENTS_IMAGE -> setOf(ScheduledTaskSettings.TYPE_IMAGE)
                ScheduledTaskSettings.MOMENTS_VIDEO -> setOf(ScheduledTaskSettings.TYPE_VIDEO)
                else -> emptySet()
            }
            onTaskChange(withScheduledTaskMomentsItems(
                nextTask,
                scheduledTaskEditableItems(task).filter { it.type in permitted }
            ))
        }
    )
    InsetDivider()
    if (type in setOf(ScheduledTaskSettings.MOMENTS_TEXT,
            ScheduledTaskSettings.MOMENTS_TEXT_IMAGE, ScheduledTaskSettings.MOMENTS_TEXT_VIDEO)) {
        InputRow(
            title = "朋友圈文字",
            summary = "输入要发布的文字",
            value = text,
            minLines = 1,
            useSecondaryVariantSurface = true,
            useSettingsRowTypography = true,
            onValueChange = { onTaskChange(updateScheduledTaskMomentsText(task, it)) }
        )
        InsetDivider()
    }
    if (type in setOf(ScheduledTaskSettings.MOMENTS_TEXT_IMAGE, ScheduledTaskSettings.MOMENTS_IMAGE)) {
        SettingsActionRow("选择朋友圈图片", scheduledTaskMediaSummary(ScheduledTaskSettings.TYPE_IMAGE, images)) {
            onPickFiles(-1, ScheduledTaskSettings.TYPE_IMAGE)
        }
        if (images.isNotEmpty()) {
            InsetDivider()
            SettingsActionRow("清空朋友圈图片", "移除已选择的 ${images.size} 张图片") {
                onTaskChange(removeScheduledTaskMomentsMedia(task, ScheduledTaskSettings.TYPE_IMAGE))
            }
        }
        InsetDivider()
    }
    if (type in setOf(ScheduledTaskSettings.MOMENTS_TEXT_VIDEO, ScheduledTaskSettings.MOMENTS_VIDEO)) {
        SettingsActionRow("选择朋友圈视频", scheduledTaskMediaSummary(ScheduledTaskSettings.TYPE_VIDEO, listOf(video))) {
            onPickFiles(-1, ScheduledTaskSettings.TYPE_VIDEO)
        }
        if (video.isNotBlank()) {
            InsetDivider()
            SettingsActionRow("清空朋友圈视频", "移除已选择的视频") {
                onTaskChange(removeScheduledTaskMomentsMedia(task, ScheduledTaskSettings.TYPE_VIDEO))
            }
        }
        InsetDivider()
    }
    ScheduledTaskInfoRow("自动发布", "到达计划时间后自动提交朋友圈发布；重复计划会再次发布")
    InsetDivider()
    ScheduledTaskInfoRow("可见范围", "本任务不单独设置，按微信发布通道默认行为处理")
}

internal fun scheduledTaskUsesText(type: Int): Boolean {
    return ScheduledTaskSettings.scheduledTypeUsesText(type)
}

internal fun scheduledTaskEditableItems(task: ScheduledTaskItem): List<ScheduledTaskContentItem> {
    if (!ScheduledTaskSettings.targetTypeIsValid(task.targetType)) return emptyList()
    if (task.targetType == ScheduledTaskSettings.TARGET_MOMENTS) {
        return ScheduledTaskSettings.normalizedMomentsItems(task).ifEmpty {
            listOf(ScheduledTaskContentItem(ScheduledTaskSettings.TYPE_TEXT, ""))
        }
    }
    return task.items.ifEmpty {
        if (scheduledTaskUsesText(task.type)) {
            val contents = task.contentItems.ifEmpty { listOf(task.content) }
            contents.map { ScheduledTaskContentItem(task.type, it) }
        } else {
            task.mediaPaths.map { ScheduledTaskContentItem(task.type, it) }
        }
    }.ifEmpty {
        listOf(ScheduledTaskContentItem(ScheduledTaskSettings.TYPE_TEXT, ""))
    }.mapNotNull {
        if (ScheduledTaskSettings.scheduledTypeIsValid(it.type)) it else null
    }
}

internal fun updateScheduledTaskContentItemType(
    task: ScheduledTaskItem,
    index: Int,
    type: Int
): ScheduledTaskItem {
    if (!ScheduledTaskSettings.scheduledTypeIsValid(type)) return task
    val items = scheduledTaskEditableItems(task).toMutableList()
    if (index !in items.indices) return task
    val previous = items[index]
    val keepValue = previous.type == type ||
        (
            scheduledTaskUsesText(previous.type) == scheduledTaskUsesText(type) &&
                previous.type != ScheduledTaskSettings.TYPE_FAVORITE &&
                type != ScheduledTaskSettings.TYPE_FAVORITE
            )
    items[index] = ScheduledTaskContentItem(type, if (keepValue) previous.value else "")
    return task.copy(items = items)
}

internal fun updateScheduledTaskContentItemValue(
    task: ScheduledTaskItem,
    index: Int,
    value: String
): ScheduledTaskItem {
    val items = scheduledTaskEditableItems(task).toMutableList()
    if (index !in items.indices) return task
    items[index] = items[index].copy(value = value)
    return task.copy(items = items)
}

internal fun updateScheduledTaskMediaItem(
    task: ScheduledTaskItem,
    index: Int,
    type: Int,
    paths: List<String>
): ScheduledTaskItem {
    val nextPaths = paths.map { it.trim() }.filter { it.isNotBlank() }.distinct()
    if (nextPaths.isEmpty()) return task
    val items = scheduledTaskEditableItems(task).toMutableList()
    if (index !in items.indices) return task
    items[index] = ScheduledTaskContentItem(type, nextPaths.first())
    nextPaths.drop(1).forEachIndexed { offset, path ->
        items.add(index + 1 + offset, ScheduledTaskContentItem(type, path))
    }
    return task.copy(items = items)
}

internal fun switchScheduledTaskTarget(task: ScheduledTaskItem, targetType: Int): ScheduledTaskItem {
    if (!ScheduledTaskSettings.targetTypeIsValid(targetType) || targetType == task.targetType) return task
    return task.copy(
        targetType = targetType,
        type = ScheduledTaskSettings.TYPE_TEXT,
        content = "",
        contentItems = emptyList(),
        mediaPaths = emptyList(),
        targetIds = emptyList(),
        items = listOf(ScheduledTaskContentItem(ScheduledTaskSettings.TYPE_TEXT, "")),
        momentsType = ScheduledTaskSettings.MOMENTS_TEXT,
        sendChannel = ScheduledTaskSettings.SEND_CHANNEL_MODULE
    )
}

internal fun updateScheduledTaskMomentsText(task: ScheduledTaskItem, value: String): ScheduledTaskItem {
    if (!ScheduledTaskSettings.isSupportedMomentsTask(task)) return task
    val items = scheduledTaskEditableItems(task).toMutableList()
    val textIndex = items.indexOfFirst { it.type == ScheduledTaskSettings.TYPE_TEXT }
    if (textIndex >= 0) {
        items[textIndex] = items[textIndex].copy(value = value)
    } else {
        items.add(0, ScheduledTaskContentItem(ScheduledTaskSettings.TYPE_TEXT, value))
    }
    return withScheduledTaskMomentsItems(task, items)
}

internal fun updateScheduledTaskMomentsMedia(
    task: ScheduledTaskItem,
    type: Int,
    paths: List<String>
): ScheduledTaskItem {
    if (!ScheduledTaskSettings.isSupportedMomentsTask(task)) return task
    if (type != ScheduledTaskSettings.TYPE_IMAGE && type != ScheduledTaskSettings.TYPE_VIDEO) return task
    val limit = if (type == ScheduledTaskSettings.TYPE_IMAGE) 9 else 1
    val selected = paths.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(limit)
    if (selected.isEmpty()) return task
    val items = scheduledTaskEditableItems(task).filterNot { it.type == type }.toMutableList()
    items += selected.map { ScheduledTaskContentItem(type, it) }
    return withScheduledTaskMomentsItems(task, items)
}

internal fun removeScheduledTaskMomentsMedia(task: ScheduledTaskItem, type: Int): ScheduledTaskItem {
    if (!ScheduledTaskSettings.isSupportedMomentsTask(task)) return task
    if (type != ScheduledTaskSettings.TYPE_IMAGE && type != ScheduledTaskSettings.TYPE_VIDEO) return task
    return withScheduledTaskMomentsItems(
        task,
        scheduledTaskEditableItems(task).filterNot { it.type == type }
    )
}

private fun withScheduledTaskMomentsItems(
    task: ScheduledTaskItem,
    items: List<ScheduledTaskContentItem>
): ScheduledTaskItem {
    val textItems = items.filter { it.type == ScheduledTaskSettings.TYPE_TEXT }
    val mediaItems = items.filter {
        it.type == ScheduledTaskSettings.TYPE_IMAGE || it.type == ScheduledTaskSettings.TYPE_VIDEO
    }
    return task.copy(
        type = items.firstOrNull()?.type ?: ScheduledTaskSettings.TYPE_TEXT,
        content = textItems.firstOrNull()?.value.orEmpty(),
        contentItems = textItems.map { it.value },
        mediaPaths = mediaItems.map { it.value },
        items = items,
        targetType = ScheduledTaskSettings.TARGET_MOMENTS,
        targetIds = emptyList(),
        sendChannel = ScheduledTaskSettings.SEND_CHANNEL_MODULE
    )
}

internal fun appendScheduledTaskContentItem(
    task: ScheduledTaskItem,
    defaultType: Int = ScheduledTaskSettings.TYPE_TEXT
): ScheduledTaskItem {
    val items = scheduledTaskEditableItems(task) + ScheduledTaskContentItem(defaultType, "")
    return task.copy(items = items)
}

internal fun removeScheduledTaskContentItem(task: ScheduledTaskItem, index: Int): ScheduledTaskItem {
    val items = scheduledTaskEditableItems(task).toMutableList()
    if (items.size <= 1 || index !in items.indices) return task
    items.removeAt(index)
    return task.copy(items = items)
}

internal fun scheduledTaskContentTitle(type: Int): String {
    return if (type == ScheduledTaskSettings.TYPE_XML) "XML 内容" else "发送内容"
}

internal fun scheduledTaskHasOrderedItems(task: ScheduledTaskItem): Boolean {
    return scheduledTaskEditableItems(task).size > 1
}

internal fun scheduledTaskItemIntervalTitle(): String {
    return "多条间隔"
}

internal fun scheduledTaskTargetTypeChoices(): List<PopupChoice<String>> = listOf(
    PopupChoice("聊天消息", ScheduledTaskSettings.TARGET_CHAT.toString()),
    PopupChoice("朋友圈发布", ScheduledTaskSettings.TARGET_MOMENTS.toString())
)

internal fun scheduledTaskTargetTypeLabel(targetType: Int): String = when (targetType) {
    ScheduledTaskSettings.TARGET_CHAT -> "聊天消息"
    ScheduledTaskSettings.TARGET_MOMENTS -> "朋友圈发布"
    else -> "任务类型无效"
}

internal fun scheduledTaskMomentsTypeChoices(): List<PopupChoice<String>> = listOf(
    PopupChoice("纯文字", ScheduledTaskSettings.MOMENTS_TEXT.toString()),
    PopupChoice("文字 + 图片", ScheduledTaskSettings.MOMENTS_TEXT_IMAGE.toString()),
    PopupChoice("文字 + 视频", ScheduledTaskSettings.MOMENTS_TEXT_VIDEO.toString()),
    PopupChoice("纯图片", ScheduledTaskSettings.MOMENTS_IMAGE.toString()),
    PopupChoice("纯视频", ScheduledTaskSettings.MOMENTS_VIDEO.toString())
)

internal fun scheduledTaskMomentsTypeLabel(type: Int): String = when (type) {
    ScheduledTaskSettings.MOMENTS_TEXT -> "纯文字"
    ScheduledTaskSettings.MOMENTS_TEXT_IMAGE -> "文字 + 图片"
    ScheduledTaskSettings.MOMENTS_TEXT_VIDEO -> "文字 + 视频"
    ScheduledTaskSettings.MOMENTS_IMAGE -> "纯图片"
    ScheduledTaskSettings.MOMENTS_VIDEO -> "纯视频"
    else -> "类型无效"
}

internal fun scheduledTaskSendChannelChoices(): List<PopupChoice<String>> = listOf(
    PopupChoice("模块通道", ScheduledTaskSettings.SEND_CHANNEL_MODULE.toString()),
    PopupChoice("微信原生群发助手", ScheduledTaskSettings.SEND_CHANNEL_OFFICIAL.toString())
)

internal fun scheduledTaskSendChannelLabel(channel: Int): String {
    return if (channel == ScheduledTaskSettings.SEND_CHANNEL_OFFICIAL) {
        "微信原生群发助手"
    } else {
        "模块通道"
    }
}

internal fun scheduledTaskTypeChoices(): List<PopupChoice<String>> = listOf(
    PopupChoice("文本", ScheduledTaskSettings.TYPE_TEXT.toString()),
    PopupChoice("图片", ScheduledTaskSettings.TYPE_IMAGE.toString()),
    PopupChoice("视频", ScheduledTaskSettings.TYPE_VIDEO.toString()),
    PopupChoice("文件", ScheduledTaskSettings.TYPE_FILE.toString()),
    PopupChoice("表情", ScheduledTaskSettings.TYPE_EMOJI.toString()),
    PopupChoice("语音", ScheduledTaskSettings.TYPE_VOICE.toString()),
    PopupChoice("XML", ScheduledTaskSettings.TYPE_XML.toString()),
    PopupChoice("收藏", ScheduledTaskSettings.TYPE_FAVORITE.toString())
)

internal fun selectedMessagesContentTypeChoices(): List<PopupChoice<String>> = listOf(
    PopupChoice("文字", ScheduledTaskSettings.TYPE_TEXT.toString()),
    PopupChoice("图片", ScheduledTaskSettings.TYPE_IMAGE.toString()),
    PopupChoice("视频", ScheduledTaskSettings.TYPE_VIDEO.toString()),
    PopupChoice("语音", ScheduledTaskSettings.TYPE_VOICE.toString()),
    PopupChoice("表情", ScheduledTaskSettings.TYPE_EMOJI.toString()),
    PopupChoice("视频号", ScheduledTaskSettings.TYPE_XML.toString())
)

internal fun selectedMessagesContentTypeLabel(type: Int): String = when (type) {
    ScheduledTaskSettings.TYPE_TEXT -> "文字"
    ScheduledTaskSettings.TYPE_IMAGE -> "图片"
    ScheduledTaskSettings.TYPE_VIDEO -> "视频"
    ScheduledTaskSettings.TYPE_VOICE -> "语音"
    ScheduledTaskSettings.TYPE_EMOJI -> "表情"
    ScheduledTaskSettings.TYPE_XML -> "视频号"
    else -> scheduledTaskTypeLabel(type)
}

internal fun scheduledTaskRepeatChoices(): List<PopupChoice<String>> = listOf(
    PopupChoice("单次", ScheduledTaskSettings.REPEAT_NONE.toString()),
    PopupChoice("每天", ScheduledTaskSettings.REPEAT_DAILY.toString()),
    PopupChoice("每周", ScheduledTaskSettings.REPEAT_WEEKLY.toString())
)

internal fun scheduledTaskTypeLabel(type: Int): String = when (type) {
    ScheduledTaskSettings.TYPE_TEXT -> "文本"
    ScheduledTaskSettings.TYPE_IMAGE -> "图片"
    ScheduledTaskSettings.TYPE_VIDEO -> "视频"
    ScheduledTaskSettings.TYPE_FILE -> "文件"
    ScheduledTaskSettings.TYPE_EMOJI -> "表情"
    ScheduledTaskSettings.TYPE_VOICE -> "语音"
    ScheduledTaskSettings.TYPE_XML -> "XML"
    ScheduledTaskSettings.TYPE_FAVORITE -> "收藏"
    ScheduledTaskSettings.TYPE_SELECTED_MESSAGE -> "聊天记录"
    else -> "未知"
}

internal fun scheduledTaskRepeatLabel(repeatType: Int): String = when (repeatType) {
    ScheduledTaskSettings.REPEAT_DAILY -> "每天"
    ScheduledTaskSettings.REPEAT_WEEKLY -> "每周"
    else -> "单次"
}

internal fun scheduledTaskTargetSummary(targetIds: List<String>): String {
    return if (targetIds.isEmpty()) "未选择" else "已选 ${targetIds.distinct().size} 个聊天"
}

internal fun scheduledTaskTargetSummary(task: ScheduledTaskItem): String = when (task.targetType) {
    ScheduledTaskSettings.TARGET_CHAT -> scheduledTaskTargetSummary(task.targetIds)
    ScheduledTaskSettings.TARGET_MOMENTS -> "朋友圈发布"
    else -> "任务类型已停用"
}

internal fun scheduledTaskMediaSummary(type: Int, paths: List<String>): String {
    if (type == ScheduledTaskSettings.TYPE_FAVORITE) {
        return favoriteSummary(paths.joinToString("|"))
    }
    val values = paths.map { it.trim() }.filter { it.isNotBlank() }
    if (values.isEmpty()) return "未选择"
    val first = File(values.first()).name.ifBlank { "文件" }
    return if (values.size == 1) first else "$first 等 ${values.size} 个文件"
}

internal fun scheduledTaskTitle(task: ScheduledTaskItem): String {
    task.remark.trim().takeIf { it.isNotBlank() }?.let { return it }
    if (!ScheduledTaskSettings.targetTypeIsValid(task.targetType)) return "任务类型已停用"
    val countText = scheduledTaskItemCountText(task)
    return "${scheduledTaskTypeSummary(task)}$countText · ${scheduledTaskTargetSummary(task)}"
}

internal fun scheduledTaskItemCountText(task: ScheduledTaskItem): String {
    if (!ScheduledTaskSettings.targetTypeIsValid(task.targetType)) return ""
    val count = if (task.targetType == ScheduledTaskSettings.TARGET_MOMENTS) {
        ScheduledTaskSettings.normalizedMomentsItems(task).size
    } else {
        ScheduledTaskSettings.normalizedItems(task).size
    }
    if (count <= 1) return ""
    return "(${count}条)"
}

internal fun scheduledTaskSummary(task: ScheduledTaskItem): String {
    val repeat = when (task.repeatType) {
        ScheduledTaskSettings.REPEAT_DAILY -> "每天"
        ScheduledTaskSettings.REPEAT_WEEKLY -> scheduledTaskRepeatDaysText(task.repeatDays)
        else -> "单次"
    }
    val result = if (task.lastExecutedTime > 0L) {
        " · 上次 ${task.lastSuccessCount}/${task.lastFailCount}"
    } else {
        ""
    }
    val channel = if (task.targetType == ScheduledTaskSettings.TARGET_CHAT) {
        scheduledTaskSendChannelLabel(task.sendChannel) + " / "
    } else {
        ""
    }
    val planTimes = ScheduledTaskSettings.normalizedPlanTimes(task)
    val timeSummary = if (planTimes.size <= 1) {
        scheduledTaskTimeText(task.planTime)
    } else {
        "${scheduledTaskTimeText(task.planTime)} 等 ${planTimes.size} 个时间"
    }
    val schedule = "$channel$timeSummary / $repeat$result"
    return if (task.remark.isBlank()) {
        schedule
    } else {
        val countText = scheduledTaskItemCountText(task)
        "${scheduledTaskTypeSummary(task)}$countText · ${scheduledTaskTargetSummary(task)} / $schedule"
    }
}

internal fun scheduledTaskTypeSummary(task: ScheduledTaskItem): String {
    if (!ScheduledTaskSettings.isSupportedTask(task)) return "任务类型已停用"
    if (task.targetType == ScheduledTaskSettings.TARGET_MOMENTS) {
        return "朋友圈${scheduledTaskMomentsTypeLabel(task.momentsType)}"
    }
    val items = ScheduledTaskSettings.normalizedItems(task)
    if (items.isEmpty()) return scheduledTaskTypeLabel(task.type)
    val types = items.map { it.type }.distinct()
    return if (types.size == 1) scheduledTaskTypeLabel(types.first()) else "混合"
}

internal fun scheduledTaskWeekdayOptions(): List<Pair<Int, String>> = listOf(
    Calendar.MONDAY to "一",
    Calendar.TUESDAY to "二",
    Calendar.WEDNESDAY to "三",
    Calendar.THURSDAY to "四",
    Calendar.FRIDAY to "五",
    Calendar.SATURDAY to "六",
    Calendar.SUNDAY to "日"
)

internal fun scheduledTaskRepeatDaysText(days: Set<Int>): String {
    if (days.isEmpty()) return "每周"
    val labels = scheduledTaskWeekdayOptions()
        .filter { days.contains(it.first) }
        .joinToString("") { "周${it.second}" }
    return labels.ifBlank { "每周" }
}

internal fun scheduledTaskTimeText(timeMillis: Long): String {
    if (timeMillis <= 0L) return "未设置"
    return runCatching {
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date(timeMillis))
    }.getOrDefault("未设置")
}

internal fun showScheduledTaskDateTimePicker(
    activity: Activity,
    currentTimeMillis: Long,
    onPicked: (Long) -> Unit
) {
    val base = Calendar.getInstance().apply {
        timeInMillis = if (currentTimeMillis > 0L) currentTimeMillis else System.currentTimeMillis()
    }
    DatePickerDialog(
        activity,
        { _: DatePicker, year: Int, month: Int, dayOfMonth: Int ->
            TimePickerDialog(
                activity,
                { _: TimePicker, hourOfDay: Int, minute: Int ->
                    showScheduledTaskSecondPicker(activity, base.get(Calendar.SECOND)) { second ->
                        val next = Calendar.getInstance().apply {
                            set(Calendar.YEAR, year)
                            set(Calendar.MONTH, month)
                            set(Calendar.DAY_OF_MONTH, dayOfMonth)
                            set(Calendar.HOUR_OF_DAY, hourOfDay)
                            set(Calendar.MINUTE, minute)
                            set(Calendar.SECOND, second)
                            set(Calendar.MILLISECOND, 0)
                        }
                        onPicked(next.timeInMillis)
                    }
                },
                base.get(Calendar.HOUR_OF_DAY),
                base.get(Calendar.MINUTE),
                true
            ).show()
        },
        base.get(Calendar.YEAR),
        base.get(Calendar.MONTH),
        base.get(Calendar.DAY_OF_MONTH)
    ).show()
}

internal fun showScheduledTaskTimeActionPicker(
    activity: Activity,
    canDelete: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val choices = buildList {
        add("修改时间" to "重新选择该计划时间")
        if (canDelete) add("删除时间" to "从当前任务移除该计划时间")
    }
    VoiceForwardMiuixDialog.showChoices(
        activity = activity,
        title = "计划时间",
        summary = "",
        choices = choices,
        onSelected = { index ->
            if (index == 0) onEdit() else onDelete()
        },
        onDismiss = {}
    )
}

internal fun updateScheduledTaskPlanTimes(
    task: ScheduledTaskItem,
    values: List<Long>
): ScheduledTaskItem {
    val planTimes = values.filter { it > 0L }.distinct().sorted()
    return task.copy(
        planTime = planTimes.firstOrNull() ?: 0L,
        planTimes = planTimes
    )
}

internal fun showScheduledTaskSecondPicker(
    activity: Activity,
    initialSecond: Int,
    onPicked: (Int) -> Unit
) {
    val showDialog: () -> Unit = {
        VoiceForwardMiuixDialog.showNumberInput(
            activity = activity,
            title = "设置秒数",
            initialValue = initialSecond,
            minValue = 0,
            maxValue = 59,
            onConfirm = onPicked,
            onDismiss = {}
        )
    }
    activity.window?.decorView?.postOnAnimation {
        if (!activity.isFinishing && !activity.isDestroyed) showDialog()
    } ?: showDialog()
}

@Composable
internal fun AntiRecallMiuixPage(
    context: Context,
    provider: FeatureSettingsProvider,
    onBack: () -> Unit
) {
    val sp = remember { YooStorage.preferences(context, AntiRecallSettings.PREFS_NAME) }
    var noticeText by remember {
        mutableStateOf(
            normalizeAntiRecallNoticeText(sp.getString(
                AntiRecallSettings.KEY_NOTICE_TEXT,
                AntiRecallSettings.DEFAULT_NOTICE_TEXT
            ) ?: AntiRecallSettings.DEFAULT_NOTICE_TEXT)
        )
    }
    var noticeTimeFormat by remember {
        mutableStateOf(
            sp.getString(
                AntiRecallSettings.KEY_NOTICE_TIME_FORMAT,
                AntiRecallSettings.DEFAULT_NOTICE_TIME_FORMAT
            ) ?: AntiRecallSettings.DEFAULT_NOTICE_TIME_FORMAT
        )
    }
    val usesTimeVariable = noticeText.contains(AntiRecallSettings.VAR_SEND_TIME) ||
        noticeText.contains(AntiRecallSettings.VAR_RECALL_TIME)
    val listState = rememberLazyListState()
    val scrollBehavior = MiuixScrollBehavior()

    PageScaffold(
        title = provider.title(),
        largeTitle = provider.title(),
        scrollBehavior = scrollBehavior,
        onBack = onBack,
        floatingActions = {
            PageActionColumn(
                primaryText = "保存设置",
                onPrimaryClick = save@{
                    val normalizedTimeFormat = noticeTimeFormat.trim()
                        .ifBlank { AntiRecallSettings.DEFAULT_NOTICE_TIME_FORMAT }
                    val timeFormatValid = runCatching {
                        SimpleDateFormat(normalizedTimeFormat, Locale.getDefault()).format(Date())
                    }.isSuccess
                    if (usesTimeVariable && !timeFormatValid) {
                        Toast.makeText(context, "时间格式无效", Toast.LENGTH_SHORT).show()
                        return@save
                    }
                    sp.edit()
                        .putString(
                            AntiRecallSettings.KEY_NOTICE_TEXT,
                            noticeText.ifBlank { AntiRecallSettings.DEFAULT_NOTICE_TEXT }
                        )
                        .putString(
                            AntiRecallSettings.KEY_NOTICE_TIME_FORMAT,
                            if (timeFormatValid) {
                                normalizedTimeFormat
                            } else {
                                AntiRecallSettings.DEFAULT_NOTICE_TIME_FORMAT
                            }
                        )
                        .apply()
                    Toast.makeText(context, "设置已保存", Toast.LENGTH_SHORT).show()
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            state = listState,
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 20.dp
            )
        ) {
            item { SmallTitle(text = "防撤回") }
            item {
                SettingsCard {
                    SwitchRow(
                        sp,
                        AntiRecallSettings.KEY_ENABLE,
                        "防撤回",
                        "保留被撤回的消息，并在下方插入提示",
                        AntiRecallSettings.DEFAULT_ENABLE
                    )
                    InsetDivider()
                    SwitchRow(
                        sp,
                        AntiRecallSettings.KEY_KEEP_SELF_RECALL,
                        "保留自己撤回",
                        "开启后自己撤回的消息也会保留",
                        AntiRecallSettings.DEFAULT_KEEP_SELF_RECALL
                    )
                    InsetDivider()
                    SwitchRow(
                        sp,
                        AntiRecallSettings.KEY_SHOW_NOTICE,
                        "显示撤回提示",
                        "在被撤回消息下方插入提示",
                        AntiRecallSettings.DEFAULT_SHOW_NOTICE
                    )
                    InsetDivider()
                    VariableInputRow(
                        title = "提示文案",
                        summary = "点击下方变量插入到光标位置",
                        value = noticeText,
                        variables = antiRecallTemplateVariables,
                        contentHorizontalPadding = 18.dp,
                        useSettingsRowTypography = true,
                        onValueChange = { noticeText = it }
                    )
                    if (usesTimeVariable) {
                        InsetDivider()
                        InputRow(
                            "时间格式",
                            "使用日期格式，例如 yyyy-MM-dd HH:mm:ss",
                            noticeTimeFormat
                        ) { noticeTimeFormat = it }
                    }
                }
            }
        }
    }
}
