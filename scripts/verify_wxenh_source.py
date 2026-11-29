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
    assert 'title = "Wx-enh"' in home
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
    assert '"io.github.kyant0:backdrop:2.0.1"' in build
    glass=read('ui/miuix/WxEnhGlass.kt')
    scaffold=read('ui/miuix/WxEnhGlassScaffold.kt')
    assert 'import com.kyant.backdrop.drawBackdrop' in glass
    for token in ('blur(', 'lens(', 'Highlight.Default', 'recordKyantBackdrop'):
        assert token in glass,token
    for removed in ('Brush.', 'drawCircle(', 'drawOval(', 'radialGradient(', 'linearGradient('):
        assert removed not in glass,removed
    for tone in ('F7F8FA','17191B','3D8B78','74B8A3'):
        assert tone in glass,tone
    for token in ('rememberCombinedBackdrop','contentBackdrop','backgroundBackdrop','actionHeightPx','imePadding'):
        assert token in scaffold,token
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
    print('Wx-enh source scope PASS: 10 visible features, 12 components, independent product/bootstrap/navigation layers, pure neutral Backdrop palette, excluded Agent/market, retained compatibility APIs/package/config.')

if __name__=='__main__':
    main()
