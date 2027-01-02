#!/usr/bin/env python3
"""Wx-enh 单频道发布。只有 publish 子命令能写 GitHub；不要从本地工作树发包。"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[1]
BUILD = 'app/build.gradle.kts'
GATE = ROOT / 'build/wxenh-gate.json'
OUT = ROOT / 'build/wxenh-release'
REPO = 'YooShare/Wx-enh'
CERT = '88ea4817e18f2af6d7a2eec70b1614c1939b627dd3cc1a8b2013242dc71bad81'
PACKAGE = 'dev.yoo.wxenh'
VERSION = r'(?:0|[1-9][0-9]*)\.[0-9]\.[0-9]'
TESTS = ('test_wxenh_release.py', 'verify_wxenh_source.py', 'run_qq_music_tests.py',
         'run_qq_music_runtime_tests.py', 'run_script_toggle_tests.py', 'run_wx309_message_time_tests.py')
RESULTS = {
    'run_qq_music_tests.py': r'QQ music client/matcher fully executed: (\d+) tests; skipped=0',
    'run_qq_music_runtime_tests.py': r'QQMusicOrderRuntime fixture cases passed: (\d+); skipped=0',
    'run_script_toggle_tests.py': r'Script toggle PASS: cases=(\d+); assertions=(\d+);',
    'run_wx309_message_time_tests.py': r'Message bottom/click production helper cases: (\d+)',
}
BADGE_RESULTS = {
    'run_wx309_message_time_tests.py': r'Recalled row badge placement cases: (\d+)',
}


def require(ok, reason):
    if not ok:
        raise ValueError(reason)


def run(*cmd, data=None):
    return subprocess.run(cmd, cwd=ROOT, check=True, input=data, stdout=subprocess.PIPE).stdout


def git(*args):
    return run('git', *args).decode('utf-8').strip()


def sha(data):
    return hashlib.sha256(data).hexdigest()


def version(build):
    """只使用同一提交中 Gradle 两个缺省值，绝不按 run_number 或远端动态推算。"""
    codes = re.findall(r'(?m)^\s*val autoVersionCode\s*=\s*System\.getenv\("HCAT_VERSION_CODE"\)\?\.toIntOrNull\(\)\s*\?:\s*([1-9][0-9]*)\s*$', build)
    names = re.findall(r'(?m)^\s*val autoVersionName\s*=\s*System\.getenv\("HCAT_VERSION_NAME"\)\?\.takeIf\s*\{\s*it\.isNotBlank\(\)\s*}\s*\?:\s*"(' + VERSION + r')"\s*$', build)
    require(len(names) == len(codes) == 1 and int(codes[0]) <= 2100000000, 'Gradle 正式版本名或 Code 无效')
    return names[0], int(codes[0])


def notes(changelog, name, code):
    sections = re.split(r'(?m)^## ', changelog)
    require(len(sections) >= 2, '缺少发行日志')
    title, _, body = sections[1].partition('\n')
    require(re.fullmatch(re.escape(f'{name} / Code{code}') + r'(?:（[^）]+）)?', title.strip()),
            '首个版本标题必须与 Gradle 版本名和 Code 一致')
    lines = [s.strip() for s in body.splitlines() if s.strip()]
    require(lines and all(re.fullmatch(r'- \[(新增|修复|优化|说明|保留)\] .+', s) for s in lines),
            '发布日志必须为简洁中文分类条目')
    require(any(s.startswith(('- [新增]', '- [修复]', '- [优化]')) for s in lines), '缺少实际变更')
    return re.sub(r'\]\((docs/[^)]+)\)', f'](https://github.com/{REPO}/blob/v{name}/' + r'\1)', '\n'.join(lines))


def identity():
    commit = git('rev-parse', 'HEAD')
    name, code = version(git('show', f'{commit}:{BUILD}'))
    return dict(source_commit=commit, source_branch='main', tag='v' + name,
                version_name=name, version_code=code, application_id=PACKAGE)


def check_version(release, tags):
    def key(tag):
        return tuple(map(int, tag[1:].split('.')))
    previous = max((t for t in tags if re.fullmatch(r'v\d+\.\d+\.\d+', t)), key=key, default=None)
    require(previous, '未获得正式标签基线；请完整获取 tags')
    require(key(release['tag']) > key(previous), f'版本必须高于 {previous}，禁止重发或回退')
    git('merge-base', '--is-ancestor', 'refs/tags/' + previous, release['source_commit'])
    name, code = version(git('show', f'refs/tags/{previous}:{BUILD}'))
    require('v' + name == previous and release['version_code'] > code, '上次版本身份不符或 Code 未递增')
    return previous


def preflight(release):
    require(os.environ.get('GITHUB_REPOSITORY') == REPO and os.environ.get('GITHUB_REF') == 'refs/heads/main'
            and os.environ.get('GITHUB_EVENT_NAME') == 'workflow_dispatch'
            and os.environ.get('GITHUB_SHA') == release['source_commit']
            and os.environ.get('WXENH_CONFIRM_TAG') == release['tag'], '只允许手动确认主线精确版本和提交')
    require(not git('status', '--porcelain', '--untracked-files=all'), '工作树不干净，拒绝发包')
    build = git('show', 'HEAD:' + BUILD)
    for option in ('isMinifyEnabled', 'isShrinkResources'):
        require(re.findall(r'(?m)^\s*' + option + r'\s*=\s*(\w+)', build) == ['true'],
                f'正式版必须开启 {option}')
    previous = check_version(release, git('tag', '--list').splitlines())
    print(f"基线 {previous} → {release['tag']} / Code{release['version_code']} @ {release['source_commit']}")
    return notes(git('show', 'HEAD:CHANGELOG.md'), release['version_name'], release['version_code'])


def regressions(release):
    require(sys.flags.optimize == 0, '禁止关闭离线回归断言')
    tests = []
    for script in TESTS:
        path = 'scripts/' + script
        print('>>> python ' + path, flush=True)
        try:
            log = run(sys.executable, '-B', path)
        except subprocess.CalledProcessError as error:
            print(error.stdout.decode('utf-8', errors='replace'), file=sys.stderr)
            raise
        text = log.decode('utf-8', errors='replace')
        print(text, flush=True)
        test = dict(command='python -B ' + path, status='PASS', stdout_sha256=sha(log),
                    script_sha256=sha((ROOT / path).read_bytes()))
        if script in RESULTS:
            result = re.search(RESULTS[script], text)
            require(result and int(result[1]) > 0, '缺少回归结果：' + script)
            test['cases'] = int(result[1])
            if result.lastindex == 2:
                test['assertions'] = int(result[2])
        if script in BADGE_RESULTS:
            result = re.search(BADGE_RESULTS[script], text)
            require(result and int(result[1]) > 0, '缺少徽标放置回归结果：' + script)
            test['badge_cases'] = int(result[1])
        tests.append(test)
    return dict(release=release, tests=tests, run_id=os.environ['GITHUB_RUN_ID'])


def verify_apk(apk, tools, release):
    def tool(name, *args):
        suffix = ('.bat' if name == 'apksigner' else '.exe') if os.name == 'nt' else ''
        return run(str(tools / (name + suffix)), *args, str(apk)).decode('utf-8', errors='replace')
    signing = tool('apksigner', 'verify', '--verbose', '--print-certs')
    certs = re.findall(r'(?m)^Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]+)\s*$', signing)
    require(certs == [CERT] and re.search(r'(?m)^Verified using v2 scheme .*: true\s*$', signing),
            '签名证书或 APK v2 签名不符')
    tool('zipalign', '-c', '-P', '16', '4')
    badging = tool('aapt2', 'dump', 'badging')
    fields = dict(re.findall(r"(\w+)='([^']*)'", badging.splitlines()[0]))
    require((fields.get('name'), fields.get('versionName'), fields.get('versionCode')) ==
            (PACKAGE, release['version_name'], str(release['version_code'])), 'APK 身份与源码不符')
    require(re.search(r"(?m)^(minSdkVersion|sdkVersion):'27'\s*$", badging)
            and re.search(r"(?m)^targetSdkVersion:'37'\s*$", badging), 'SDK 边界变化')
    check = json.loads(run(sys.executable, '-B', 'scripts/verify_wx8078_apk.py', str(apk)))
    require(check['abis'] == ['arm64-v8a'] and check['sha256'] == sha(apk.read_bytes()), '模块复核失败')
    return dict(application_id=PACKAGE, version_code=release['version_code'], version_name=release['version_name'],
                certificate_sha256=CERT, signature_v2='PASS', zipalign_16kb='PASS',
                native_abi='arm64-v8a', min_sdk=27, target_sdk=37, module=check['checks'])


def verify_source(path, commit):
    files = {}
    for item in run('git', 'ls-tree', '-rz', commit).split(b'\0')[:-1]:
        meta, name = item.split(b'\t', 1)
        mode, kind, oid = meta.split()
        key = name.decode('utf-8')
        require(kind == b'blob' and mode in (b'100644', b'100755'), f'不支持的源文件类型：{key}')
        require(not re.search(r'(^|/)(build|dist|\.gradle|keystore|\.env(?:\..*)?|local\.properties)(/|$)|\.(jks|keystore|p12|pem|key|apk|aab|kva|db)$', key, re.I), f'禁止归档：{key}')
        files[key] = oid.decode()
    with zipfile.ZipFile(path) as src:
        require(src.comment.decode() == commit, '源码 ZIP 提交不符')
        entries = [i for i in src.infolist() if not i.is_dir()]
        require(len(entries) == len(files) and {i.filename for i in entries} == files.keys(), '源码清单不符')
        for entry in entries:
            data = src.read(entry)
            oid = hashlib.sha1(b'blob %d\0' % len(data) + data).hexdigest()
            require(files[entry.filename] == oid, '源码文件与提交不符：' + entry.filename)
    return len(files)


def paths(folder, release):
    return [folder / ('Wx-enh-' + release['version_name'] + suffix) for suffix in
            ('.apk', '-source.zip', '-validation.json', '-validation.txt', '-SHA256SUMS.txt')]


def sums(files):
    return ''.join(f'{sha(p.read_bytes())}  {p.name}\n' for p in files)


def summary(report):
    rel = report['release']
    return '\n'.join([
        f"Wx-enh {rel['version_name']} / Code{rel['version_code']} · {rel['tag']} · {rel['application_id']}",
        f"main @ {rel['source_commit']}", report['run_url'],
        *(f"{report[k]['file']}  SHA-256 {report[k]['sha256']}" for k in ('apk', 'source_archive')),
        f"证书 SHA-256 {report['apk']['certificate_sha256']}",
        '通过：签名 v2、16 KB 对齐检查、SDK 27/37、ARM64、API102 入口、源码逐文件复核。',
        *(f"{t['status']}  {t['command']}" + (f"  {t['cases']} 例" if 'cases' in t else '')
          + (f" / {t['assertions']} 断言" if 'assertions' in t else '')
          + (f" / {t['badge_cases']} 徽标几何例" if 'badge_cases' in t else '') for t in report['tests']),
        '未验证：微信真机、键盘及自动滚底、实际收发、QQ 在线服务。离线回归不等同于设备验收。', ''])


def verify_bundle(folder, release):
    files = paths(folder, release)
    apk, source, record, text, manifest = files
    require(set(folder.iterdir()) == set(files) and all(p.is_file() and not p.is_symlink() for p in files),
            '必须恰好包含五项普通文件')
    require(manifest.read_bytes() == sums(files[:-1]).encode(), 'SHA256SUMS 不匹配')
    report = json.loads(record.read_bytes())
    require(report['status'] == 'PASS' and report['release'] == release
            and report['run_id'] == os.environ['GITHUB_RUN_ID'], '验证记录与发布身份不符')
    require(all(report['apk'][k] == release[k] for k in ('version_name', 'version_code', 'application_id'))
            and report['apk']['certificate_sha256'] == CERT and report['apk']['signature_v2'] == 'PASS'
            and report['apk']['zipalign_16kb'] == 'PASS' and report['source_archive']['commit'] == release['source_commit'],
            '验证记录基线不一致')
    for key, path in [('apk', apk), ('source_archive', source)]:
        info = report[key]
        require((info['file'], info['bytes'], info['sha256']) == (path.name, path.stat().st_size, sha(path.read_bytes())),
                f'{key} 摘要不符')
    require([t['command'] for t in report['tests']] == ['python -B scripts/' + s for s in TESTS]
            and all(t['status'] == 'PASS' and t['script_sha256'] == sha((ROOT / 'scripts' / s).read_bytes())
                    for t, s in zip(report['tests'], TESTS)), '回归未全部通过或脚本已更改')
    require(text.read_bytes() == summary(report).encode(), '验证文本与 JSON 不一致')
    verify_source(source, release['source_commit'])
    return files


def package(folder, release, tools, gate):
    require(gate['release'] == release and gate['run_id'] == os.environ['GITHUB_RUN_ID'], '回归基线变化')
    apk, source, record, text, manifest = paths(folder, release)
    folder.mkdir(parents=True, exist_ok=False)
    shutil.copyfile(ROOT / 'dist' / apk.name, apk)
    checks = verify_apk(apk, tools, release)
    run('git', 'archive', '--format=zip', '--output=' + str(source), release['source_commit'])
    def info(p):
        return dict(file=p.name, bytes=p.stat().st_size, sha256=sha(p.read_bytes()))
    report = dict(**gate, status='PASS', run_url=f"https://github.com/{REPO}/actions/runs/{gate['run_id']}",
                  apk={**info(apk), **checks}, source_archive={**info(source), 'commit': release['source_commit'],
                                                             'tag': release['tag']},
                  device_verification='NOT_PERFORMED', qq_online='NOT_PERFORMED')
    record.write_bytes((json.dumps(report, ensure_ascii=False, indent=2) + '\n').encode())
    text.write_bytes(summary(report).encode())
    manifest.write_bytes(sums([apk, source, record, text]).encode())
    verify_bundle(folder, release)


def api(path, method='GET', **payload):
    args = ['gh', 'api', f'repos/{REPO}/{path}', '--method', method]
    if payload:
        return json.loads(run(*args, '--input', '-', data=json.dumps(payload).encode()))
    if path.endswith('?per_page=100'):
        return [row for page in json.loads(run(*args, '--paginate', '--slurp')) for row in page]
    return json.loads(run(*args))


def verify_remote(rid, release, body, files, draft):
    data = api(f'releases/{rid}')
    require(data['id'] == rid and data['tag_name'] == release['tag'] and data['draft'] is draft
            and not data['prerelease'] and data['target_commitish'] == release['source_commit']
            and data['body'].replace('\r\n', '\n').strip() == body, '远端发布身份、状态或说明不符')
    assets = {a['name']: a for a in data['assets']}
    require(len(data['assets']) == 5 and assets.keys() == {p.name for p in files}, '远端五项清单不符')
    for path in files:
        asset = assets[path.name]
        expected = sha(path.read_bytes())
        require(asset['state'] == 'uploaded' and asset['size'] == path.stat().st_size
                and asset.get('digest') in (None, 'sha256:' + expected), f'远端元数据不符：{path.name}')
        downloaded = run('gh', 'api', '-H', 'Accept: application/octet-stream',
                         f"repos/{REPO}/releases/assets/{asset['id']}")
        require(sha(downloaded) == expected, f'回读字节不符：{path.name}')
        print(f"{'草稿' if draft else '正式'} {path.name} {expected}")


def publish(release, body, files):
    tag, commit = release['tag'], release['source_commit']
    def check_main():
        require(api('git/ref/heads/main')['object']['sha'] == commit, '远端主线已经移动')
    def check_tag():
        ref = api('git/ref/tags/' + tag)['object']
        require(ref['type'] == 'commit' and ref['sha'] == commit, '远端标签偏离构建提交')
    check_main()
    remote = {t['name']: t['commit']['sha'] for t in api('tags?per_page=100')}
    previous = check_version(release, remote)
    require(previous == check_version(release, git('tag', '--list').splitlines())
            and remote[previous] == git('rev-parse', f'refs/tags/{previous}^{{commit}}'), '远端基线变化')
    require(tag not in remote, '版本标签已存在，需人工核对')
    require(not any(r['tag_name'] == tag for r in api('releases?per_page=100')), '已存在发行或草稿，需人工核对')
    # Empty draft Releases do not materialize a missing tag; create the immutable
    # source ref first, before associating the five uploaded assets with the draft.
    api('git/refs', 'POST', ref='refs/tags/' + tag, sha=commit)
    check_tag()
    check_main()
    rid = api('releases', 'POST', tag_name=tag, name='Wx-enh ' + release['version_name'],
              target_commitish=commit, body=body, draft=True, prerelease=False)['id']
    check_tag()
    print(f'草稿 ID：{rid}；失败时保留现场，不覆盖或删除标签和附件。', flush=True)
    run('gh', 'release', 'upload', tag, '--repo', REPO, *map(str, files))
    verify_remote(rid, release, body, files, True)
    check_main()
    api(f'releases/{rid}', 'PATCH', draft=False, make_latest='true')
    verify_remote(rid, release, body, files, False)
    check_tag()
    require(api('releases/latest')['id'] == rid, 'Latest 未指向本次发行')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('stage', choices=('preflight', 'test', 'package', 'publish'))
    args = parser.parse_args()
    release = identity()
    body = preflight(release)
    if args.stage == 'preflight':
        with open(os.environ['GITHUB_ENV'], 'a', encoding='utf-8') as output:
            print('WXENH_APK_NAME=' + paths(OUT, release)[0].name, file=output)
    elif args.stage == 'test':
        gate = regressions(release)
        GATE.parent.mkdir(exist_ok=True)
        GATE.write_text(json.dumps(gate), encoding='utf-8')
    elif args.stage == 'package':
        tools = Path(os.environ['ANDROID_HOME']) / 'build-tools/36.0.0'
        package(OUT, release, tools, json.loads(GATE.read_bytes()))
    elif args.stage == 'publish':
        publish(release, body, verify_bundle(OUT, release))
        caption = ('Wx-enh ' + release['version_name'] + '\n\n' + body)[:1000]
        (OUT.parent / 'wxenh-caption.txt').write_text(caption, encoding='utf-8')


if __name__ == '__main__':
    main()
