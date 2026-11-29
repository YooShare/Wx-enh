#!/usr/bin/env python3
"""Offline source-derived QQ request oracle; no network or plugin execution.

Requires an explicit --source MAIN_JAVA or --zip USER_ZIP. Reads only that source
(or the ZIP's single main.java member), never data/config/log members. Extracts
four allowlisted pure JSONObject methods into a temporary Java oracle and only
the validated request-builder helpers/call-site expressions. Uses cached jars;
missing tools/dependencies fail rather than downloading. No Gradle or host data.
"""
from pathlib import Path
import argparse
import os
import re
import subprocess
import tempfile
import zipfile
from run_notice_fix_tests import local_test_jar

ROOT = Path(__file__).resolve().parents[1]
METHOD_NAMES = ('CreateQQSearchRequest', 'CreateQQPpurlRequest',
                'CreateGetVkeyRequest', 'CreateQQVkeyRequest')
LIMIT = 4 * 1024 * 1024


def extract_method(source, name):
    matches = list(re.finditer(r'(?m)^(?:public|private)\s+[^\n{]+\b' + re.escape(name) + r'\([^\n]*\)\s*(?:throws\s+Exception\s*)?\{', source))
    if len(matches) != 1:
        raise ValueError(f'Expected exactly one method: {name}')
    start = matches[0].start()
    begin = source.index('{', matches[0].start(), matches[0].end())
    depth, quote, escaped = 0, None, False
    for index in range(begin, len(source)):
        char = source[index]
        if quote:
            if escaped:
                escaped = False
            elif char == '\\':
                escaped = True
            elif char == quote:
                quote = None
        elif char in ('"', "'"):
            quote = char
        elif char == '{':
            depth += 1
        elif char == '}':
            depth -= 1
            if not depth:
                return source[start:index + 1]
    raise ValueError(f'Unclosed method: {name}')


def compact(text):
    return re.sub(r'\s+', '', text)


def pure_json_method(text, name):
    # Java expands Unicode escapes before tokenization; do not let them bypass
    # the statement allowlist. Literal Unicode text remains supported.
    if re.search(r'\\u', text):
        raise ValueError(f'Java Unicode escape requires manual review: {name}')
    signatures = {
        'CreateQQSearchRequest': 'String MusicName',
        'CreateQQPpurlRequest': 'String id',
        'CreateGetVkeyRequest': 'String filename, String songmid',
        'CreateQQVkeyRequest': 'String mid, String ppurl',
    }
    expected = f'public JSONObject {name}({signatures[name]}) throws Exception'
    if compact(text[:text.index('{')]) != compact(expected):
        raise ValueError(f'Unexpected pure-method signature: {name}')
    body = text[text.index('{') + 1:text.rindex('}')]
    ident = r'[A-Za-z_][A-Za-z0-9_]*'
    string = r'"(?:[^"\\\n]|\\["\\/bfnrt]|\\u[0-9a-fA-F]{4})*"'
    allowed_values = '|'.join((string, ident, 'true', r'Integer\.parseInt\(id\)',
                               string + r'\s*\+\s*filename\s*\+\s*' + string))
    declared = set(re.findall(r'(?:JSONObject|JSONArray)\s+(' + ident + r')\s*=', body))
    parameters = set(re.findall(r'String\s+(' + ident + ')', signatures[name]))
    for line in body.strip().splitlines():
        line = line.strip()
        if re.fullmatch(r'(JSONObject|JSONArray)\s+' + ident + r'\s*=\s*new\s+\1\(\);', line):
            continue
        match = re.fullmatch(r'(' + ident + r')\.put\((?:' + string + r'\s*,\s*)?(' + allowed_values + r')\);', line)
        if match and match[1] in declared:
            # Identifier-valued puts may only use local JSON objects or parameters.
            if re.fullmatch(ident, match[2]) and match[2] not in declared | parameters | {'true'}:
                raise ValueError(f'Unexpected identifier in {name}')
            continue
        if re.fullmatch(r'return\s+jsonRequest;', line):
            continue
        raise ValueError(f'Non-allowlisted statement in {name}: {line}')
    return text


def oracle_source(source):
    methods = [pure_json_method(extract_method(source, name), name) for name in METHOD_NAMES]
    get = extract_method(source, 'get')
    post = extract_method(source, 'post')
    headers = extract_method(source, 'addHeaders')
    expected_get = '''public String get(String url, Map header) {
      Request.Builder builder = new Request.Builder().url(url).get();
      addHeaders(builder, header); return executeRequest(builder); }'''
    expected_post = '''public String post(String url, String data, Map header) {
      String mediaType = (header != null && header.containsKey("Content-Type")) ?
        header.get("Content-Type").toString() : "application/json";
      RequestBody body = RequestBody.create(MediaType.parse(mediaType), data);
      Request.Builder builder = new Request.Builder().url(url).post(body);
      addHeaders(builder, header); return executeRequest(builder); }'''
    expected_headers = '''private void addHeaders(Request.Builder builder, Map header) {
      if (header != null) { for (Object key : header.keySet()) {
        builder.addHeader((String)key, (String)header.get(key)); } } }'''
    for actual, expected in ((get, expected_get), (post, expected_post), (headers, expected_headers)):
        if compact(actual) != compact(expected):
            raise ValueError('Script request helper changed; review manually before execution')
    flow = extract_method(source, 'GetQQMusic')
    def args_for(variable, method, shape):
        match = re.search(r'String\s+' + variable + r'\s*=\s*' + method + r'\(([^\n]+)\);', flow)
        if not match or not re.fullmatch(shape, match[1].strip()):
            raise ValueError(f'Unexpected call-site expression: {variable}')
        return match[1].strip()
    literal = r'"[^"\\\n]+"'
    args = {
        'SEARCH_ARGS': args_for('searchResponse', 'get', literal + r'\s*\+\s*searchRequest\.toString\(\),\s*null'),
        'OBTAIN_ARGS': args_for('ppurlResponse', 'post', literal + r',\s*ppurlRequest\.toString\(\),\s*null'),
        'LYRIC_ARGS': args_for('Getlyric', 'get', literal + r'\s*\+\s*mid,\s*header'),
        'TEMP_ARGS': args_for('vkeyResponse', 'post', literal + r',\s*vkeyRequest\.toString\(\),\s*null'),
        'ORDINARY_ARGS': args_for('UrlGetVkey', 'post', literal + r',\s*GetVkeyObj\.toString\(\),\s*null'),
    }
    header_lines = re.findall(r'(?m)^\s*header\.put\("(?:user-agent|referer)",\s*"[^"\\\n]+"\);\s*$', flow)
    if len(header_lines) != 2:
        raise ValueError('Expected exactly two literal lyric headers')
    # Only these validated pure request helpers are adapted to return Request.
    # The original executeRequest, OkHttpClient, GetQQMusic and plugin fields are never compiled.
    args.update(JSON_METHODS='\n\n'.join(methods),
                SAFE_GET=get.replace('public String get(', 'public Request get(').replace('executeRequest(builder)', 'builder.build()'),
                SAFE_POST=post.replace('public String post(', 'public Request post(').replace('executeRequest(builder)', 'builder.build()'),
                SAFE_HEADERS=headers, LYRIC_HEADERS='\n'.join(header_lines))
    template = (ROOT / 'scripts/tests/qq_script_contract/ScriptOracle.java.in').read_text(encoding='utf-8')
    for key, value in args.items():
        template = template.replace('@@' + key + '@@', value)
    if '@@' in template:
        raise ValueError('Unresolved oracle template marker')
    return template


def cached(cache, group, artifact, version):
    jars = sorted((cache / group / artifact / version).glob('**/*.jar'))
    if not jars:
        raise SystemExit(f'Missing cached dependency (offline): {group}:{artifact}:{version}')
    return jars[0]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    origin = parser.add_mutually_exclusive_group(required=True)
    origin.add_argument('--source', type=Path, help='Explicit user-supplied main.java copy')
    origin.add_argument('--zip', type=Path, help='Explicit user ZIP; reads only its single main.java member')
    parser.add_argument('--dependency-cache', type=Path, default=Path.home() / '.gradle/caches/modules-2/files-2.1')
    parser.add_argument('--kotlin-version', default='2.4.20')
    args = parser.parse_args()
    if args.source:
        if args.source.stat().st_size > LIMIT:
            raise SystemExit('Source exceeds 4 MiB')
        source = args.source.read_text(encoding='utf-8')
    else:
        with zipfile.ZipFile(args.zip) as archive:
            members = [item for item in archive.infolist() if Path(item.filename).name == 'main.java' and not item.is_dir()]
            if len(members) != 1 or members[0].file_size > LIMIT:
                raise SystemExit('ZIP must contain exactly one main.java, at most 4 MiB')
            source = archive.read(members[0]).decode('utf-8')
    generated = oracle_source(source)
    cache, version = args.dependency_cache, args.kotlin_version
    runtime = [cached(cache, *spec) for spec in (
        ('org.jetbrains.kotlin', 'kotlin-stdlib', version),
        ('com.squareup.okhttp3', 'okhttp', '4.12.0'),
        ('com.squareup.okio', 'okio-jvm', '3.6.0'))]
    for environment, group, artifact, dep_version in (
        ('JUNIT_JAR', 'junit', 'junit', '4.13.2'),
        ('HAMCREST_JAR', 'org.hamcrest', 'hamcrest-core', '1.3'),
        ('JSON_JAR', 'org.json', 'json', '20240303')):
        runtime.append(local_test_jar(None, environment, group, artifact, dep_version))
    compiler = [cached(cache, 'org.jetbrains.kotlin', 'kotlin-compiler-embeddable', version)]
    for group, artifact in (('org.jetbrains.kotlin', 'kotlin-stdlib'), ('org.jetbrains.kotlin', 'kotlin-script-runtime'),
                            ('org.jetbrains.kotlin', 'kotlin-reflect'), ('org.jetbrains.kotlin', 'kotlin-daemon-embeddable'),
                            ('org.jetbrains.kotlinx', 'kotlinx-coroutines-core-jvm'), ('org.jetbrains', 'annotations')):
        jars = sorted((cache / group / artifact).glob('*/*/*.jar'))
        if jars:
            compiler.append(next((jar for jar in jars if f'/{version}/' in str(jar)), jars[-1]))
    with tempfile.TemporaryDirectory(prefix='qq-script-contract-') as directory:
        tmp = Path(directory)
        classes = tmp / 'classes'
        classes.mkdir()
        oracle = tmp / 'ScriptOracle.java'
        oracle.write_text(generated, encoding='utf-8')
        stub = tmp / 'HLog.java'
        stub.write_text('package dev.yoo.utils; public final class HLog { public static void e(String m, Throwable t) {} }', encoding='utf-8')
        cp = os.pathsep.join(map(str, [classes] + runtime))
        subprocess.run(['javac', '-cp', cp, '-d', str(classes), str(oracle), str(stub)], check=True)
        sources = [ROOT / 'app/src/main/java/dev/yoo/feature/music/QQMusicClient.kt',
                   ROOT / 'app/src/test/java/dev/yoo/feature/music/QQMusicScriptRequestTest.kt']
        subprocess.run(['java', '-Xmx1024m', '-cp', os.pathsep.join(map(str, compiler)),
                        'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-no-stdlib', '-no-reflect',
                        '-jvm-target', '17', '-classpath', cp, '-d', str(classes)] + list(map(str, sources)), check=True)
        suite = tmp / 'ScriptContractSuite.java'
        suite.write_text('''import org.junit.runner.JUnitCore;
import org.junit.runner.Result;
public final class ScriptContractSuite {
 public static void main(String[] args) throws Exception {
  Result result = JUnitCore.runClasses(Class.forName("dev.yoo.feature.music.QQMusicScriptRequestTest"));
  for (org.junit.runner.notification.Failure failure : result.getFailures()) System.err.println(failure.getTrace());
  if (!result.wasSuccessful() || result.getRunCount() != 5 || result.getIgnoreCount() != 0 || result.getAssumptionFailureCount() != 0)
   throw new AssertionError("Contract suite incomplete: run=" + result.getRunCount() + ", ignored=" + result.getIgnoreCount() + ", assumptions=" + result.getAssumptionFailureCount());
  System.out.println("Source-derived QQ request contract: 5 tests; skipped=0; offline; no original plugin execution");
 }
}''', encoding='utf-8')
        subprocess.run(['javac', '-cp', cp, '-d', str(classes), str(suite)], check=True)
        subprocess.run(['java', '-cp', cp, 'ScriptContractSuite'], check=True)


if __name__ == '__main__':
    main()
