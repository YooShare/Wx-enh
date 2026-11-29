#!/usr/bin/env python3
"""Check the explicit Wx-enh product scope without starting Android or user code."""
from pathlib import Path
import re
import xml.etree.ElementTree as ET

ROOT=Path(__file__).resolve().parents[1]
JAVA=ROOT/'app/src/main/java/h/Hchat'

def read(relative):
    return (JAVA/relative).read_text(encoding='utf-8')

def main():
    product=ROOT/'app/src/main/java/dev/wxenh'
    registry=(product/'product/FeatureAssembly.kt').read_text()
    registered=re.findall(r'\.register\((\w+)\(\)\)',registry)
    expected=['SettingsFeature','WechatApiFeature','AntiRecallFeature','QQMusicOrderFeature',
              'SnsAntiRecallFeature','ScheduledTaskFeature','QuickTerminateFeature','ScriptPluginFeature',
              'SwipeQuoteFeature','RemoveMomentsAdsFeature','InputHintFeature','FakeScanCameraFeature']
    assert registered==expected,registered
    allowed=read('ui/UIRegistry.kt')
    assert 'FeatureCatalog.contains(provider.featureId())' in allowed
    catalog=(product/'product/FeatureCatalog.java').read_text()
    ids=set(re.findall(r'public static final String \w+ = "([a-z_]+)";',catalog))
    assert ids=={'anti_recall','sns_anti_recall','qq_music_order','scheduled_task',
                 'quick_terminate','script_plugin','swipe_quote','remove_moments_ads','input_hint','fake_scan_camera'}
    page=read('ui/miuix/MiuixSettingsPage.kt')
    home=page.split('internal fun MainSettingsPage(',1)[1].split('internal fun List<FeatureSettingsProvider>.filterByIds',1)[0]
    assert 'dev.wxenh.ui.WxEnhSettingsHome(context, providers, listState, onOpenProvider, onOpenScriptPluginManager)' in home
    home=(product/'ui/SettingsHome.kt').read_text()
    assert 'title = "Wx-enh"' in home
    assert home.index('InlineHomeSearch(query)') < home.index('HostInfoCard(context)') < home.index('sections.forEach')
    assert 'section.providers.forEachIndexed' in home and 'FeatureControlRow(context, provider)' in home
    assert 'HomeFeatureIndex.sections(providers, query, ::featureSubSearchTerms)' in home
    assert 'BasicTextField(value = query, onValueChange = onQueryChange' in home
    assert 'onOpenGroup' not in home and 'onOpenSearch' not in home
    assert 'openDetail(DetailPage.Search)' not in page and 'SettingsSearchPage(' not in page
    assert 'SearchPageInlineField' not in page
    for decoration in ('NavIcons', 'ImageVector', 'imageVector', 'HomeGroupRow'):
        assert decoration not in home,decoration
    grouping=(product/'ui/HomeFeatureIndex.kt').read_text()
    assert 'providers.associateBy { it.featureId() }' in grouping
    grouped_ids=re.findall(r'FeatureCatalog\.(\w+)',grouping)
    assert len(grouped_ids)==10 and len(set(grouped_ids))==10,grouped_ids
    assert all(f'Spec("{key}"' in grouping for key in ('chat','moments','tools'))
    assert 'withContext(Dispatchers.IO)' in home and 'ScriptPluginManager.listForDisplay(appContext)' in home
    assert 'onDispose { subscription?.unsubscribe() }' in home
    info=(product/'ui/HostInfoCard.kt').read_text()
    for token in ('WeChatApis.account()', 'getSelfProfileField(WeChatAccountApi.FIELD_WXID)',
                  'getAvatarUrl(wxId, false)', 'getPackageInfo(WECHAT_PACKAGE', 'Dispatchers.IO',
                  'AVATAR_MAX_BYTES', 'AVATAR_THUMBNAIL_EDGE', '.callTimeout(5,',
                  'generation.incrementAndGet()', 'publish = null', 'subscription?.unsubscribe()'):
        assert token in info,token
    assert not re.search(r'\.selfWxId\s*\(',info)
    assert 'getSelfProfileField(WeChatAccountApi.FIELD_PHONE' not in info
    assert 'getSelfProfileField(WeChatAccountApi.FIELD_EMAIL' not in info
    pages=read('ui/miuix/MiuixSettingsPagePages.kt')
    local=read('ui/miuix/WxEnhLocalPluginPage.kt')
    assert 'ScriptPluginReadmeDialog(' not in pages and 'readme' not in local.lower()
    for token in ('ScriptPluginRuntime.callOpenSettings(plugin.id)', 'ScriptPluginRuntime.setPluginEnabled(context, plugin.id, next)'):
        assert token in pages,token
    for name,end in (('PathSwitchRow','ScriptPluginRow'),('ScriptPluginRow','ScriptPluginPathDialog')):
        row=pages.split('internal fun '+name+'(',1)[1].split('internal fun '+end+'(',1)[0]
        assert 'dev.wxenh.ui.SettingsSwitch(checked, title' in row
        assert 'imageVector' not in row and 'rememberPressFeedbackColor' not in row
        assert not re.search(r'(?<![\w.])Switch\(',row)

    controls=(product/'ui/FeatureControlRow.kt').read_text()
    toggle_ids=re.findall(r'FeatureCatalog\.(\w+) to TogglePreference',controls)
    assert len(toggle_ids)==8 and 'GESTURES' not in toggle_ids and 'SNS_ANTI_RECALL' not in toggle_ids
    assert 'InteractionHint(if (spec == null) "配置" else "单击")' in controls
    assert 'SettingsSwitch(checked, provider.title(), enabled = !busy' in controls
    assert '.settingsClick(onClick = onOpen)' in controls
    assert 'ScriptPluginRuntime.setGlobalEnabled(appContext, next).getOrThrow()' in controls
    assert 'ScheduledTaskRuntimeCoordinator.reload()' in controls
    assert 'withContext(Dispatchers.IO)' in controls and 'finally { busy = false }' in controls
    assert 'unregisterOnSharedPreferenceChangeListener(listener)' in controls
    for removed in ('"版本"','"点歌用法"','"致谢"','PluginMarketClient.moduleUpdate'):
        assert removed not in home,removed
    screens=(product/'ui/FeatureScreens.kt').read_text()
    assert 'FeatureCatalog.LOCAL_PLUGINS -> WxEnhLocalPluginPage(context, provider, onBack)' in screens
    assert 'dev.wxenh.ui.FeatureScreen(context, provider, onBack)' in page
    assert len(re.findall(r'FeatureCatalog\.\w+ ->',screens))==10
    for removed in ('AgentMiuixPage','AutoRedPacketFeature.ID','CodexTerminal'):
        assert removed not in screens
    assert 'page is DetailPage.ScriptPluginAgent || page is DetailPage.ScriptPluginMarket' in page
    strings=ET.parse(ROOT/'app/src/main/res/values/strings.xml').getroot()
    assert next(s.text for s in strings if s.get('name')=='app_name')=='Wx-enh'
    build=(ROOT/'app/build.gradle.kts').read_text()
    assert 'applicationId = "h.Hchat.wx8078"' in build
    assert 'io.github.kyant0:backdrop' not in build
    glass=read('ui/miuix/WxEnhGlass.kt')
    scaffold=(product/'ui/SettingsScaffold.kt').read_text()
    components=(product/'ui/SettingsComponents.kt').read_text()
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
    assert 'ignoreAssetsPatterns.addAll' in build
    for asset in ('script_plugin_agent_guide.md', 'SCRIPT_PLUGIN_API.md', 'terminal'):
        assert f'"{asset}"' in build,asset
    for token in ('headerHeight','actionHeight','imePadding','navigationButtonBottomInset','LocalSettingsNavigateBack'):
        assert token in scaffold,token
    assert 'RegisterSettingsBackHandler(onBack)' in scaffold
    assert 'legacy' in scaffold.lower()
    for name in ('MiuixSettingsPage.kt','MiuixSettingsPagePages.kt','MiuixSettingsPageSections.kt'):
        assert 'text = "›"' not in read('ui/miuix/'+name),name
    injector=read('hooks/api/ui/SettingsInjector.java')
    assert 'PREFS_TITLE = "Wx-enh"' in injector
    assert 'hookLauncherPlusMenu();' in injector
    assert 'QUICK_TERMINATE_PLUS_MENU_ID = 0x57584551' in injector
    assert 'QuickTerminateRuntime.terminateCurrentProcess();' in injector
    support=read('hooks/items/selectedmessages/ScheduledTaskSendSupport.kt')
    assert 'scheduleOnly = true' in support
    scope=read('WxEnhHostScope.java')
    assert 'index <= 4' in scope and 'isSupportedProcess' in scope
    entry=(product/'runtime/HostRuntime.java').read_text()
    metadata=(ROOT/'app/src/main/resources/META-INF/xposed/java_init.list').read_text().strip()
    assert metadata=='dev.wxenh.runtime.WxEnhModule'
    assert 'FeatureAssembly.create()' in read('hooks/core/FeatureRegistry.kt')
    assert 'ScriptPluginRuntime.installAppBrandProcess(' in entry
    assert 'if (appBrandProcess)' in entry
    assert 'initModule(app, host)' in entry
    policy=read('hooks/items/script/WxEnhLocalPluginPolicy.kt')
    for capability in ('AGENT_ENABLED','ONLINE_PLUGINS_ENABLED','MODULE_UPDATES_ENABLED'):
        assert f'const val {capability} = false' in policy
    license_path=ROOT/'app/src/main/assets/third_party/AndroidLiquidGlass/LICENSE'
    assert license_path.is_file() and 'Apache License' in license_path.read_text()
    print('Wx-enh source scope PASS: 10 visible features, 12 components, independent product/bootstrap/navigation layers, flat neutral design, inline search, ten-feature sections and host information card, excluded Agent/market, retained compatibility APIs/package/config.')

if __name__=='__main__':
    main()
