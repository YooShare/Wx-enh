#!/usr/bin/env python3
"""Static contract gate for the five additions on the pinned 78/80 target APKs.

Reads only source files and previously generated DEX reports. It neither executes APK
code nor starts Gradle, accesses an account, or performs network/device actions.
"""
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[1]
EVIDENCE = ROOT.parent / 'toolchain/wxenh-five'
SAMPLES = {
    '78': ('41f7dc1f720767fa78fa20dd13ea034b817bbf6ebd23dfd1324c647499c9c1ba', 'cn'),
    '80': ('024c53bfc192c463d56b66a676d9133f6d5b1cdcd435601d02d4f6632a333152', 'nn'),
}

def require(condition, message):
    if not condition:
        raise AssertionError(message)

def source(path):
    return (ROOT / path).read_text(encoding='utf-8')

def main():
    reports = {}
    for version, (sha, typing_owner) in SAMPLES.items():
        report = (EVIDENCE / f'host-{version}-v3.txt').read_text(encoding='utf-8')
        require(report.splitlines()[0] == f'APK 微信_8.0.{version}.apk SHA256 {sha}',
                f'{version}: wrong sample fingerprint')
        reports[version] = report
        require(f'Lcom/tencent/mm/ui/chatting/component/{typing_owner};->u0(I)V' in report,
                f'{version}: expected typing signature is not in evidence')
        require('MicroMsg.SignallingComponent' in report and
                '[doDirectSend] mChattingContext is null!' in report,
                f'{version}: typing anchors missing')
        require('MicroMsg.DeviceOccupy' in report and
                'isMultiTalking' in report and 'isCameraUsing' in report and
                'isVoiceUsing' in report and
                'checkAppBrandVoiceUsingAndShowToast isVoiceUsing:%b, isCameraUsing:%b' in report,
                f'{version}: call-media evidence incomplete')
        for anchor in ('getSnsUploadManager', 'setContentDes', 'addImageMediaObjByPath',
                       'addSightObjectByPath', 'produceSightByPath', 'commit sns info ret %d',
                       'checkPostInUI'):
            require(anchor in report, f'{version}: SNS publish anchor missing: {anchor}')
        require('VoipCheckIsDeviceUsingEvent' in report,
                f'{version}: chat media-use event missing')
        require('msg is null!' in report and 'context item select failed, null dataTag' in report,
                f'{version}: message context-menu anchors missing')
        require('Lcom/tencent/mm/plugin/profile/ui/ContactInfoUI;' in report and
                'Lcom/tencent/mm/chatroom/ui/ChatroomInfoUI;' in report and
                'MATCH profile,stable classes' in report and 'Contact_User' in report and 'RoomInfo_Id' in report,
                f'{version}: profile page/classes/extras missing')
        require(f'ContactInfoUI;->onCreate(Landroid/os/Bundle;)V' in report and
                f'ChatroomInfoUI;->initView()V' in report,
                f'{version}: profile lifecycle evidence missing')

    for version in SAMPLES:
        report = (EVIDENCE / f'host-{version}-v3.txt').read_text(encoding='utf-8')
        require('Lcom/tencent/mm/plugin/emoji/provider/EmotionContentProvider;' in report,
                f'{version}: emoji local provider missing')
        require('getEmojiByMd5' in report and 'getAccPath' in report and
                'getDecryptPath decrypt %s' in report and
                'Lcom/tencent/mm/feature/emoji/' in report and
                'Lcom/tencent/mm/api/IEmojiInfo;' in report and
                'Lcom/tencent/mm/plugin/emoji/provider/EmotionContentProvider;' in report and
                'MicroMsg.emoji.EmojiFileEncryptMgr' in report and
                'decode emoji file failed. path is no exist :%s ' in report,
                f'{version}: emoji cache/decode evidence incomplete')
        require('Lcom/tencent/mm/plugin/gif/MMWXGFJNI;->nativeWxamToGif([B)[B' in report,
                f'{version}: WXAM-to-GIF converter missing')

    assembly = source('app/src/main/java/dev/yoo/product/FeatureAssembly.kt')
    registered = re.findall(r'\.register\((\w+)\(\)\)', assembly)
    original_prefix = ['SettingsFeature', 'WechatApiFeature', 'AntiRecallFeature', 'QQMusicOrderFeature',
                       'SnsAntiRecallFeature', 'ScheduledTaskFeature', 'QuickTerminateFeature',
                       'ScriptPluginFeature', 'SwipeQuoteFeature', 'RemoveMomentsAdsFeature',
                       'InputHintFeature', 'FakeScanCameraFeature']
    require(registered[:len(original_prefix)] == original_prefix,
            'Existing feature assembly order/registrations changed')
    for feature in ('TypingReportBlockFeature', 'CallMediaLimitFeature', 'EmojiSaveFeature', 'ProfileIdFeature'):
        require(registered.count(feature) == 1, f'{feature} not registered exactly once')

    catalog = source('app/src/main/java/dev/yoo/product/FeatureCatalog.java')
    for feature_id in ('block_typing_report', 'call_media_limit', 'emoji_save', 'profile_id'):
        require(f'"{feature_id}"' in catalog, f'Missing feature catalog id: {feature_id}')
    for settings_path in (
        'app/src/main/java/dev/yoo/hooks/items/typingreport/TypingReportBlockSettings.kt',
        'app/src/main/java/dev/yoo/hooks/items/callmedialimit/CallMediaLimitSettings.kt',
        'app/src/main/java/dev/yoo/hooks/items/emojisave/EmojiSaveSettings.kt',
        'app/src/main/java/dev/yoo/hooks/items/profileid/ProfileIdSettings.kt'):
        settings = source(settings_path)
        require('DEFAULT_ENABLE = false' in settings, f'New feature is not default-off: {settings_path}')
        require('Hchat_' not in settings and 'hchat_' not in settings,
                f'Legacy branded config name added: {settings_path}')

    settings = source('app/src/main/java/dev/yoo/hooks/items/scheduledtask/ScheduledTaskSettings.kt')
    runtime = source('app/src/main/java/dev/yoo/hooks/items/scheduledtask/ScheduledTaskFeature.kt')
    screens = source('app/src/main/java/dev/yoo/ui/FeatureScreens.kt')
    home = source('app/src/main/java/dev/yoo/ui/HomeFeatureIndex.kt')
    profile = source('app/src/main/java/dev/yoo/hooks/items/profileid/ProfileIdFeature.kt')
    profile_id = profile.split('private fun resolveProfileId(', 1)[1].split('private fun isChatroomId(', 1)[0]
    require('getStringExtra(CONTACT_USER)' in profile_id and 'getStringExtra(ROOM_INFO_ID)' in profile_id,
            'Profile ID source does not use only verified page IDs')
    require('intent.extras' not in profile_id and 'Contact_Username' not in profile_id,
            'Profile ID resolver scans unverified extras')
    require('expand_room_member' in profile and 'see_room_member' in profile and 'room_name' in profile,
            'Profile Preference anchor order missing for current targets')
    for token in ('TARGET_MOMENTS = 1', 'isSupportedChatTask(', 'isSupportedMomentsTask(',
                  'momentsValidationError(', 'normalizedMomentsItems(', 'obj.put("momentsType", task.momentsType)'):
        require(token in settings, f'Missing scheduler model contract: {token}')
    for token in ('sendMomentsTask(', 'snsApi.uploadText(content)',
                  'snsApi.uploadTextAndPicList(content, images)',
                  'snsApi.uploadTextAndVideo(content, video)', 'snsApi.uploadVideo(video)',
                  'ScheduledTaskSchedulePolicy.evaluate(', 'ScheduledTaskSendSupport.install()'):
        require(token in runtime, f'Missing scheduler runtime path: {token}')
    policy = source('app/src/main/java/dev/yoo/ui/FeatureUiPolicy.kt')
    controls = source('app/src/main/java/dev/yoo/ui/FeatureControlRow.kt')
    for feature_id, settings_object in (('GESTURES', 'SwipeQuoteSettings'),
                                        ('SNS_ANTI_RECALL', 'SnsAntiRecallSettings')):
        require(f'FeatureCatalog.{feature_id} to TogglePreference(' in controls,
                f'{feature_id} homepage master switch is missing')
        require(f'readValue = {settings_object}::homeEnabled' in controls,
                f'{feature_id} homepage master must preserve legacy child state')
    for feature_id in ('TYPING_REPORT_BLOCK', 'CALL_MEDIA_LIMIT', 'EMOJI_SAVE', 'PROFILE_ID'):
        require(f'FeatureCatalog.{feature_id}' in policy and f'FeatureCatalog.{feature_id} ->' not in screens,
                f'{feature_id} should be a direct homepage switch, not a detail route')
        require(f'FeatureCatalog.{feature_id} to TogglePreference(' in controls,
                f'{feature_id} direct switch is missing its existing preference mapping')
    require('Spec("chat"' in home and 'Spec("moments"' in home and
            'Spec("tools"' in home and 'Spec("enhance"' in home,
            'New functions missing from the four classified homepage groups')
    require('Privacy' not in settings and 'visibleScope' not in settings,
            'Unexpected invented Moments visibility setting found')
    print('Added-feature static gate PASS: target APK hashes 78/80; 4 feature registrations/defaults/direct-switch mappings; four homepage groups; chat + Moments task model/runtime; no invented visibility setting.')

if __name__ == '__main__':
    main()
