#!/usr/bin/env python3
"""Check physical source pruning while retaining the assembled product and APIs.

Stdlib only. No Gradle, network, Android runtime or user plugin execution.
Use --self-test to verify that representative source regressions are rejected.
"""
import argparse
import json
import re
import sys
from pathlib import Path

from verify_yoo_modern_settings_entry import Scope, require, tokens

ROOT = Path(__file__).resolve().parents[1]
JAVA = 'app/src/main/java/dev/yoo/'
COMPONENTS = (
    'SettingsFeature', 'WechatApiFeature', 'AntiRecallFeature', 'QQMusicOrderFeature',
    'SnsAntiRecallFeature', 'ScheduledTaskFeature', 'QuickTerminateFeature', 'ScriptPluginFeature',
    'SwipeQuoteFeature', 'RemoveMomentsAdsFeature', 'InputHintFeature', 'FakeScanCameraFeature',
    'TypingReportBlockFeature', 'CallMediaLimitFeature', 'EmojiSaveFeature', 'ProfileIdFeature',
    'GameEmojiFeature', 'MessageDetailsFeature', 'ChatTimeStyleFeature', 'StatusTextLimitFeature',
)
VISIBLE_IDS = {
    'anti_recall', 'sns_anti_recall', 'qq_music_order', 'scheduled_task', 'quick_terminate',
    'script_plugin', 'swipe_quote', 'remove_moments_ads', 'input_hint', 'fake_scan_camera',
    'block_typing_report', 'emoji_save', 'call_media_limit', 'profile_id', 'game_emoji_result',
    'yoo_message_time', 'chat_time_style', 'status_text_limit',
}
ABSENT_PATHS = (
    JAVA + 'hooks/items/script/agent', JAVA + 'hooks/items/script/market',
    JAVA + 'hooks/items/quickread', JAVA + 'hooks/items/payment',
    JAVA + 'hooks/items/yooextra/YooExtraFeature.kt',
    JAVA + 'hooks/items/yooextra/YooExtraCacheKey.kt',
    JAVA + 'hooks/items/yooextra/GroupMemberHistorySettingsProvider.kt',
    JAVA + 'hooks/items/yooextra/RedPacketDetailsSettingsProvider.kt',
    JAVA + 'hooks/items/yooextra/SkipWebRiskSettingsProvider.kt',
    'app/src/main/java/com/termux', 'app/src/main/assets/terminal',
    'app/src/main/assets/script_plugin_agent_guide.md',
)
REMOVED_TYPES = (
    'QuickMarkReadFeature', 'QuickMarkReadRuntime', 'QuickMarkReadSettings',
    'QuickMarkReadSettingsProvider', 'YooExtraFeature', 'YooExtraCacheKey',
    'GroupMemberHistorySettingsProvider', 'RedPacketDetailsSettingsProvider',
    'SkipWebRiskSettingsProvider', 'ScriptPluginAgentClient', 'PluginMarketClient',
    'CodexWebServer', 'TermuxSessions', 'ProotEnvironment',
)
# These shared implementations remain because scheduled tasks or public scripts use them.
SHARED_FILES = (
    'hooks/items/selectedmessages/SelectedMessagesFeature.kt',
    'hooks/items/selectedmessages/ScheduledTaskSendSupport.kt',
    'hooks/items/selectedmessages/SelectedMessageModuleSender.kt',
    'hooks/items/selectedmessages/CustomMassSendSender.kt',
    'hooks/items/selectedmessages/OfficialMassSendSender.kt',
    'hooks/items/fakevoiceduration/FakeVoiceDurationFeature.kt',
    'hooks/items/fakevoiceduration/FakeVoiceDurationSettings.kt',
    'hooks/items/conversationgroup/ConversationGroupPickerSupport.kt',
    'hooks/items/shortvideo/FinderMediaDownloadSupport.kt',
    'hooks/items/protobuf/ProtobufPacketRuntime.java',
    'runtime/resources/ModuleResourceContext.kt', 'runtime/resources/ModuleResources.kt',
    'hooks/api/message/MessageSourceReader.java', 'hooks/api/message/MultiSelectMessageResolver.kt',
    'hooks/api/sns/WeChatSnsApi.kt', 'hooks/api/media/WeChatMediaApi.java',
)
SCRIPT_ABI_CLASSES = (
    'ScriptPluginRuntime', 'ScriptPluginBridge', 'ScriptFloatingGlassBarHandle',
    'ScriptDexKitBridge', 'ScriptWaBridge', 'ScriptAudioBridge', 'ScriptMessageBean', 'ScriptQuoteMsgBean',
)
API_ACCESSORS = (
    ('WeChatMessageApi', 'messages'), ('WeChatDatabaseApi', 'database'),
    ('WeChatAccountApi', 'account'), ('WeChatContactApi', 'contacts'),
    ('WeChatMessageStoreApi', 'messageStore'), ('WeChatConversationApi', 'conversations'),
    ('WeChatNotifyApi', 'notifyApi'), ('WeChatConfigApi', 'config'),
    ('WeChatNetworkApi', 'network'), ('WeChatUserApi', 'users'),
    ('WeChatChatroomApi', 'chatrooms'), ('WeChatStorageApi', 'storage'),
    ('WeChatMessageParseApi', 'messageParser'), ('WeChatMessageEventApi', 'messageEvents'),
    ('WeChatLocalMessageApi', 'localMessages'), ('WeChatUiApi', 'ui'),
    ('WeChatMediaApi', 'media'), ('WeChatPermissionApi', 'permissions'),
    ('WeChatDatabaseListenerApi', 'databaseChanges'), ('WeChatCurrentActivityApi', 'currentActivity'),
    ('WeChatActivityStartApi', 'activityStart'), ('WeChatMessageChangeApi', 'messageChanges'),
    ('WeChatConversationChangeApi', 'conversationChanges'), ('WeChatContactChangeApi', 'contactChanges'),
    ('WeChatChatroomChangeApi', 'chatroomChanges'), ('WeChatLifecycleApi', 'lifecycle'),
    ('WeChatDiagnosticsApi', 'diagnostics'), ('WeChatTaskApi', 'tasks'),
    ('WeChatMessageObserveApi', 'messageObserve'), ('WeChatChatPageApi', 'chatPage'),
    ('WeChatVersionApi', 'version'), ('WeChatTransferApi', 'transfers'),
    ('WeChatVerifyUserApi', 'verifyUsers'), ('WeChatSnsApi', 'snsApi'),
    ('MessageGroup', 'message'), ('ContactGroup', 'contact'), ('RuntimeGroup', 'runtime'),
    ('InteractionGroup', 'interaction'), ('PaymentGroup', 'payment'),
)


def verify(root, overrides=None, extra_paths=()):
    overrides = overrides or {}
    checks = []

    def text(relative):
        return overrides[relative] if relative in overrides else (root / relative).read_text(encoding='utf-8')

    def source(relative):
        return Scope(tokens(text(JAVA + relative)), relative)

    def check(name, run):
        try:
            run()
            checks.append({'name': name, 'status': 'PASS'})
        except (OSError, UnicodeError, ValueError) as error:
            checks.append({'name': name, 'status': 'FAIL', 'error': str(error)})

    def assembly():
        registered = re.findall(r'\.register\((\w+)\(\)\)', text(JAVA + 'product/FeatureAssembly.kt'))
        require(tuple(registered) == COMPONENTS, '20 assembled components or order changed')
        ids = re.findall(r'public static final String \w+ = "([a-z_]+)";', text(JAVA + 'product/FeatureCatalog.java'))
        require(len(ids) == 18 and set(ids) == VISIBLE_IDS, '18 visible feature IDs changed')
        declarations = []
        for path in (root / JAVA).rglob('*'):
            if path.suffix not in ('.java', '.kt'):
                continue
            relative = path.relative_to(root).as_posix()
            code = ' '.join(tokens(text(relative)))
            declarations += [name for name in re.findall(
                r'\bclass (\w+)[^{;]*? (?:extends|implements|:) (?:BaseFeature|Feature)\b', code)
                if name != 'BaseFeature']
        require(len(declarations) == 20 and set(declarations) == set(COMPONENTS),
                'unassembled feature implementation remains or assembled component missing: ' + str(declarations))

    def removed_sources():
        for relative in ABSENT_PATHS:
            path = root / relative
            remains = path.is_file() or path.is_dir() and any(item.is_file() for item in path.rglob('*'))
            require(not remains and relative not in extra_paths,
                    'removed implementation/asset remains: ' + relative)
        forbidden = re.compile(r'\b(?:' + '|'.join(REMOVED_TYPES) + r')\b')
        for path in (root / JAVA).rglob('*'):
            if path.suffix not in ('.java', '.kt'):
                continue
            code = ' '.join(tokens(text(path.relative_to(root).as_posix())))
            require(not forbidden.search(code), 'removed type referenced: ' + str(path.relative_to(root)))
            require(not re.search(r'\b(?:import|package) dev \. yoo \. hooks \. items \. script \. (?:agent|market)\b', code),
                    'removed Agent/market package referenced: ' + str(path.relative_to(root)))

    def message_details():
        feature = source('hooks/items/yooextra/MessageDetailsFeature.kt')
        feature.need('class MessageDetailsFeature : BaseFeature()',
                     'hooker = createMessageDetailsHooks(context, ::logError)',
                     'registerSettingsProvider(MessageDetailsSettingsProvider())',
                     'hooker?.installMessageDetails() == true', 'hooker?.installForwardedRecordTypes() == true',
                     'hooker?.destroy()', 'hooker = null')
        hooker = source('hooks/items/yooextra/MessageDetailsHooker.kt')
        hooker.need('private class MessageDetailsHooker(', 'override fun installMessageDetails(): Boolean',
                    'override fun installForwardedRecordTypes(): Boolean', 'override fun destroy()',
                    'MessageDetailsTemplate', 'MessageSourceReader')
        hooker.forbid('installGroupMemberHistory', 'installRedPacketDetails', 'installSkipWebRisk')

    def script_read_boundary():
        read_state = source('hooks/items/script/ScriptReadState.kt')
        require(read_state.body('fun bind(context: FeatureContext)').values == tokens('featureContext = context'),
                'binding ScriptReadState must perform zero work')
        read_state.forbid('DexInstallScheduler.schedule', 'markInstalled', 'subscribe', 'QuickMarkReadRuntime',
                          'Thread', 'postDelayed', 'preferences.registerOnSharedPreferenceChangeListener')
        entry = read_state.body('private fun nativeReadEntry(database: WeChatDatabaseApi): Pair<Method, Any>?')
        entry.body('DexInstallScheduler.runDexKitTask').need(
            'val context = featureContext ?: return@runDexKitTask',
            'val runtimeKey = methodCacheKey(context)',
            'resolvedRuntimeKey != runtimeKey || resolvedClassLoader !== classLoader',
            'nativeMarkReadMethod = null', 'nativeMarkReadStorage = null',
            'nativeMarkReadMethod ?: locateNativeMarkReadMethod(context, runtimeKey)')
        read_state.body('fun markAllRead(context: Context?, showToast: Boolean): Int').need('nativeReadEntry(database)')
        read_state.body('fun markConversationRead(context: Context?, username: String?, showToast: Boolean): Boolean').need('nativeReadEntry(database)')
        script = source('hooks/items/script/ScriptPluginFeature.kt')
        script.body('override fun onFeatureInstall(context: FeatureContext)').need('ScriptReadState.bind(context)')
        for relative in ('runtime/HostRuntime.java', 'hooks/core/FeatureManager.kt',
                         'product/FeatureAssembly.kt', 'hooks/items/script/ScriptPluginFeature.kt'):
            source(relative).forbid('ScriptReadState.markAllRead', 'ScriptReadState.markConversationRead',
                                    'ScriptReadState.install', 'QuickMarkReadRuntime', 'QuickMarkReadFeature')
        bridge = source('hooks/items/script/ScriptWaBridge.kt')
        bridge.body('fun clearUnread(talker: String?): Boolean').need(
            'return ScriptReadState.markConversationRead(bridge.hostContext, talker, false)')
        bridge.body('fun clearAllUnread(): Boolean').need(
            'ScriptReadState.markAllRead(bridge.hostContext, false)',
            'WeChatApis.message().conversations()?.getTotalUnreadCount() == 0')

    def public_apis():
        api = source('hooks/api/core/WeChatApis.java')
        for return_type, method in API_ACCESSORS:
            api.need('public static ' + return_type + ' ' + method + '()')
        for name in SCRIPT_ABI_CLASSES:
            owner = {'ScriptFloatingGlassBarHandle': 'ScriptPluginBridge',
                     'ScriptQuoteMsgBean': 'ScriptMessageBean'}.get(name, name)
            relative = 'hooks/items/script/' + owner + '.kt'
            source(relative).need(('object ' if name == 'ScriptPluginRuntime' else 'class ') + name)
        for relative in ('docs/WECHAT_APIS.md', 'docs/SCRIPT_PLUGIN_API.md',
                         'app/compat/public-api-yoo-1.4.0.map'):
            require(bool(text(relative).strip()), 'public ABI documentation/mapping missing: ' + relative)

    def proguard():
        rules = Scope(tokens(text('app/proguard-rules.pro')), 'proguard-rules.pro')
        rules.need('-applymapping compat/public-api-yoo-1.4.0.map')
        for name in SCRIPT_ABI_CLASSES:
            rules.need('-keep class dev.yoo.hooks.items.script.' + name + ' { *; }')
        for name in ('dev.yoo.hooks.api.core.WeChatApis', 'dev.yoo.hooks.api.runtime.WeChatDatabaseApi',
                     'dev.yoo.hooks.api.model.WeChatMessage', 'dev.yoo.hooks.items.protobuf.ProtobufPacketRuntime$Packet',
                     'dev.yoo.utils.KavaReflector', 'dev.yoo.loader.utils.NativeLibraryLoader',
                     'dev.yoo.runtime.YooModule', 'dev.yoo.compat.xposed.**',
                     'me.yun.bsh.rust.**', 'bshrs.**', 'me.yun.silk.**'):
            rules.need('-keep class ' + name + ' { *; }')
        rules.forbid('dev.yoo.hooks.items.script.agent.**', 'com.termux.terminal.**')

    def shared_support():
        for relative in SHARED_FILES:
            require(bool(text(JAVA + relative).strip()), 'public/shared support removed: ' + relative)
        source('hooks/items/selectedmessages/SelectedMessagesFeature.kt').need('internal class SelectedMessagesHooker(')
        source('hooks/items/selectedmessages/ScheduledTaskSendSupport.kt').need('scheduleOnly = true')
        voice = source('hooks/items/fakevoiceduration/FakeVoiceDurationFeature.kt')
        voice.need('fun isEnabled(context: Context?): Boolean', 'fun durationMillis(context: Context?): Int')
        voice.forbid('BaseFeature', 'registerSettingsProvider', 'onFeatureInstall')

    def dependencies():
        build = ' '.join(tokens(text('app/build.gradle.kts')))
        dependencies = re.findall(r'\b(?:implementation|api|runtimeOnly|compileOnly) \( "([^"\n]+)"', build)
        require(not any(re.search(r'jadx|termux|terminal|proot|smali-baksmali', name, re.I) for name in dependencies),
                'Agent/terminal-only dependency remains: ' + str(dependencies))
        require('com.android.tools.smali:smali-dexlib2:3.0.9' in dependencies,
                'local plugin legacy DEX compatibility dependency must remain')
        require('com.squareup.okhttp3:okhttp:4.12.0' in dependencies, 'public script HTTP support removed')

    for name, run in (
        ('18 visible features and exact 20 assembled implementations', assembly),
        ('unavailable Agent/market/terminal/QuickRead/aggregate source absent', removed_sources),
        ('message time/details and forwarded-record lifecycle retained', message_details),
        ('script read API binds without startup work and locates only on invocation', script_read_boundary),
        ('public WeChat and script entry signatures plus docs/mapping retained', public_apis),
        ('public JNI/reflection/script ProGuard contracts retained', proguard),
        ('scheduled sender, shared media/parser/resource support retained', shared_support),
        ('Agent-only dependencies removed; plugin DEX/HTTP dependencies retained', dependencies),
    ):
        check(name, run)
    return checks


def self_test(root):
    cases = (
        ('assembly removal', JAVA + 'product/FeatureAssembly.kt', '.register(WechatApiFeature())', '', 0),
        ('binding starts read work', JAVA + 'hooks/items/script/ScriptReadState.kt',
         'featureContext = context', 'featureContext = context\n        markAllRead(context.hostContext(), false)', 3),
        ('read retries scheduled', JAVA + 'hooks/items/script/ScriptReadState.kt',
         'featureContext = context', 'featureContext = context\n        DexInstallScheduler.schedule("read") {}', 3),
        ('script read API removed', JAVA + 'hooks/items/script/ScriptWaBridge.kt',
         'fun clearUnread(talker: String?): Boolean', 'fun removedClearUnread(talker: String?): Boolean', 3),
        ('public API removed', JAVA + 'hooks/api/core/WeChatApis.java',
         'public static WeChatDatabaseApi database()', 'private static WeChatDatabaseApi removedDatabase()', 4),
        ('ProGuard rule removed', 'app/proguard-rules.pro',
         '-keep class dev.yoo.hooks.items.script.ScriptWaBridge { *; }', '', 5),
        ('Agent dependency restored', 'app/build.gradle.kts',
         'implementation("com.squareup.okhttp3:okhttp:4.12.0")',
         'implementation("com.squareup.okhttp3:okhttp:4.12.0")\n    implementation("io.github.skylot:jadx-core:1.5.1")', 7),
    )
    results = []
    for name, relative, old, new, check_index in cases:
        original = (root / relative).read_text(encoding='utf-8')
        require(original.count(old) == 1, 'self-test mutation anchor changed: ' + name)
        checks = verify(root, {relative: original.replace(old, new)})
        require(checks[check_index]['status'] == 'FAIL', 'missed expected regression: ' + name)
        results.append({'name': name, 'status': 'REJECTED'})
    checks = verify(root, extra_paths=(JAVA + 'hooks/items/script/agent',))
    require(checks[1]['status'] == 'FAIL', 'missed restored Agent source')
    results.append({'name': 'Agent directory restored', 'status': 'REJECTED'})
    return results


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--root', type=Path, default=ROOT)
    parser.add_argument('--self-test', action='store_true')
    args = parser.parse_args()
    report = {'status': 'FAIL', 'scope': 'Static source pruning contracts; not compilation, APK ABI or device verification.'}
    try:
        report['checks'] = verify(args.root)
        require(len(report['checks']) == 8, 'incomplete check inventory')
        if args.self_test:
            require(all(item['status'] == 'PASS' for item in report['checks']), 'self-test requires a passing source baseline')
            report['mutations'] = self_test(args.root)
        report['status'] = 'PASS' if all(item['status'] == 'PASS' for item in report['checks']) else 'FAIL'
    except (OSError, UnicodeError, ValueError) as error:
        report['error'] = str(error)
    print(json.dumps(report, ensure_ascii=False, indent=2))
    return 0 if report['status'] == 'PASS' else 1


if __name__ == '__main__':
    sys.exit(main())
