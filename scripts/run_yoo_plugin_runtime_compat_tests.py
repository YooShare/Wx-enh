#!/usr/bin/env python3
"""Run real Rust JNI + Java bridge/interpreter compatibility tests, never installed plugins.

Requires a caller-built HOST libbsh_rs.so (--native-library), not the Android artifact.
The original 24 contracts remain unchanged; twelve extra tests cover canonical legacy ASTs,
production API102 facade subclasses, extracted callback wrappers, async Thread lambdas and Java byte-array overloads.
The Runtime object itself, ART and WeChat are never started. Android/Kava and imported
host-only classes are explicit synthetic boundaries; no network or Gradle is used.
"""
from pathlib import Path
import argparse
import hashlib
import os
import re
import shlex
import subprocess
import tempfile
import textwrap
import zipfile
from run_notice_fix_tests import local_test_jar
from run_modern_bridge_tests import STUBS

ROOT = Path(__file__).resolve().parents[1]
PRODUCTION = [
    'app/src/main/java/bshrs/Bridge.java', 'app/src/main/java/bshrs/Native.java',
    'app/src/main/java/bshrs/PluginCompatibility.java',
    'app/src/main/java/bshrs/PluginDataPathCompat.java',
    'app/src/main/java/me/yun/bsh/rust/BshEngine.java', 'app/src/main/java/me/yun/bsh/rust/Native.java',
    'app/src/main/java/dev/yoo/hooks/items/script/engine/RustScriptInterpreter.java',
    'app/src/main/java/dev/yoo/hooks/items/script/engine/RustScriptSnapshot.java',
    'app/src/main/java/dev/yoo/hooks/items/script/engine/RustScriptSyntaxValidator.java',
    'app/src/main/java/dev/yoo/hooks/items/script/engine/ScriptPluginEnvironment.java',
    'app/src/main/java/me/hd/wauxv/data/bean/MsgInfoBean.java',
    'app/src/main/java/me/hd/wauxv/plugin/api/callback/PluginCallBack.java',
]
FIXTURES = ROOT / 'scripts/tests/plugin_compat_runtime'
RUNTIME_SOURCE = ROOT / 'app/src/main/java/dev/yoo/hooks/items/script/ScriptPluginRuntime.kt'
CALLBACKS = {
    'onLoad', 'onUnload', 'openSettings', 'onClickSendBtn', 'onLongClickSendBtn',
    'onHandleMsg', 'onImageDownload', 'onVideoDownload', 'onFinderMediaDownload',
    'onProtobufPacket', 'onMemberChange', 'onNewFriend',
}
DECLARATION = re.compile(
    r'^\s*(?:void|boolean|Object|String|Class|ClassLoader|Set|int|float|long|Map|List|Method|'
    r'Constructor|Field|android\.app\.Activity)\s+([A-Za-z_]\w*)\s*\(([^)]*)\)\s*\{', re.M)


def extracted_runtime_text():
    text = RUNTIME_SOURCE.read_text(encoding='utf-8')
    start = text.index('private fun newInterpreter(')
    match = re.search(r'\beval\(\s*"""(.*?)"""\.trimIndent\(\)\s*\)', text[start:], re.S)
    if match is None:
        raise SystemExit('Cannot find the actual Runtime bootstrap triple-quoted eval block')
    template = textwrap.dedent(match.group(1)).strip()
    declarations = DECLARATION.findall(template)
    if len(declarations) != 281:
        raise SystemExit(f'Actual template inventory drift: {len(declarations)} != 281; no methods may be dropped')
    signatures = [f'{name}|{0 if not params.strip() else len(params.split(","))}'
                  for name, params in declarations]
    wrapper_start = text.index('private fun callbackWrapper(')
    wrapper_end = text.index('private fun isMissingCallbackError(', wrapper_start)
    wrappers = dict(re.findall(r'^\s*"([A-Za-z_]\w*)"\s*->\s*"([^"\n]+)"\s*$',
                               text[wrapper_start:wrapper_end], re.M))
    if set(wrappers) != CALLBACKS or len(wrappers) != 12:
        raise SystemExit(f'Actual callback wrapper inventory drift: {sorted(wrappers)}')
    return template, signatures, {name: source.replace('$methodName', 'fixtureHandler')
                                  for name, source in wrappers.items()}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--native-library', required=True)
    parser.add_argument('--api-jar', default=os.environ.get(
        'LIBXPOSED_API_JAR', str(ROOT.parent / 'toolchain/libxposed-api-102.0.0.jar')))
    args = parser.parse_args()
    native = Path(args.native_library).resolve(strict=True)
    api_jar = Path(args.api_jar).resolve(strict=True)
    with zipfile.ZipFile(api_jar) as archive:
        if 'io/github/libxposed/api/XposedInterface$Chain.class' not in archive.namelist():
            raise SystemExit('Expected the real libxposed API102 jar with Chain')
    junit = local_test_jar(None, 'JUNIT_JAR', 'junit', 'junit', '4.13.2')
    hamcrest = local_test_jar(None, 'HAMCREST_JAR', 'org.hamcrest', 'hamcrest-core', '1.3')
    sources = ([ROOT / name for name in PRODUCTION]
               + sorted((ROOT / 'app/src/main/java/dev/yoo/hooks/items/script/engine/preprocess').glob('*.java'))
               + sorted((ROOT / 'app/src/main/java/dev/yoo/compat/xposed').rglob('*.java'))
               + sorted(FIXTURES.rglob('*.java')))
    hashes = {str(source.relative_to(ROOT)): hashlib.sha256(source.read_bytes()).hexdigest()
              for source in sources + [RUNTIME_SOURCE]}
    template, signatures, wrappers = extracted_runtime_text()
    print('Fresh-compiling production Java bridge/interpreter/environment with real host Rust JNI.', flush=True)
    print('Original 24 tests unchanged + 12 extensions = strict 36 JUnit, no skips.', flush=True)
    print('Actual API102 facades compiled; framework Chain/Android/Kava/other imported host classes are synthetic boundaries.', flush=True)
    print('Actual Runtime text: 281 whole global declarations + 12 callback wrappers; Runtime object/ART/WeChat never executed.', flush=True)
    with tempfile.TemporaryDirectory(prefix='yoo-plugin-compat-') as temporary:
        temp = Path(temporary)
        classes = temp / 'classes'
        classes.mkdir()
        template_file = temp / 'actual-runtime-template.bsh'
        template_file.write_text(template, encoding='utf-8')
        signature_file = temp / 'actual-runtime-signatures.txt'
        signature_file.write_text('\n'.join(signatures) + '\n', encoding='utf-8')
        wrapper_dir = temp / 'actual-callback-wrappers'
        wrapper_dir.mkdir()
        (wrapper_dir / 'callbacks.txt').write_text('\n'.join(wrappers) + '\n', encoding='utf-8')
        for name, wrapper in wrappers.items():
            (wrapper_dir / (name + '.bsh')).write_text(wrapper, encoding='utf-8')
        generated = dict(STUBS)
        provided = {str(source.relative_to(ROOT / 'app/src/main/java'))
                    for source in sources if source.is_relative_to(ROOT / 'app/src/main/java')}
        provided.update(str(source.relative_to(FIXTURES))
                        for source in sources if source.is_relative_to(FIXTURES))
        imports = re.findall(r'^\s*import\s+([A-Za-z_][\w.]*)\s*;', template, re.M)
        # Runtime's default wildcard imports and fully qualified return type.
        imports.extend(['org.json.JSONObject', 'android.app.Activity'])
        for owner in imports:
            if owner.startswith(('java.', 'javax.')):
                continue
            relative = owner.replace('.', '/') + '.java'
            if relative in provided or relative in generated:
                continue
            package, name = owner.rsplit('.', 1)
            generated[relative] = (f'package {package};\n'
                                   '/** Empty synthetic Runtime-import boundary; no host functionality. */\n'
                                   f'public class {name} {{}}\n')
        for relative, body in generated.items():
            source = temp / 'boundary-stubs' / relative
            source.parent.mkdir(parents=True, exist_ok=True)
            source.write_text(body.strip() + '\n', encoding='utf-8')
            sources.append(source)
        print('Synthetic Java boundary sources: ' + ', '.join(sorted(generated)), flush=True)
        classpath = os.pathsep.join(map(str, [classes, junit, hamcrest, api_jar]))
        subprocess.run(shlex.split(os.environ.get('JAVAC', 'javac'))
                       + ['-encoding', 'UTF-8', '--release', '17', '-classpath', classpath,
                          '-d', str(classes)] + list(map(str, sources)), check=True)
        subprocess.run(shlex.split(os.environ.get('JAVA', 'java'))
                       + ['-Xcheck:jni', '-Xmx512m',
                          '-Dplugincompat.runtimeTemplate=' + str(template_file),
                          '-Dplugincompat.templateSignatures=' + str(signature_file),
                          '-Dplugincompat.callbackWrappers=' + str(wrapper_dir),
                          '-classpath', classpath, 'plugincompat.CompatSuite', str(native)], check=True)
    assert all(hashlib.sha256((ROOT / name).read_bytes()).hexdigest() == digest
               for name, digest in hashes.items()), 'Source changed during tests'
    print('native_library_sha256=' + hashlib.sha256(native.read_bytes()).hexdigest(), flush=True)
    print('api102_jar_sha256=' + hashlib.sha256(api_jar.read_bytes()).hexdigest(), flush=True)
    for name, digest in hashes.items():
        print('source_sha256=' + digest + ' ' + name)


if __name__ == '__main__':
    main()
