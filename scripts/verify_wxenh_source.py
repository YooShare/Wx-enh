#!/usr/bin/env python3
"""Check the explicit Wx-enh product scope without starting Android or user code."""
from pathlib import Path
import re
import xml.etree.ElementTree as ET
from wxenh_release import notes, version

ROOT=Path(__file__).resolve().parents[1]
JAVA=ROOT/'app/src/main/java/dev/yoo'

def read(relative):
    return (JAVA/relative).read_text(encoding='utf-8')

def java_block(source, marker):
    """Read one Java block, ignoring braces inside comments and quoted literals."""
    start=source.index('{', source.index(marker))
    tokens=re.finditer(r'//[^\n]*|/\*.*?\*/|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'|[{}]', source[start:], re.DOTALL)
    depth=0
    for token in tokens:
        if token.group()=='{':
            depth+=1
        elif token.group()=='}':
            depth-=1
            if depth==0:
                return source[start+1:start+token.start()]
    raise AssertionError('unterminated Java block: '+marker)


def main():
    product=ROOT/'app/src/main/java/dev/yoo'
    registry=(product/'product/FeatureAssembly.kt').read_text(encoding='utf-8')
    registered=re.findall(r'\.register\((\w+)\(\)\)',registry)
    expected=['SettingsFeature','WechatApiFeature','AntiRecallFeature','QQMusicOrderFeature',
              'SnsAntiRecallFeature','ScheduledTaskFeature','QuickRestartFeature','ScriptPluginFeature',
              'SwipeQuoteFeature','RemoveMomentsAdsFeature','InputHintFeature','FakeScanCameraFeature',
              'TypingReportBlockFeature','CallMediaLimitFeature','EmojiSaveFeature','ProfileIdFeature',
              'GameEmojiFeature','MessageDetailsFeature','StatusTextLimitFeature']
    assert registered==expected,registered
    assert 'YooExtraFeature' not in registry, 'message time must not register the aggregate feature'
    allowed=read('ui/UIRegistry.kt')
    assert 'FeatureCatalog.contains(provider.featureId())' in allowed
    catalog=(product/'product/FeatureCatalog.java').read_text(encoding='utf-8')
    ids=set(re.findall(r'public static final String \w+ = "([a-z_]+)";',catalog))
    assert ids=={'anti_recall','sns_anti_recall','qq_music_order','scheduled_task',
                 'quick_terminate','script_plugin','swipe_quote','remove_moments_ads','input_hint','fake_scan_camera',
                 'block_typing_report','emoji_save','call_media_limit','profile_id',
                 'game_emoji_result','yoo_message_time','status_text_limit'}
    page=read('ui/miuix/MiuixSettingsPage.kt')
    home=page.split('internal fun MainSettingsPage(',1)[1].split('internal fun List<FeatureSettingsProvider>.filterByIds',1)[0]
    assert 'dev.yoo.ui.YooSettingsHome(context, providers, listState, onOpenProvider, onOpenScriptPluginManager)' in home
    home=(product/'ui/SettingsHome.kt').read_text(encoding='utf-8')
    assert 'PageScaffold(title = "", largeTitle = "", scrollBehavior = scrollBehavior)' in home and 'title = "Wx-enh"' not in home
    assert home.index('InlineHomeSearch(query)') < home.index('HostInfoCard(context)') < home.index('sections.forEach')
    assert 'section.providers.forEachIndexed' in home and 'FeatureControlRow(context, provider)' in home
    assert 'HomeFeatureIndex.sections(providers, query, ::featureSubSearchTerms)' in home
    assert 'BasicTextField(value = query, onValueChange = onQueryChange' in home
    assert 'onOpenGroup' not in home and 'onOpenSearch' not in home
    assert 'openDetail(DetailPage.Search)' not in page and 'SettingsSearchPage(' not in page
    assert 'SearchPageInlineField' not in page
    for decoration in ('NavIcons', 'ImageVector', 'imageVector', 'HomeGroupRow'):
        assert decoration not in home,decoration
    assert 'HomeSearchIcon()' in home and 'drawCircle(' in home and 'drawLine(' in home
    assert 'contentDescription = "搜索"' in home
    grouping=(product/'ui/HomeFeatureIndex.kt').read_text(encoding='utf-8')
    assert 'providers.associateBy { it.featureId() }' in grouping
    grouped_ids=re.findall(r'FeatureCatalog\.(\w+)',grouping)
    assert len(grouped_ids)==17 and len(set(grouped_ids))==17,grouped_ids
    assert all(f'Spec("{key}"' in grouping for key in ('chat','moments','tools','enhance'))
    expected_home_order={
        'chat':['ANTI_RECALL','INPUT_HINT','GESTURES','TYPING_REPORT_BLOCK',
                'MESSAGE_TIME','GAME_EMOJI'],
        'moments':['SNS_ANTI_RECALL','MOMENTS_ADS'],
        'tools':['MUSIC','SCHEDULE','LOCAL_PLUGINS'],
        'enhance':['EMOJI_SAVE','TERMINATE','SCAN_CAMERA','CALL_MEDIA_LIMIT','PROFILE_ID','STATUS_TEXT_LIMIT']}
    for key, ids in expected_home_order.items():
        section=grouping.split(f'Spec("{key}"',1)[1].split(')),',1)[0]
        actual=re.findall(r'FeatureCatalog\.(\w+)',section)
        assert actual==ids,(key,actual,ids)
    assert 'withContext(Dispatchers.IO)' in home and 'ScriptPluginManager.listForDisplay(appContext)' in home
    assert 'onDispose { subscription?.unsubscribe() }' in home
    info=(product/'ui/HostInfoCard.kt').read_text(encoding='utf-8')
    for token in ('WeChatApis.account()', 'getSelfProfileField(WeChatAccountApi.FIELD_WXID)',
                  'getAvatarUrl(wxId, false)', 'getPackageInfo(WECHAT_PACKAGE', 'Dispatchers.IO',
                  'AVATAR_MAX_BYTES', 'AVATAR_THUMBNAIL_EDGE', '.callTimeout(5,',
                  'generation.incrementAndGet()', 'publish = null', 'subscription?.unsubscribe()'):
        assert token in info,token
    assert not re.search(r'\.selfWxId\s*\(',info)
    assert 'getSelfProfileField(WeChatAccountApi.FIELD_PHONE' not in info
    assert 'getSelfProfileField(WeChatAccountApi.FIELD_EMAIL' not in info
    for hidden in ('customWxId', 'FIELD_CUSTOM_WXID', '微信号：', 'BuildConfig', 'Build.VERSION.RELEASE'):
        assert hidden not in info,hidden
    card=info.split('internal fun HostInfoCard(',1)[1].split('/** Pure display helpers',1)[0]
    assert card.index('identityLines.forEach') < card.index('text = "微信 · $weChatVersion"')
    assert 'min = 106.dp' in card
    pages=read('ui/miuix/MiuixSettingsPagePages.kt')
    sections=read('ui/miuix/MiuixSettingsPageSections.kt')
    local=read('ui/miuix/YooLocalPluginPage.kt')
    def function_body(source, name):
        match=re.search(r'(?m)^(?:internal |private )?fun '+re.escape(name)+r'\(', source)
        assert match,name
        after=source[match.start():]
        end=re.search(r'(?m)^(?:internal |private )?fun \w+\(',after[1:])
        return after if end is None else after[:end.start()+1]
    for source,names in ((page,('InputHintMiuixPage','SnsAntiRecallMiuixPage')),
                          (sections,('AntiRecallMiuixPage','QQMusicOrderMainPage','SwipeQuoteMiuixPage',
                                     'ScheduledTaskMainPage','ScheduledTaskEditorPage')),
                          (pages,('ContactPickerPage','FavoritePickerPage','ScriptPluginManagerPage'))):
        for name in names:
            body=function_body(source,name)
            assert 'onBack = onBack' in body,(name,'missing explicit nested back')
            assert 'bottomBar =' not in body,(name,'legacy bottom bar still reachable')
            assert 'BottomActionBar(' not in body,(name,'bottom return still reachable')
            assert 'bottom = padding.calculateBottomPadding() + 84.dp' not in body,name
    for removed in ('CallMediaLimitMiuixPage', 'TypingReportBlockMiuixPage',
                    'ProfileIdMiuixPage', 'EmojiSaveMiuixPage'):
        assert removed not in page and removed not in sections,removed
    assert 'floatingActions = {' in local and 'onBack = ::requestBack' in local
    assert 'text = "返回"' not in local
    anti_recall=function_body(sections,'AntiRecallMiuixPage')
    assert 'contentHorizontalPadding = 18.dp' in anti_recall
    assert 'useSettingsRowTypography = true' in anti_recall
    hint=function_body(page,'InputHintMiuixPage')
    assert 'minLines = 1' in hint
    assert 'contentHorizontalPadding = 18.dp' in hint
    assert 'useSettingsRowTypography = true' in hint
    assert 'InfoRow("当前提示", preview, 15.sp)' in hint
    assert 'fontSize = fontSize' in pages
    for text in ('primaryText = "保存"','secondaryText = "重置"','middleText = "取消"'):
        assert text in hint,text
    assert 'PageActionColumn(' in hint
    schedule_main=function_body(sections,'ScheduledTaskMainPage')
    assert '任务列表(${tasks.size})' in schedule_main
    assert 'ScheduledTaskAddButton(onClick = onAdd)' in schedule_main
    assert '还没有任务，点击下方加号创建定时任务。' in schedule_main
    assert '发送计划' not in schedule_main and 'floatingActions =' not in schedule_main
    assert '启用定时任务' not in schedule_main and 'onEnabledChange' not in schedule_main
    assert 'FeatureCatalog.SCHEDULE to TogglePreference(ScheduledTaskSettings.PREFS_NAME, ScheduledTaskSettings.KEY_ENABLE' in (product/'ui/FeatureControlRow.kt').read_text(encoding='utf-8')
    scheduled_page=function_body(sections,'ScheduledTaskMiuixPage')
    assert scheduled_page.count('useHomeSearchStyle = true') == 2
    assert 'useHomeSearchStyle = true' in scheduled_page and 'FavoritePickerRequest(' in scheduled_page
    scheduled_editor=function_body(sections,'ScheduledTaskEditorPage')
    assert 'minimumFieldHeight = 48.dp' not in scheduled_editor
    assert scheduled_editor.count('useSecondaryVariantSurface = true') >= 2
    assert scheduled_editor.count('useSettingsRowTypography = true') >= 2
    chat_content=function_body(sections,'ScheduledTaskChatContentRows')
    assert 'minLines = 1' in chat_content and 'minLines = if (item.type == ScheduledTaskSettings.TYPE_XML)' not in chat_content
    assert 'useSettingsRowTypography = true' in chat_content
    moments_content=function_body(sections,'ScheduledTaskMomentsContentRows')
    assert 'minLines = 1' in moments_content and 'useSecondaryVariantSurface = true' in moments_content
    assert 'floatingActions =' in function_body(sections,'ScheduledTaskEditorPage')
    assert 'floatingActions =' in function_body(pages,'ScriptPluginManagerPage')
    assert 'ScriptPluginReadmeDialog(' not in pages and 'readme' not in local.lower()
    for token in ('ScriptPluginRuntime.callOpenSettings(plugin.id)', 'toggleController.setPluginEnabled(plugin.id, next)'):
        assert token in pages,token
    plugin_page=function_body(pages,'ScriptPluginSettingsContent')
    toggle_controller=read('hooks/items/script/ScriptPluginToggleController.kt')
    assert 'ScriptPluginToggleController.create(context)' in plugin_page
    assert 'toggleController.setGlobalEnabled(next)' in plugin_page
    assert 'onDispose { toggleController.close() }' in plugin_page
    for token in ('ScriptPluginManager.listForDisplay', 'ScriptPluginRuntime.listPlugins',
                  'ScriptPluginRuntime.canOpenSettings', 'ScriptPluginRuntime.isPluginEnabled',
                  'ScriptPluginRuntime.subscribePluginCatalog', 'YooStorage.preferences', 'Thread('):
        assert token not in plugin_page,token
    assert 'ScriptPluginRuntime.setPluginEnabled(context, pluginId, enabled)' in toggle_controller
    assert 'ScriptPluginRuntime.setGlobalEnabled(context, enabled)' in toggle_controller
    assert 'worker.execute { applyOnWorker(pluginId, pending) }' in toggle_controller
    for name,end in (('PathSwitchRow','ScriptPluginRow'),('ScriptPluginRow','ScriptPluginPathDialog')):
        row=pages.split('internal fun '+name+'(',1)[1].split('internal fun '+end+'(',1)[0]
        assert 'dev.yoo.ui.SettingsSwitch(checked, title' in row
        assert 'imageVector' not in row and 'rememberPressFeedbackColor' not in row
        assert not re.search(r'(?<![\w.])Switch\(',row)
    manager=function_body(pages,'ScriptPluginManagerPage')
    manager_row=function_body(pages,'ScriptPluginManagerRow')
    toolbar=function_body(pages,'ScriptPluginSelectionToolbar')
    compact=(product/'ui/CompactSelectionAction.kt').read_text(encoding='utf-8')
    assert 'HomeSearchField(' in manager and 'placeholder = "搜索本地插件"' in manager
    assert 'onQueryChange = { query = it }' in manager and 'SearchBarSurface(' not in manager
    assert '.padding(horizontal = 14.dp, vertical = 8.dp)' in manager_row
    assert 'detectDragGesturesAfterLongPress' in manager_row and 'contentDescription = "管理插件"' in manager_row
    assert toolbar.count('visualMinHeight = 24.dp') == 2 and 'minHeight = 48.dp' in compact
    assert 'SettingsActionRow("本地插件管理"' in pages and 'fontSize = 15.sp' in pages and 'fontSize = 12.sp' in pages

    controls=(product/'ui/FeatureControlRow.kt').read_text(encoding='utf-8')
    toggle_ids=re.findall(r'FeatureCatalog\.(\w+) to TogglePreference',controls)
    assert len(toggle_ids)==17 and len(set(toggle_ids))==17,toggle_ids
    assert set(toggle_ids)==set(grouped_ids), 'each authorized feature needs exactly one home switch'
    assert {'GESTURES','SNS_ANTI_RECALL','TYPING_REPORT_BLOCK','EMOJI_SAVE','CALL_MEDIA_LIMIT','PROFILE_ID'} <= set(toggle_ids)
    assert 'readValue = SwipeQuoteSettings::homeEnabled' in controls
    assert 'readValue = SnsAntiRecallSettings::homeEnabled' in controls
    assert 'key in spec.observedKeys' in controls
    swipe_settings=read('hooks/items/swipequote/SwipeQuoteSettings.kt')
    for key in ('KEY_HOME_ENABLE', 'KEY_ENABLE', 'KEY_REPEAT_ENABLE', 'KEY_REPEAT_MENU_ENABLE'):
        assert key in swipe_settings, key
    assert 'preferences.contains(KEY_HOME_ENABLE)' in swipe_settings
    assert 'KEY_REPEAT_ENABLE, DEFAULT_REPEAT_ENABLE' in swipe_settings
    swipe_runtime=read('feature/gesture/SwipeQuoteFeature.kt')
    assert swipe_runtime.count('SwipeQuoteSettings.homeEnabled(sp)') == 3
    sns_settings=read('hooks/items/moments/SnsAntiRecallSettings.kt')
    for key in ('KEY_HOME_ENABLE', 'KEY_ENABLE', 'KEY_COMMENT_ENABLE'):
        assert key in sns_settings, key
    assert 'preferences.contains(KEY_HOME_ENABLE)' in sns_settings
    assert 'KEY_COMMENT_ENABLE, DEFAULT_COMMENT_ENABLE' in sns_settings
    sns_runtime=read('hooks/items/moments/SnsAntiRecallFeature.kt')
    assert sns_runtime.count('SnsAntiRecallSettings.homeEnabled(prefs)') == 2
    assert 'FeatureUiPolicy.detailHint(featureId)' in controls
    assert '"配置"' not in controls
    assert 'val hasDetails = FeatureUiPolicy.hasDetails(featureId)' in controls
    assert 'HomeFeatureRow(' in controls
    assert 'summary = provider.subtitle()' in controls
    assert 'detailHint = FeatureUiPolicy.detailHint(featureId)' in controls
    assert 'onOpen = if (hasDetails) onOpen else null' in controls
    assert 'ScriptPluginRuntime.setGlobalEnabled(appContext, next).getOrThrow()' in controls
    assert 'ScheduledTaskRuntimeCoordinator.reload()' in controls
    assert 'withContext(Dispatchers.IO)' in controls and 'finally { busy = false }' in controls
    assert 'unregisterOnSharedPreferenceChangeListener(listener)' in controls
    for removed in ('"版本"','"点歌用法"','"致谢"','PluginMarketClient.moduleUpdate'):
        assert removed not in home,removed
    screens=(product/'ui/FeatureScreens.kt').read_text(encoding='utf-8')
    assert 'FeatureCatalog.LOCAL_PLUGINS -> YooLocalPluginPage(context, provider, onBack)' in screens
    assert 'dev.yoo.ui.FeatureScreen(context, provider, onBack)' in page
    expected_screen_routes=[
        ('FeatureCatalog.ANTI_RECALL','AntiRecallMiuixPage'),
        ('FeatureCatalog.SNS_ANTI_RECALL','SnsAntiRecallMiuixPage'),
        ('FeatureCatalog.MUSIC','QQMusicOrderMiuixPage'),
        ('FeatureCatalog.SCHEDULE','ScheduledTaskMiuixPage'),
        ('FeatureCatalog.LOCAL_PLUGINS','YooLocalPluginPage'),
        ('FeatureCatalog.GESTURES','SwipeQuoteMiuixPage'),
        ('FeatureCatalog.INPUT_HINT','InputHintMiuixPage'),
        ('else','UnsupportedFeaturePage')]
    route_pattern=r'(?m)^\s*([A-Za-z][\w.]*)\s*->\s*([A-Za-z][\w.]*)\('
    assert re.findall(route_pattern,function_body(screens,'FeatureScreen'))==expected_screen_routes
    feature_route=function_body(page,'FeatureSettingsPage')
    expected_new_routes=[
        ('GameEmojiFeature.ID','GameEmojiMiuixPage'),
        ('MessageDetailsSettingsProvider.FEATURE_ID','MessageDetailsConfigPage'),
        ('StatusTextLimitFeature.ID','StatusTextLimitMiuixPage'),
        ('else','dev.yoo.ui.FeatureScreen')]
    assert re.findall(route_pattern,feature_route)==expected_new_routes
    assert 'CompositionLocalProvider(dev.yoo.ui.LocalSettingsNavigateBack provides onBack)' in feature_route
    assert 'YooStorage.preferences(context, YooExtraSettings.PREFS_NAME)' in feature_route
    for added in ('GAME_EMOJI','MESSAGE_TIME','STATUS_TEXT_LIMIT'):
        assert f'FeatureCatalog.{added} ->' not in screens, 'new details must use the four-ID Miuix route'
    message_details=read('hooks/items/yooextra/MessageDetailsFeature.kt')
    assert 'class MessageDetailsFeature : BaseFeature()' in message_details
    assert 'registerSettingsProvider(MessageDetailsSettingsProvider())' in message_details
    assert 'installMessageDetails()' in message_details and 'installForwardedRecordTypes()' in message_details
    assert 'ChatTimeStyleRuntime(context)' in message_details and 'scheduleChatTimeInstall(timeRuntime)' in message_details
    assert 'migrateLegacyChatTimeEnable(context)' in message_details
    assert not re.search(r'\bYooExtraFeature\s*\(',message_details), 'dedicated message time cannot instantiate the aggregate feature'
    for excluded_provider in ('GroupMemberHistorySettingsProvider','RedPacketDetailsSettingsProvider','SkipWebRiskSettingsProvider'):
        assert excluded_provider not in message_details
    message_provider=read('hooks/items/yooextra/MessageDetailsSettingsProvider.kt')
    assert 'const val FEATURE_ID = "yoo_message_time"' in message_provider
    for feature in ('TYPING_REPORT_BLOCK','EMOJI_SAVE','CALL_MEDIA_LIMIT','PROFILE_ID'):
        assert f'FeatureCatalog.{feature} ->' not in screens
    direct_ids=('MOMENTS_ADS', 'TERMINATE', 'SCAN_CAMERA', 'TYPING_REPORT_BLOCK',
                'EMOJI_SAVE', 'CALL_MEDIA_LIMIT', 'PROFILE_ID', 'STATUS_TEXT_LIMIT')
    for direct in direct_ids:
        assert f'FeatureCatalog.{direct} ->' not in screens
    ui_policy=(product/'ui/FeatureUiPolicy.kt').read_text(encoding='utf-8')
    for direct in direct_ids:
        assert f'FeatureCatalog.{direct}' in ui_policy
    policy_direct=ui_policy.split('private val directSwitchIds = setOf(',1)[1].split(')',1)[0]
    assert re.findall(r'FeatureCatalog\.(\w+)',policy_direct)==list(direct_ids)
    assert 'FeatureUiPolicy.hasDetails' in page
    sns_page=function_body(page,'SnsAntiRecallMiuixPage')
    assert sns_page.count('useSecondaryVariantSurface = true') == 2
    assert 'minimumFieldHeight = 48.dp' not in sns_page
    assert sns_page.count('useSettingsRowTypography = true') == 2
    input_row=function_body(pages,'InputRow')
    assert 'SettingsRowTitle(title)' in input_row and 'FeatureSummaryText(summary)' in input_row
    assert 'SettingsTextFieldSurface(' in input_row
    field_surface=function_body(pages,'SettingsTextFieldSurface')
    assert 'background(MiuixTheme.colorScheme.secondaryVariant)' in field_surface
    assert 'heightIn(min = minimumFieldHeight ?: 0.dp)' in field_surface
    variable_input=function_body(pages,'VariableInputRow')
    assert 'SettingsTextFieldSurface(' in variable_input
    qq_page=function_body(sections,'QQMusicOrderMainPage')
    assert qq_page.count('useSettingsRowTypography = true') == 2
    assert qq_page.count('useSecondaryVariantSurface = true') == 2
    assert 'placeholder = QQMusicOrderSettings.DEFAULT_APP_ID' in qq_page
    qq_list_page=function_body(sections,'QQMusicOrderListPage')
    qq_settings=read('hooks/items/musicorder/QQMusicOrderSettings.kt')
    assert 'DEFAULT_SEARCH_LIST_LENGTH = 10' in qq_settings and 'MAX_SEARCH_LIST_LENGTH = 20' in qq_settings
    assert 'KEY_LIST_SELECTION_MODE' in qq_list_page and 'KEY_XML_LIST_MODE' in qq_list_page
    qq_account_page=function_body(sections,'QQMusicOrderAccountPage')
    for account_field in ('KEY_ACCOUNT_UIN','KEY_ACCOUNT_UID','KEY_ACCOUNT_GUID','KEY_ACCOUNT_OPEN_UDID'):
        assert account_field in qq_account_page
    assert 'queryZteAccountStatus(snapshot)' in qq_account_page
    qq_route=function_body(sections,'QQMusicOrderMiuixPage')
    assert 'useHomeSearchStyle = true' in qq_route
    contact_picker=function_body(pages,'ContactPickerPage')
    assert 'if (request.useHomeSearchStyle)' in contact_picker
    assert 'placeholder = searchSummary' in contact_picker
    assert '昵称 / 群聊备注 / wxid' in contact_picker
    input_hint_page=function_body(page,'InputHintMiuixPage')
    assert 'minLines = 1' in input_hint_page
    assert 'contentHorizontalPadding = 18.dp' in input_hint_page
    assert 'useSettingsRowTypography = true' in input_hint_page
    assert 'InfoRow("当前提示", preview, 15.sp)' in input_hint_page
    gesture_page=function_body(sections,'SwipeQuoteMiuixPage')
    assert gesture_page.count('SwitchRow(') == 3
    for removed in ('AgentMiuixPage','AutoRedPacketFeature.ID','CodexTerminal'):
        assert removed not in screens
    for removed in ('DetailPage.ScriptPluginAgent', 'DetailPage.ScriptPluginMarket',
                    'DetailPage.FeatureGroup', 'onOpenScriptPluginAgent', 'onOpenScriptPluginMarket'):
        assert removed not in page,removed
    detail_pages=page.split('internal sealed class DetailPage {',1)[1].split('internal data class SettingsNavKey',1)[0]
    assert re.findall(r'(?:data )?class (\w+)',detail_pages)==['Feature','ScriptPluginManager']
    strings=ET.parse(ROOT/'app/src/main/res/values/strings.xml').getroot()
    assert next(s.text for s in strings if s.get('name')=='app_name')=='Wx-enh'
    build=(ROOT/'app/build.gradle.kts').read_text(encoding='utf-8')
    assert 'applicationId = "dev.yoo.wxenh"' in build
    version_name, version_code = version(build)
    notes((ROOT/'CHANGELOG.md').read_text(encoding='utf-8'), version_name, version_code)
    music_settings=(product/'hooks/items/musicorder/QQMusicOrderSettings.kt').read_text(encoding='utf-8')
    assert 'KEY_USE_MUSIC_VIDEO_CARD' in music_settings and 'DEFAULT_USE_MUSIC_VIDEO_CARD = false' in music_settings
    music_runtime=(product/'feature/music/QQMusicOrderRuntime.kt').read_text(encoding='utf-8')
    assert 'if (settings.useMusicVideoCard())' in music_runtime and 'shareMusicVideoWithAlbumUrl(' in music_runtime and 'shareMusicWithMetadata(' in music_runtime
    assert 'track.musicVideoLandingUrl' in music_runtime and 'track.landingUrl' in music_runtime
    assert 'versionCode = autoVersionCode' in build and 'versionName = autoVersionName' in build
    dex=(product/'dexkit/DexFinder.java').read_text(encoding='utf-8')
    warmup=java_block(dex, 'public synchronized void resolveAll()')
    assert 'if (!cacheLoadAttempted) loadCache();' in warmup
    assert 'if (loadCache())' not in warmup, 'a partial cache must not skip independent capability warmup'
    guarded=re.findall(r'resolveCapability\("(\w+)",\s*this::(\w+)\);', warmup)
    assert len(guarded)==42 and len({name for name,_ in guarded})==42, guarded
    for name,resolver in guarded:
        assert resolver==('repairCachedXmlAppMsgApi' if name=='resolveSendXmlApi' else name), (name,resolver)
    assert not re.search(r'\bresolve[A-Z]\w*\(\);', warmup), 'warmup contains an unguarded capability call'
    assert warmup.index('this::repairCachedXmlAppMsgApi') < warmup.index('resolvedAll = true;') < warmup.index('saveCache();')
    assert java_block(dex, 'public synchronized boolean isWarmupComplete()').strip()=='return resolvedAll;'
    capability_guard=java_block(dex, 'private void resolveCapability(')
    for token in ('if (!beginCapability(capability)) return;', 'resolver.run();', 'throwIfCancelled(failure);',
                  'resolutionPolicy.fail(capability);', 'finally',
                  'resolutionPolicy.complete(capability, isCapabilityReady(capability));'):
        assert token in capability_guard, token
    cache_snapshot=java_block(dex, 'private boolean loadCache()')
    assert 'CACHE_SNAPSHOT_VERSION' in cache_snapshot and 'cacheReadSnapshot = cachePrefs.getAll();' in cache_snapshot
    assert 'CACHE_COMPLETE' not in cache_snapshot and 'isCoreCacheComplete()' not in cache_snapshot
    assert 'resolvedAll = true;' not in cache_snapshot, 'restoring a snapshot is not a completed warmup scan'
    assert 'for (String key : invalidCacheItems) repair.remove(key);' in cache_snapshot
    assert 'resetCacheForRuntimeKey();' not in cache_snapshot.split('addMsgClasses = loadClassList(',1)[1]
    for loader in ('private Class<?> loadClass(', 'private List<Class<?>> loadClassList(',
                   'private Method loadMethod(', 'private List<Method> loadMethodList('):
        item_loader=java_block(dex, loader)
        assert 'invalidCacheItems.add(key)' in item_loader and 'resetCacheForRuntimeKey' not in item_loader
    snapshot_save=java_block(dex, 'private void saveCache()')
    assert 'editor.putString(CACHE_SNAPSHOT_VERSION_KEY, CACHE_SNAPSHOT_VERSION);' in snapshot_save
    assert 'boolean snapshotReady = resolvedAll;' in snapshot_save
    assert 'editor.putBoolean(CACHE_COMPLETE, snapshotReady);' in snapshot_save
    capability_ready=java_block(dex, 'private boolean isCapabilityReady(')
    xml_ready=capability_ready.split('case "resolveSendXmlApi":',1)[1].split('case ',1)[0]
    for token in ('isSendXmlAppMsgMethod(sendXmlAppMsgMethod)', 'isSendXmlAppMsgCacheCurrent()',
                  'isAppMsgParseMethod(appMsgParseMethod, sendXmlAppMsgMethod.getParameterTypes()[0])'):
        assert token in xml_ready, token
    cache_repair=dex.split('private void repairCachedXmlAppMsgApi()',1)[1].split('public void resolveSendXmlApi()',1)[0]
    for required in ('resolveSendXmlApi();', 'cachedWrapper != sendXmlAppMsgMethod',
                     'cachedParser != appMsgParseMethod', 'saveCache();'):
        assert required in cache_repair,required
    xml_resolver=dex.split('public void resolveSendXmlApi()',1)[1].split('private boolean isSendXmlAppMsgCacheCurrent()',1)[0]
    for token in ('mkMethodUsingStrings("summerbig sendAppMsg attachFilePath")',
                  'if (!isSendXmlAppMsgMethod(method)) continue;',
                  'com.tencent.mm.pluginsdk.model.app.k0',
                  'resolveAppMsgParseMethod(method.getParameterTypes()[0])'):
        assert token in xml_resolver,token
    assert 'sendXmlAppMsgRawMethod' not in dex
    xml_validator=dex.split('private boolean isSendXmlAppMsgMethod(',1)[1].split('private boolean isAppMsgParseMethod(',1)[0]
    assert 'params.length != 10 && params.length != 12' in xml_validator
    cache_load=dex.split('sendXmlAppMsgMethod = loadMethod("sendXmlAppMsgMethod")',1)[1].split('groupSolitairePluginClass',1)[0]
    assert 'sendXmlAppMsgResolutionAttempted' in cache_load and 'sendXmlAppMsgMethod = null;' in cache_load
    cache_save=dex.split('putMethod(editor, "sendXmlAppMsgMethod"',1)[1].split('putClass(editor, "groupSolitairePluginClass"',1)[0]
    assert 'XML_APPMSG_LOCATOR_VERSION_KEY' in cache_save and 'XML_APPMSG_LOCATOR_FOUND_KEY' in cache_save
    message_sender=read('hooks/api/message/WeChatMessageApi.java')
    sender=message_sender.split('private boolean sendAppMsgXml(',1)[1].split('private Object parseAppMessage(',1)[0]
    assert 'if (!canSendXml())' in sender and 'isHchatAppMsgMethod(sendMethod)' not in sender
    assert 'return dexFinder != null && dexFinder.sendXmlAppMsgMethod != null;' in message_sender
    assert 'if (params.length == 10)' in message_sender
    assert 'args[9] = 0L;' in message_sender
    assert 'params.length == 12 ? newMsgIdTalker(params[9], talker) : null' in message_sender
    assert 'args[9] = msgIdTalker;' in message_sender
    assert 'args[10] = Boolean.FALSE;' in message_sender and 'args[11] = "";' in message_sender
    assert 'args[6] = clientMsgId;' in message_sender and 'args[4] = "";' in message_sender
    assert 'args[12]' not in message_sender
    wrapper_test=(ROOT/'app/src/test/java/dev/yoo/hooks/api/message/WeChatMessageApiHchatWrapperTest.java').read_text(encoding='utf-8')
    for token in ('tenParameterArgumentsMatchHchatOrderAndLongZeroTail',
                  'twelveParameterArgumentsMatchHchatMsgIdTalkerAndFlags'):
        assert token in wrapper_test,token
    hchat_doc=(ROOT/'docs/YOO_305_RELEASE.md').read_text(encoding='utf-8')
    assert ('Code 37' in hchat_doc or 'Code37' in hchat_doc), 'missing tested Code37 base'
    assert 'Code39' in hchat_doc and '临时日志' in hchat_doc
    verifier=(ROOT/'scripts/verify_wxenh_hchat_appmsg.py').read_text(encoding='utf-8')
    for token in ('TARGETS', 'Hchat-compatible 12-arg wrapper delegates to raw sender',
                  'unique Hchat 10/12 wrapper shape selects 12-arg overload'):
        assert token in verifier,token
    bridge=read('hooks/items/script/ScriptWaBridge.kt')
    assert 'val result = sender.sendXml(talker, content)' in bridge
    runtime=read('hooks/items/script/ScriptPluginRuntime.kt')
    assert 'void sendXmlMsg(String talker, String content) { wa.sendXmlMsg(talker, content); }' in runtime
    message_hook=read('hooks/items/script/ScriptMessageHook.kt')
    for source in (bridge, runtime, message_hook):
        for removed in ('AI诊断', 'logAiDiagnostic', 'logAiCallbackDiagnostic',
                        'diagnosticKind', 'aiCommandKind', 'onHandleMsg enter kind='):
            assert removed not in source,removed
    assert 'fun captureHandleMsgDispatch(msgInfoBean: ScriptMessageBean)' in runtime
    assert 'ScriptPluginRuntime.captureHandleMsgDispatch(message)' in message_hook
    reference_api=read('hooks/api/core/WeChatApis.java')
    assert 'public WeChatMessageApi sender()' in reference_api
    input_hint=read('feature/input/InputHintFeature.kt')
    for required in ('CHAT_FOOTER_CLASS = "com.tencent.mm.pluginsdk.ui.chat.ChatFooter"',
                     '"setHint",\n            CharSequence::class.java',
                     'method.returnType != Void.TYPE', 'method.declaringClass != footerClass',
                     'XC_MethodHook(XCallback.PRIORITY_HIGHEST)',
                     'override fun beforeHookedMethod(param: MethodHookParam)',
                     'override fun afterHookedMethod(param: MethodHookParam)',
                     'isInputEmpty(input)', 'param.args[0] = decision.valueToWrite',
                     'if (afterOriginal) writeHint(input, decision.valueToWrite)',
                     'InputHintOwnership(readHint(input))'):
        assert required in input_hint, required
    assert 'TextView.setHint' not in input_hint and 'findMethodRecursive(\n            TextView::class.java' not in input_hint
    hint_settings=read('hooks/items/inputhint/InputHintSettings.kt')
    for required in ('fun decideHintForInput(', 'fun decideHostHintWrite(',
                     'sameHint(requestedHint, ownership.appliedHint)',
                     'shouldWrite = moduleOwnsCurrent && !sameHint(currentHint, nativeHint)'):
        assert required in hint_settings, required
    bootstrap=read('runtime/YooModule.java')
    assert 'WeChatHostProfile.supports(versionName, versionCode)' in java_block(bootstrap, 'public static boolean isSupportedHostVersion(')
    host_policy=read('compat/HostLoadPolicy.java')
    eligibility=java_block(host_policy, 'public static boolean isEligible(')
    for token in ('TARGET_PACKAGE.equals(packageName)', 'YooHostScope.isSupportedProcess(processName)',
                  'is64Bit && hasVersionMetadata(versionName, versionCode)'):
        assert token in eligibility, token
    assert 'WeChatHostProfile' not in eligibility and 'knownProfile' not in eligibility
    assert 'TARGET_PACKAGE = "com.tencent.mm"' in host_policy
    metadata_policy=java_block(host_policy, 'public static boolean hasVersionMetadata(')
    assert 'versionName != null' in metadata_policy and '!versionName.trim().isEmpty()' in metadata_policy
    assert 'versionCode > 0L' in metadata_policy
    assert 'return WeChatHostProfile.forVersion(versionName, versionCode);' in java_block(host_policy, 'public static WeChatHostProfile knownProfile(')
    bootstrap_gate=java_block(bootstrap, '@Override public void onPackageReady(')
    assert re.search(r'!HostLoadPolicy\.isEligible\(info\.packageName,\s*processName,\s*Process\.is64Bit\(\),\s*info\.versionName,\s*code\)', bootstrap_gate)
    assert 'isSupportedHostVersion(' not in bootstrap_gate and 'WeChatHostProfile.supports(' not in bootstrap_gate
    unknown_profile=java_block(bootstrap_gate, 'if (HostLoadPolicy.knownProfile(')
    assert '尚未验证' in unknown_profile and not re.search(r'\b(?:return|throw)\b', unknown_profile)
    assert bootstrap_gate.index('HostLoadPolicy.knownProfile(') < bootstrap_gate.index('delegate.onPackageReady(host);')
    profile=read('compat/WeChatHostProfile.java')
    for target in ('new WeChatHostProfile("8.0.78", 3180L)', 'new WeChatHostProfile("8.0.80", 3220L)'):
        assert target in profile
    assert 'return null;' in profile
    host_runtime=read('runtime/HostRuntime.java')
    runtime_gate=java_block(host_runtime, 'public void onPackageReady(')
    assert re.search(r'!HostLoadPolicy\.isEligible\(host\.packageName,\s*host\.processName,\s*Process\.is64Bit\(\),\s*host\.versionName,\s*host\.versionCode\)', runtime_gate)
    assert 'isSupportedHostVersion(' not in runtime_gate and 'knownProfile(' not in runtime_gate
    assert 'entryInstalled.compareAndSet(false, true)' in runtime_gate
    assert 'io.github.kyant0:backdrop' not in build
    glass=read('ui/miuix/YooGlass.kt')
    scaffold=(product/'ui/SettingsScaffold.kt').read_text(encoding='utf-8')
    components=(product/'ui/SettingsComponents.kt').read_text(encoding='utf-8')
    home_row=components.split('internal fun HomeFeatureRow(',1)[1].split('@Composable',1)[0]
    assert 'SettingsRowTitle(title, enabled' in home_row
    assert 'FeatureSummaryText(summary, enabled)' in home_row
    assert 'SettingsSwitch(checked, title, enabled, onCheckedChange)' in home_row
    assert 'SettingsToggleVisual(' not in home_row and '.settingsToggleable(' not in home_row
    assert 'mergeDescendants' not in home_row and home_row.count('SettingsSwitch(') == 1
    detail_switch_row=function_body(components,'SettingsSwitchRow')
    assert '.settingsToggleable(' not in detail_switch_row and 'mergeDescendants' not in detail_switch_row
    assert detail_switch_row.count('SettingsSwitch(checked, title, enabled, onCheckedChange)') == 1
    assert 'detailHint?.let { InteractionHint(it) }' in home_row
    assert 'Modifier.settingsClick(enabled, onOpen)' in home_row
    assert 'SettingsRowTitle(title, enabled)' in components
    assert 'FeatureSummaryText(summary, enabled)' in components
    feature_title=components.split('internal fun SettingsRowTitle(',1)[1].split('@Composable',1)[0]
    assert 'fontSize = 15.sp' in feature_title and 'FontWeight.Medium' in feature_title
    feature_summary=components.split('internal fun FeatureSummaryText(',1)[1].split('@Composable',1)[0]
    assert 'fontSize = 12.sp' in feature_summary
    assert 'MiuixTheme.colorScheme.onSurfaceVariantSummary' in feature_summary
    yoo_theme=read('ui/YooTheme.kt')
    assert 'onSurfaceVariantSummary = accent' in yoo_theme
    assert 'val accent = if (dark) SettingsPalette.DarkAccent else SettingsPalette.LightAccent' in yoo_theme
    assert 'settingsSurface(accent = accent, radius = radius)' in glass
    assert 'SettingsSwitchRow(checked, title, summary, enabled, onCheckedChange)' in glass
    for removed in ('com.kyant.backdrop','RuntimeShader','blur(', 'lens(', 'radialGradient(', 'linearGradient('):
        assert removed not in components,removed
        assert removed not in scaffold,removed
    for tone in ('F7F8FA','17191B','74797F','BEC3C8'):
        assert tone in components,tone
    assert components.count('indication = null') >= 2
    assert '.settingsToggleable(checked, enabled, onCheckedChange)' in components
    assert 'drawCircle(thumb.copy' in components
    assert 'imageVector' not in scaffold
    for removed_path in ('app/src/main/assets/terminal',
                         'app/src/main/assets/script_plugin_agent_guide.md',
                         'app/src/main/java/com/termux',
                         'app/src/main/java/dev/yoo/hooks/items/script/agent',
                         'app/src/main/java/dev/yoo/hooks/items/script/market'):
        removed=ROOT/removed_path
        assert not removed.is_file() and not any(path.is_file() for path in removed.rglob('*')),removed_path
    assert (ROOT/'docs/SCRIPT_PLUGIN_API.md').is_file(), 'retain the public script API documentation'
    for token in ('headerHeight','actionHeight','WindowInsets.ime','navigationButtonBottomInset','LocalSettingsNavigateBack'):
        assert token in scaffold,token
    assert 'RegisterSettingsBackHandler(onBack)' in scaffold
    assert 'legacy' in scaffold.lower()
    assert 'floatingActions: @Composable (() -> Unit)? = null' in scaffold
    assert 'Alignment.BottomCenter' in scaffold and 'desiredLift = 0' in scaffold
    assert 'Alignment.BottomEnd' not in scaffold and 'floatingLift = 32.dp' not in scaffold
    assert 'PageViewportPolicy.measure(' in scaffold and 'geometry.actionLimit' in scaffold
    assert 'Modifier.fillMaxSize().padding(top = contentTop, bottom = contentBottom).clipToBounds()' in scaffold
    assert 'content(PaddingValues())' in scaffold
    assert 'scrollBehavior.state.heightOffsetLimit = 0f' in scaffold
    assert 'geometry.actionLimit.toDp()' in scaffold and 'PageViewportPolicy.measure(' in scaffold
    actions=(ROOT/'app/src/main/java/dev/yoo/ui/SettingsFloatingActions.kt').read_text(encoding='utf-8')
    assert 'Row(' in actions and 'Column(' not in actions and 'Modifier.weight(1f)' in actions
    assert 'settingsClick(enabled = action.enabled, onClick = action.onClick)' in actions
    assert 'LocalSettingsFooterBack' not in scaffold and 'withFallbackBack' not in scaffold
    assert 'rootProject.name = "Yoo"' in (ROOT/'settings.gradle.kts').read_text(encoding='utf-8')
    assert 'YooIdentity.diagnosticMessage(message)' in read('utils/HLog.java')
    for name in ('MiuixSettingsPage.kt','MiuixSettingsPagePages.kt','MiuixSettingsPageSections.kt'):
        assert 'text = "›"' not in read('ui/miuix/'+name),name
    injector=read('hooks/api/ui/SettingsInjector.java')
    assert 'TITLE = "Wx-enh"' in read('hooks/api/ui/SettingsTopBarEntry.java')
    assert 'return hookLauncherPlusMenu();' in injector
    assert 'QUICK_RESTART_PLUS_MENU_ID = 0x57584551' in injector
    assert 'QuickRestartRuntime.restart(source);' in injector
    quick_restart=read('feature/restart/QuickRestartFeature.kt')
    assert 'const val ID = "quick_terminate"' in quick_restart
    assert 'QuickTerminateSettings.PREFS_NAME' in quick_restart
    assert 'QuickTerminateSettings.KEY_ENABLE' in quick_restart
    assert 'com.tencent.mm.process.KillProcessHelperActivity' in quick_restart
    assert 'DexMethodCache.runtimeKey(host, loader, CACHE_SCHEMA)' in quick_restart
    assert 'usingEqStrings("MicroMsg.KillProcessHelperActivity", "killAllProcessAndRestartLauncher")' in quick_restart
    assert 'paramTypes("android.content.Context", "boolean")' in quick_restart
    assert 'KavaReflector.invokeOrThrow(entry.method, receiver, activity, false)' in quick_restart
    support=read('hooks/items/selectedmessages/ScheduledTaskSendSupport.kt')
    assert 'scheduleOnly = true' in support
    scope=read('YooHostScope.java')
    assert 'index <= 4' in scope and 'isSupportedProcess' in scope
    entry=(product/'runtime/HostRuntime.java').read_text(encoding='utf-8')
    metadata=(ROOT/'app/src/main/resources/META-INF/xposed/java_init.list').read_text(encoding='utf-8').strip()
    assert metadata=='dev.yoo.runtime.YooModule'
    assert 'FeatureAssembly.create()' in read('hooks/core/FeatureRegistry.kt')
    assert 'ScriptPluginRuntime.installAppBrandProcess(' in entry
    assert 'if (appBrandProcess)' in entry
    assert 'initModule(app, host)' in entry
    policy=read('hooks/items/script/YooLocalPluginPolicy.kt')
    for capability in ('AGENT_ENABLED','ONLINE_PLUGINS_ENABLED','MODULE_UPDATES_ENABLED'):
        assert f'const val {capability} = false' in policy
    license_path=ROOT/'app/src/main/assets/third_party/AndroidLiquidGlass/LICENSE'
    assert license_path.is_file() and 'Apache License' in license_path.read_text(encoding='utf-8')
    qq_client=read('feature/music/QQMusicClient.kt')
    qq_runtime=read('feature/music/QQMusicOrderRuntime.kt')
    qq_settings=read('hooks/items/musicorder/QQMusicOrderSettings.kt')
    assert 'SMARTBOX_URL' not in qq_client and 'searchBySmartbox' not in qq_client
    assert 'put("req_0"' in qq_client and 'DoSearchForQQMusicDesktop' in qq_client
    assert 'u6.y.qq.com/cgi-bin/musicu.fcg?_webcgikey=DoSearchForQQMusicDesktop' in qq_client
    assert 'put("remoteplace", "txt.mqq.all")' in qq_client
    assert 'put("format", "json")' in qq_client and 'put("uin", normalizedAccount.uin)' not in qq_client.split('fun searchCandidates', 1)[1].split('fun resolveTrack', 1)[0]
    assert 'CgiGetTempVkey' in qq_client and 'UrlGetVkey' in qq_client and 'music.qqmusiclite.MtLimitFreeSvr' in qq_client
    assert 'QueryHandselVipInfo' in qq_client and 'QueryHandselRemainTime' in qq_client
    assert 'HandselVipListenTime' not in qq_client
    assert 'https://y.gtimg.cn/music/photo_new/T002R500x500M000' in qq_client
    assert 'DEFAULT_SEARCH_LIST_LENGTH = 10' in qq_settings
    assert 'DEFAULT_ACCOUNT_CONFIG = QQMusicAccountConfig.DEFAULT' in qq_settings
    assert 'selectionCache' in qq_runtime and 'buildSelectionXml' in qq_runtime
    assert 'shareMusicVideoWithAlbumUrl(' in qq_runtime and 'albumUrl,\n                    thumbData,' in qq_runtime
    print(f'Wx-enh {version_name}/Code{version_code} source scope PASS: 17 visible features, 19 components, exact three-ID Miuix details dispatch, QQ Music req_0 HTTPS POST search/no-smartbox, temp/ordinary Vkey, list selection, configurable account defaults, read-only ZTE status; independent product/bootstrap/navigation layers, removed aggregate YooExtra/Agent/market, retained compatibility APIs/package/config.')

if __name__=='__main__':
    main()
