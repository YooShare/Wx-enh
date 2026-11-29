#!/usr/bin/env python3
"""Offline contracts for real chatroom batching, models and extracted script list methods.

Compiles current source, never app/build output. WeChat DB/contact/DexFinder are tiny
fixtures, not locator/SQLite/ART evidence. No Gradle, network, accounts or attachments.
Optional --mutation proves duplicate scans and per-group name reads are rejected.
JAVA/JAVAC may include wrapper arguments; KOTLIN_CACHE selects an existing local cache.
"""
from pathlib import Path
import argparse
import hashlib
import os
import shlex
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
CACHE = Path(os.environ.get('KOTLIN_CACHE', str(Path.home() / '.gradle/caches/modules-2/files-2.1')))
SOURCE = ROOT / 'app/src/main/java'


def cached(group, artifact, version=None, required=True):
    base = CACHE / group / artifact
    matches = sorted((base / version).glob('*/*.jar')) if version else sorted(base.glob('*/*/*.jar'))
    matches = [p for p in matches if not p.name.endswith(('-sources.jar', '-javadoc.jar'))]
    if matches:
        return matches[-1]
    if required:
        raise SystemExit(f'Missing local dependency: {group}:{artifact}; this runner stays offline')
    return None


def between(text, start, end):
    left = text.find(start)
    right = text.find(end, left + len(start))
    if left < 0 or right < 0:
        raise SystemExit(f'Missing production extraction boundary: {start}')
    return text[left:right]


STUBS = {
    'android/text/TextUtils.java': '''package android.text;
public class TextUtils {
    public static boolean isEmpty(CharSequence s) { return s == null || s.length() == 0; }
}''',
    'dev/yoo/dexkit/DexFinder.java': '''package dev.yoo.dexkit;
import java.lang.reflect.Constructor; import java.util.*;
public class DexFinder {
    public Class<?> netQueueClass;
    public List<Class<?>> netQueueCandidateClasses = new ArrayList<>();
    public Constructor<?> addChatroomMemberCtor, inviteChatroomMemberCtor, delChatroomMemberCtor;
}''',
    'dev/yoo/hooks/api/net/WeChatNetworkDispatcher.java': '''package dev.yoo.hooks.api.net;
import java.util.List;
public class WeChatNetworkDispatcher {
    public boolean send(Object scene) { throw new AssertionError("Network must not run"); }
    public void hookNetworkQueue(Class<?> c, List<Class<?>> candidates) { throw new AssertionError("Hook must not run"); }
}''',
    'dev/yoo/utils/KavaReflector.java': '''package dev.yoo.utils;
import java.lang.reflect.Constructor;
public class KavaReflector {
    public static Object newInstance(Constructor<?> c, Object... args) { throw new AssertionError("Reflection must not run"); }
}''',
    'dev/yoo/hooks/api/contact/WeChatContactApi.java': '''package dev.yoo.hooks.api.contact;
import java.util.*; import dev.yoo.hooks.api.model.WeChatContact;
public class WeChatContactApi {
    public List<WeChatContact> groups = new ArrayList<>();
    public int groupReads, displayNameReads;
    public boolean isAvailable() { return true; }
    public boolean isGroup(String id) { return id != null && (id.endsWith("@chatroom") || id.endsWith("@im.chatroom")); }
    public List<WeChatContact> getGroups() { groupReads++; return new ArrayList<>(groups); }
    public String getDisplayName(String id) {
        displayNameReads++;
        for (WeChatContact c : groups) if (c != null && c.wxId.equals(id)) return c.displayName();
        return id;
    }
    public List<String> getGroupMemberIds(String id) { throw new AssertionError("Member API must not run"); }
    public String getGroupMemberDisplayName(String room, String id) { throw new AssertionError("Member API must not run"); }
    public String getGroupMemberRoomDisplayName(String room, String id) { throw new AssertionError("Member API must not run"); }
}''',
    'dev/yoo/hooks/api/runtime/WeChatDatabaseApi.java': '''package dev.yoo.hooks.api.runtime;
import java.util.*;
public class WeChatDatabaseApi {
    public final List<String> sql = new ArrayList<>();
    public final List<List<String>> binds = new ArrayList<>();
    public final Map<String,List<Map<String,Object>>> rows = new LinkedHashMap<>();
    public final List<Map<String,Object>> injected = new ArrayList<>();
    public int throwBatch = -1, emptyBatch = -1, scalarReads;
    public boolean isAvailable() { return true; }
    public List<Map<String,Object>> query(String query, String[] args) {
        sql.add(query);
        binds.add(args == null ? Collections.emptyList() : new ArrayList<>(Arrays.asList(args)));
        int batch = sql.size() - 1;
        if (batch == throwBatch) throw new IllegalStateException("fixture query failure");
        if (batch == emptyBatch) return new ArrayList<>();
        List<Map<String,Object>> result = new ArrayList<>();
        if (args != null) for (int i = args.length - 1; i >= 0; i--) {
            result.addAll(rows.getOrDefault(args[i], Collections.emptyList()));
        }
        result.addAll(injected); // Deliberately differ from contact order.
        return result;
    }
    public String queryFirstString(String query, String[] args, String column) {
        scalarReads++; throw new AssertionError("No per-room scalar SQL allowed");
    }
}''',
    'dev/yoo/hooks/api/core/WeChatApis.java': '''package dev.yoo.hooks.api.core;
import dev.yoo.hooks.api.contact.*;
public class WeChatApis {
    public static WeChatContactApi contacts;
    public static WeChatChatroomApi chatrooms;
    private static final ContactScope SCOPE = new ContactScope();
    public static ContactScope contact() { return SCOPE; }
    public static class ContactScope {
        public WeChatContactApi contacts() { return contacts; }
        public WeChatChatroomApi chatrooms() { return chatrooms; }
    }
}'''
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--mutation', choices=['duplicate-scan', 'per-group-name'])
    args = parser.parse_args()
    compiler_jar = cached('org.jetbrains.kotlin', 'kotlin-compiler-embeddable')
    version = compiler_jar.parents[1].name
    compiler = [compiler_jar]
    for artifact in ('kotlin-stdlib', 'kotlin-script-runtime', 'kotlin-reflect', 'kotlin-daemon-embeddable'):
        jar = cached('org.jetbrains.kotlin', artifact, version, False) or cached('org.jetbrains.kotlin', artifact, required=False)
        if jar:
            compiler.append(jar)
    for group, artifact in (('org.jetbrains.kotlinx', 'kotlinx-coroutines-core-jvm'),
                            ('org.jetbrains.intellij.deps', 'trove4j'), ('org.jetbrains', 'annotations')):
        jar = cached(group, artifact, required=False)
        if jar:
            compiler.append(jar)
    stdlib = cached('org.jetbrains.kotlin', 'kotlin-stdlib', version)
    annotations = cached('org.jetbrains', 'annotations', required=False)
    java = shlex.split(os.environ.get('JAVA', 'java'))
    javac = shlex.split(os.environ.get('JAVAC', 'javac'))
    api_path = SOURCE / 'dev/yoo/hooks/api/contact/WeChatChatroomApi.java'
    bridge_path = SOURCE / 'dev/yoo/hooks/items/script/ScriptWaBridge.kt'
    api = api_path.read_text()
    bridge = bridge_path.read_text()
    methods = between(bridge, '    private fun rawGroupList(', '    fun getGroupMemberListInfo(')
    helpers = between(bridge, '    private fun firstNotBlank(', '    private data class ParsedAtContent(')
    if args.mutation == 'duplicate-scan':
        needle = 'getChatrooms(groupContacts)'
        if needle not in methods:
            raise SystemExit('Duplicate-scan mutation boundary missing')
        methods = methods.replace(needle, 'getChatrooms()', 1)
    elif args.mutation == 'per-group-name':
        needle = 'String name = !TextUtils.isEmpty(contact.nickname) ? contact.nickname : contact.wxId;'
        if needle not in api:
            raise SystemExit('Per-group-name mutation boundary missing')
        api = api.replace(needle, 'String name = getChatroomName(contact.wxId);', 1)
    for path in (api_path, bridge_path, SOURCE / 'me/hd/wauxv/data/bean/info/GroupInfo.java'):
        print(f'Source SHA256 {path.relative_to(ROOT)}: {hashlib.sha256(path.read_bytes()).hexdigest()}', flush=True)
    print('Fresh offline production-source fixture; not device/SQLite/ART/interpreter verification.', flush=True)
    with tempfile.TemporaryDirectory(prefix='yoo-group-list-batch-') as temporary:
        temp = Path(temporary)
        classes = temp / 'classes'
        classes.mkdir()
        generated = []
        for name, text in STUBS.items():
            target = temp / name
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(text)
            generated.append(target)
        runtime = [classes, stdlib] + ([annotations] if annotations else [])
        cp = os.pathsep.join(map(str, runtime))
        def run(command):
            subprocess.run(command, cwd=ROOT, check=True, timeout=120)
        def kotlin(sources, destination, classpath, module):
            run(java + ['-Xmx256m', '-cp', os.pathsep.join(map(str, compiler)),
                        'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-no-stdlib', '-no-reflect',
                        '-jvm-target', '17', '-module-name', module, '-classpath', classpath,
                        '-d', str(destination)] + list(map(str, sources)))
        text_utils = temp / 'android/text/TextUtils.java'
        run(javac + ['-encoding', 'UTF-8', '-source', '17', '-target', '17', '-d', str(classes), str(text_utils)])
        models = temp / 'models.jar'
        kotlin([SOURCE / 'dev/yoo/hooks/api/model/WeChatContact.kt',
                SOURCE / 'dev/yoo/hooks/api/model/WeChatChatroom.kt'], models, cp, 'group_list_models')
        cp = os.pathsep.join([cp, str(models)])
        copied_api = temp / 'production/WeChatChatroomApi.java'
        copied_api.parent.mkdir()
        copied_api.write_text(api)
        run(javac + ['-encoding', 'UTF-8', '-source', '17', '-target', '17', '-classpath', cp,
                     '-d', str(classes), str(copied_api),
                     str(SOURCE / 'me/hd/wauxv/data/bean/info/GroupInfo.java')]
                    + [str(p) for p in generated if p != text_utils])
        extracted = temp / 'GroupListBridgeUnderTest.kt'
        extracted.write_text('''package grouplist
import android.text.TextUtils
import dev.yoo.hooks.api.core.WeChatApis
import dev.yoo.hooks.api.model.WeChatContact
import dev.yoo.hooks.api.model.WeChatChatroom
import me.hd.wauxv.data.bean.info.GroupInfo
class GroupListBridgeUnderTest {
''' + methods + helpers + '\n}\n')
        tests = temp / 'tests.jar'
        kotlin([extracted, ROOT / 'scripts/tests/group_list_batch/GroupListBatchRegression.kt'],
               tests, cp, 'group_list_contract')
        run(java + ['-cp', os.pathsep.join([cp, str(tests)]), 'grouplist.GroupListBatchRegressionKt'])


if __name__ == '__main__':
    main()
