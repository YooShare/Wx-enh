#!/usr/bin/env python3
"""Offline contracts for production chat + Moments ScheduledTaskSettings and occurrence policy.

No Gradle, Android account, alarm scheduling, runtime.start/executeNow or sender is called.
Context/storage are boundary stubs that fail on access. JSON, Kotlin and JUnit use real jars.
Production UI/runtime source checks below are static checks, not execution or ART evidence.
"""
from pathlib import Path
import argparse
import os
import shlex
import subprocess
import tempfile
from verify_yoo_ui_source import function

ROOT = Path(__file__).resolve().parents[1]
CACHE = Path(os.environ.get('GRADLE_USER_HOME', str(Path.home() / '.gradle'))) / 'caches/modules-2/files-2.1'
TOOLCHAIN = ROOT.parent / 'toolchain'


def cached(group, artifact, version=None, required=True):
    base = CACHE / group / artifact
    candidates = sorted((base / version).glob('*/*.jar')) if version else sorted(base.glob('*/*/*.jar'))
    candidates = [p for p in candidates if not p.name.endswith(('-sources.jar', '-javadoc.jar'))]
    if candidates:
        return candidates[-1]
    if required:
        raise SystemExit(f'Missing offline dependency {group}:{artifact}:{version or "*"}')
    return None


def jar(explicit, environment, filename, group, artifact, version):
    value = explicit or os.environ.get(environment)
    path = Path(value).expanduser() if value else TOOLCHAIN / filename
    if path.is_file():
        return path.resolve()
    return cached(group, artifact, version)


def static_scope_checks():
    runtime = (ROOT / 'app/src/main/java/dev/yoo/hooks/items/scheduledtask/ScheduledTaskFeature.kt').read_text(encoding='utf-8')
    for required in ('sendMomentsTask(', 'WeChatApis.snsApi()', 'snsApi.uploadText(content)',
                     'snsApi.uploadTextAndPicList(content, images)', 'snsApi.uploadTextAndVideo(content, video)',
                     'sendSnapshotsTask(', 'sendOfficialTask(', 'enqueueScheduledSnapshots(',
                     'enqueueScheduledItems(', 'runOnMainAtExact(', 'finishImmediateTask(',
                     'ScheduledTaskSchedulePolicy.evaluate(', 'ScheduledTaskSendSupport.attach(',
                     'ScheduledTaskSendSupport.install()', 'ScheduledTaskSendSupport.detach()'):
        assert required in runtime, f'Missing preserved scheduler contract: {required}'
    settings = (ROOT / 'app/src/main/java/dev/yoo/hooks/items/scheduledtask/ScheduledTaskSettings.kt').read_text(encoding='utf-8')
    for required in ('TARGET_MOMENTS = 1', 'momentsTypeIsValid(', 'normalizedMomentsItems(',
                     'momentsValidationError(', 'isSupportedChatTask(', 'isSupportedMomentsTask('):
        assert required in settings, f'Missing Moments/chat contract: {required}'
    sections = (ROOT / 'app/src/main/java/dev/yoo/ui/miuix/MiuixSettingsPageSections.kt').read_text(encoding='utf-8')
    # Scope preserved scheduler functions by their balanced bodies, independent
    # of unrelated neighboring pages removed from the focused product.
    own = '\n'.join(function(sections, name) for name in (
        'ScheduledTaskMiuixPage', 'ScheduledTaskMainPage', 'ScheduledTaskEditorPage',
        'ScheduledTaskWeekdayRow', 'ScheduledTaskChatContentRows', 'ScheduledTaskMomentsContentRows',
        'showScheduledTaskDateTimePicker', 'showScheduledTaskTimeActionPicker', 'showScheduledTaskSecondPicker'))
    for required in ('ScheduledTaskChatContentRows(', 'ScheduledTaskMomentsContentRows(',
                     'scheduledTaskTargetTypeChoices()', 'scheduledTaskMomentsTypeChoices()',
                     'ContactPickerPage(', 'FavoritePickerPage(', 'ScheduledTaskFilePickerBridge.launch(',
                     'showScheduledTaskDateTimePicker(', 'showScheduledTaskSecondPicker(',
                     '新增计划时间', '每周', '超时补发', '立即执行', '删除任务', '朋友圈发布'):
        assert required in own, f'Missing scheduled-task UI contract: {required}'
    main_page = function(sections, 'ScheduledTaskMainPage')
    assert '任务列表(${tasks.size})' in main_page and 'ScheduledTaskAddButton(onClick = onAdd)' in main_page
    assert '还没有任务，点击下方加号创建定时任务。' in main_page
    assert '发送计划' not in main_page and '启用定时任务' not in main_page and 'floatingActions =' not in main_page
    feature_controls = (ROOT / 'app/src/main/java/dev/yoo/ui/FeatureControlRow.kt').read_text(encoding='utf-8')
    assert 'FeatureCatalog.SCHEDULE to TogglePreference(ScheduledTaskSettings.PREFS_NAME, ScheduledTaskSettings.KEY_ENABLE' in feature_controls
    assert 'useHomeSearchStyle = true' in own and 'delimiter = "|"' in own
    assert 'minLines = 1' in own and 'minimumFieldHeight = 48.dp' not in own
    assert 'useSecondaryVariantSurface = true' in own and 'useSettingsRowTypography = true' in own
    assert 'SettingsActionRow(' in own
    print('Static scope PASS: task list/add control, external scheduler master, styled fields/selectors; chat/Moments plans retained.', flush=True)


STUBS = {
    'android/content/Context.java': 'package android.content; public class Context {}',
    'android/content/SharedPreferences.java': '''package android.content;
public interface SharedPreferences {
 boolean getBoolean(String key, boolean fallback);
 String getString(String key, String fallback);
 Editor edit();
 interface Editor {
  Editor putBoolean(String key, boolean value);
  Editor putString(String key, String value);
  void apply();
 }
}''',
    'dev/yoo/preferences/YooStorage.java': '''package dev.yoo.preferences;
public final class YooStorage {
 public static android.content.SharedPreferences preferences(android.content.Context context, String name) {
  throw new AssertionError("Contract tests must stay detached from host storage");
 }
}''',
    'wxenh/scheduled/ScheduledSuite.java': '''package wxenh.scheduled;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.internal.TextListener;
import org.junit.runner.JUnitCore;
import org.junit.runner.Result;
import org.junit.runner.notification.Failure;
import org.junit.runner.notification.RunListener;
public final class ScheduledSuite {
 public static void main(String[] args) throws Exception {
  Class<?> type = Class.forName(args[0]); int expected = 0;
  for (Method method : type.getDeclaredMethods()) if (method.isAnnotationPresent(Test.class)) expected++;
  AtomicInteger skipped = new AtomicInteger();
  JUnitCore junit = new JUnitCore(); junit.addListener(new TextListener(System.out));
  junit.addListener(new RunListener() { public void testAssumptionFailure(Failure f) { skipped.incrementAndGet(); }});
  Result result = junit.run(type);
  if (!result.wasSuccessful() || expected == 0 || result.getRunCount() != expected
      || result.getIgnoreCount() != 0 || skipped.get() != 0) {
   throw new AssertionError("Incomplete scheduled-task suite: expected=" + expected + ", run="
     + result.getRunCount() + ", ignored=" + result.getIgnoreCount() + ", skipped=" + skipped.get());
  }
  System.out.println("Scheduled-task contracts fully executed: " + expected + " tests; skipped=0");
 }
}''',
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--junit-jar')
    parser.add_argument('--hamcrest-jar')
    parser.add_argument('--json-jar')
    args = parser.parse_args()
    static_scope_checks()
    compiler_jar = (cached('org.jetbrains.kotlin', 'kotlin-compiler-embeddable', '2.4.20', False)
                    or cached('org.jetbrains.kotlin', 'kotlin-compiler-embeddable'))
    version = compiler_jar.parents[1].name
    compiler = [compiler_jar]
    for artifact in ('kotlin-stdlib', 'kotlin-script-runtime', 'kotlin-reflect', 'kotlin-daemon-embeddable'):
        value = (cached('org.jetbrains.kotlin', artifact, version, False)
                 or cached('org.jetbrains.kotlin', artifact, required=False))
        if value:
            compiler.append(value)
    for group, artifact in (('org.jetbrains.kotlinx', 'kotlinx-coroutines-core-jvm'),
                            ('org.jetbrains.intellij.deps', 'trove4j'), ('org.jetbrains', 'annotations')):
        value = cached(group, artifact, required=False)
        if value:
            compiler.append(value)
    runtime = [cached('org.jetbrains.kotlin', 'kotlin-stdlib', version),
               jar(args.junit_jar, 'JUNIT_JAR', 'junit-4.13.2.jar', 'junit', 'junit', '4.13.2'),
               jar(args.hamcrest_jar, 'HAMCREST_JAR', 'hamcrest-core-1.3.jar', 'org.hamcrest', 'hamcrest-core', '1.3'),
               jar(args.json_jar, 'JSON_JAR', 'json-20240303.jar', 'org.json', 'json', '20240303')]
    sources = [ROOT / 'app/src/main/java/dev/yoo/hooks/items/scheduledtask/ScheduledTaskSettings.kt',
               ROOT / 'app/src/main/java/dev/yoo/hooks/items/scheduledtask/ScheduledTaskSchedulePolicy.kt',
               ROOT / 'app/src/test/java/dev/yoo/hooks/items/scheduledtask/YooScheduledTaskContractTest.kt']
    java = shlex.split(os.environ.get('JAVA', 'java'))
    javac = shlex.split(os.environ.get('JAVAC', 'javac'))
    with tempfile.TemporaryDirectory(prefix='wxenh-scheduled-tests-') as temporary:
        temp = Path(temporary)
        classes = temp / 'classes'; classes.mkdir()
        stubs = []
        for name, text in STUBS.items():
            path = temp / 'stubs' / name; path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text.strip() + '\n', encoding='utf-8'); stubs.append(path)
        cp = os.pathsep.join(map(str, [classes] + runtime))
        subprocess.run(javac + ['-encoding', 'UTF-8', '-source', '17', '-target', '17',
                                '-cp', cp, '-d', str(classes)] + list(map(str, stubs)), check=True)
        subprocess.run(java + ['-Xmx512m', '-cp', os.pathsep.join(map(str, compiler)),
                                'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-no-stdlib', '-no-reflect',
                                '-jvm-target', '17', '-module-name', 'wxenh_scheduled_contracts',
                                '-classpath', cp, '-d', str(classes)] + list(map(str, sources)), check=True)
        subprocess.run(java + ['-cp', cp, 'wxenh.scheduled.ScheduledSuite',
                                'dev.yoo.hooks.items.scheduledtask.YooScheduledTaskContractTest'], check=True)


if __name__ == '__main__':
    main()
