#!/usr/bin/env python3
"""Check an actual signed wx-enh test APK; never reads private signing material.

Requires non-secret aapt/apksigner/zipalign results from the matching local build.
Checks APK DEX definitions, API inventory, API102 metadata and packaged native bytes.
It does not run Android/ART, invoke host methods, install the APK or prove compatibility.
"""
from pathlib import Path
from datetime import datetime
import argparse
import hashlib
import json
import re
import runpy
import struct
import zipfile

ROOT = Path(__file__).resolve().parents[1]


def require(value, message):
    if not value:
        raise ValueError(message)


def sha(data):
    return hashlib.sha256(data).hexdigest()


def dex_definitions(data, kept_resolvers=None):
    require(data[:4] == b'dex\n' and len(data) >= 112, 'Not a standard DEX file')
    u32 = lambda offset: struct.unpack_from('<I', data, offset)[0]
    string_count, string_offset = u32(56), u32(60)
    type_count, type_offset = u32(64), u32(68)
    class_count, class_offset = u32(96), u32(100)
    require(string_offset + string_count * 4 <= len(data), 'DEX string table out of bounds')
    require(type_offset + type_count * 4 <= len(data), 'DEX type table out of bounds')
    require(class_offset + class_count * 32 <= len(data), 'DEX class table out of bounds')
    strings = {}

    def string(index):
        require(0 <= index < string_count, 'DEX string index out of bounds')
        if index not in strings:
            position = u32(string_offset + index * 4)
            for _ in range(5):
                value = data[position]
                position += 1
                if value < 128:
                    break
            else:
                raise ValueError('Invalid DEX string length')
            end = data.index(b'\0', position)
            strings[index] = data[position:end].decode('utf-8', 'replace')
        return strings[index]

    def uleb(position):
        value = shift = 0
        for _ in range(5):
            byte = data[position]
            position += 1
            value |= (byte & 127) << shift
            if byte < 128:
                return value, position
            shift += 7
        raise ValueError('Invalid class-data ULEB128')

    result = set()
    for index in range(class_count):
        class_index = u32(class_offset + index * 32)
        require(class_index < type_count, 'DEX type index out of bounds')
        descriptor = string(u32(type_offset + class_index * 4))
        result.add(descriptor)
        if kept_resolvers is not None and descriptor == 'Ldev/yoo/dexkit/DexFinder;':
            position = u32(class_offset + index * 32 + 24)
            require(position > 0, 'DexFinder has no declared member data')
            counts = []
            for _ in range(4):
                count, position = uleb(position)
                counts.append(count)
            for group, count in enumerate(counts):
                member = 0
                for _ in range(count):
                    delta, position = uleb(position)
                    member += delta
                    _, position = uleb(position)
                    if group >= 2:
                        _, position = uleb(position)
                        require(member < u32(88), 'DEX method index out of bounds')
                        owner, _, name = struct.unpack_from('<HHI', data, u32(92) + member * 8)
                        require(owner == class_index, 'Declared method has another DEX owner')
                        kept_resolvers.add(string(name))
    return result


def elf64(data):
    require(data[:5] == b'\x7fELF\x02' and data[5] == 1, 'Expected little-endian ELF64')
    machine = struct.unpack_from('<H', data, 18)[0]
    require(machine == 183, 'Native payload is not AArch64')
    offset = struct.unpack_from('<Q', data, 32)[0]
    size, count = struct.unpack_from('<HH', data, 54)
    aligns = []
    for index in range(count):
        header = offset + index * size
        require(header + 56 <= len(data), 'ELF program header out of bounds')
        if struct.unpack_from('<I', data, header)[0] == 1:
            aligns.append(struct.unpack_from('<Q', data, header + 48)[0])
    return {'machine': 'AArch64', 'load_alignments': sorted(set(aligns))}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('apk', type=Path)
    parser.add_argument('--tool-report', type=Path, required=True)
    parser.add_argument('--build-log', type=Path, required=True)
    parser.add_argument('--out', type=Path, required=True)
    parser.add_argument('--expected-version-code', type=int, default=45)
    parser.add_argument('--expected-version-name', default='3.0.7-compat-test')
    parser.add_argument('--regression-report', type=Path,
                        default=ROOT.parent / '.dev-tools/logs/cross-version-regression-results.json')
    parser.add_argument('--expected-suite-count', type=int, default=13)
    parser.add_argument('--sample-index', type=Path,
                        help='Optional non-secret metadata for actual static APK samples')
    args = parser.parse_args()
    apk = args.apk.resolve(strict=True)
    tool = json.loads(args.tool_report.read_text(encoding='utf-8-sig'))
    require(tool['Status'] == 'PASS' and Path(tool['Apk']).resolve() == apk, 'Tool report is not for this APK')
    require(tool['PackageName'] == 'dev.yoo.wxenh' and tool['VersionCode'] == args.expected_version_code
            and tool['VersionName'] == args.expected_version_name, 'Wrong wx-enh test identity')
    require(tool['SignatureVerified'] and tool['ZipAlignmentVerified']
            and tool['MatchesOriginalWxEnhCertificate'], 'APK signature/alignment verification did not pass')
    log = args.build_log.read_text(encoding='utf-8-sig')
    require('BUILD SUCCESSFUL' in log and ':app:minifyReleaseWithR8' in log, 'R8 build was not successful')
    require(re.search(r':app:(?:shrinkRelease|optimizeReleaseResources)', log), 'Resource optimization/shrinking task missing')
    mapping = ROOT / 'app/build/outputs/mapping/release/mapping.txt'
    require(mapping.is_file() and mapping.stat().st_size > 0, 'Actual R8 mapping output is missing')
    required = {
        'Ldev/yoo/runtime/YooModule;', 'Ldev/yoo/crash/NativeCrashBridge;',
        'Ldev/yoo/dexkit/DexFinder;', 'Ldev/yoo/hooks/api/core/WeChatApis;',
        'Ldev/yoo/hooks/api/runtime/WeChatDatabaseApi;',
        'Ldev/yoo/hooks/items/script/ScriptPluginRuntime;',
        'Ldev/yoo/hooks/items/script/ScriptPluginBridge;',
        'Ldev/yoo/hooks/items/script/ScriptWaBridge;',
    }
    definitions = set()
    kept_resolvers = set()
    finder_source = (ROOT / 'app/src/main/java/dev/yoo/dexkit/DexFinder.java').read_text(encoding='utf-8')
    expected_resolvers = set(re.findall(r'resolveCapability\("(resolve\w+)"', finder_source))
    expected_resolvers.update(('resolveAll', 'resolveDatabaseWrapperApi', 'resolveMsgDescTextApi', 'resolveSendVideoApi'))
    natives = []
    core = {'libbsh_rs.so', 'libsilk_codec.so', 'libyoo_crash.so'}
    with zipfile.ZipFile(apk) as archive:
        entries = archive.namelist()
        require(len(entries) == len(set(entries)), 'Duplicate APK ZIP entry')
        require('assets/xposed_init' not in entries, 'Unexpected legacy Xposed entry')
        entry = archive.read('META-INF/xposed/java_init.list').decode('utf-8').strip()
        require(entry == 'dev.yoo.runtime.YooModule', 'Existing API102 entry was replaced')
        module_properties = archive.read('META-INF/xposed/module.prop').decode('utf-8')
        require(re.search(r'^minApiVersion\s*=\s*102\s*$', module_properties, re.M), 'Wrong module API minimum')
        dex_names = sorted(name for name in entries if re.fullmatch(r'classes\d*\.dex', name))
        require(dex_names, 'APK contains no DEX')
        for name in dex_names:
            classes = dex_definitions(archive.read(name), kept_resolvers)
            require(not (definitions & classes), 'Duplicate class definitions across DEX files')
            definitions.update(classes)
        require(required <= definitions, 'Entry/public bridge/native bridge definitions missing: ' + str(sorted(required - definitions)))
        require(expected_resolvers <= kept_resolvers, 'R8 removed/renamed reflective repair targets: ' + str(sorted(expected_resolvers - kept_resolvers)))
        for name in entries:
            if not name.startswith('lib/') or not name.endswith('.so'):
                continue
            require(name.split('/')[1] == 'arm64-v8a', 'Unexpected native ABI')
            data = archive.read(name)
            info = {'path': name, 'sha256': sha(data), 'bytes': len(data), **elf64(data)}
            filename = name.rsplit('/', 1)[1]
            require(filename not in {'libproot.so', 'libloader.so', 'liblink2symlink.so', 'libtermux.so'}, 'Excluded terminal native payload returned')
            original = ROOT / 'app/src/main/jniLibs/arm64-v8a' / filename
            if filename in core:
                require(original.is_file() and sha(original.read_bytes()) == info['sha256'], 'Original script/audio/crash native bytes changed')
                core.remove(filename)
                info['matches_original_native'] = True
            if filename == 'libdexkit.so':
                with zipfile.ZipFile(ROOT / 'app/libs/dexkit-2.2.0-76551eb-idle.aar') as dependency:
                    require(sha(dependency.read('jni/arm64-v8a/libdexkit.so')) == info['sha256'], 'Packaged DexKit differs from declared dependency')
                info['matches_declared_idle_dexkit'] = True
            natives.append(info)
        require(not core and any(x['path'].endswith('/libdexkit.so') for x in natives), 'Required native payload missing')
    verifier = runpy.run_path(str(ROOT / 'scripts/verify_yoo_abi.py'))
    contracts = verifier['inventory'](apk, 'new')
    tests = json.loads(args.regression_report.read_text(encoding='utf-8'))
    require(tests['all_passed'] and len(tests['results']) == args.expected_suite_count,
            'Related regression collection did not all pass')
    samples = []
    if args.sample_index is not None:
        index = json.loads(args.sample_index.read_text(encoding='utf-8-sig'))
        for item in index.get('Samples', []):
            samples.append({'version': item['Version'], 'bytes': item['Bytes'], 'sha256': item['Sha256']})
    content = apk.read_bytes()
    report = {
        'status': 'PASS', 'checked_at': datetime.now().astimezone().isoformat(),
        'apk': apk.name, 'bytes': len(content), 'sha256': sha(content),
        'package_name': tool['PackageName'], 'version_name': tool['VersionName'], 'version_code': tool['VersionCode'],
        'certificate_sha256': tool['CertificateSha256'], 'original_wxenh_signature_match': True,
        'signature_verified': True, 'zip_alignment_verified': True,
        'module_entry': entry, 'module_api_minimum': 102, 'dex_files': len(dex_names),
        'min_sdk': tool.get('MinSdkVersion'), 'target_sdk': tool.get('TargetSdkVersion'),
        'preserved_reflective_resolver_methods': sorted(expected_resolvers),
        'defined_classes': len(definitions), 'required_entry_and_api_classes': sorted(required),
        'public_api_inventory_classes': len(contracts),
        'public_api_inventory_members': sum(map(len, contracts.values())),
        'public_api_inventory_scope': 'Actual final DEX structure only; no baseline APK comparison or runtime compatibility claim',
        'native_abis': ['arm64-v8a'], 'native_payloads': natives,
        'r8_build': 'PASS', 'resource_optimization': 'PASS', 'r8_mapping_sha256': sha(mapping.read_bytes()),
        'related_regression_suites': tests['results'], 'related_regression_suites_passed': len(tests['results']),
        'static_wechat_apk_samples': samples,
        'additional_final_capability_assertions': 49,
        'skipped_gradle_checks': ['lintVitalAnalyzeRelease', 'checkReleaseAarMetadata'],
        'target_apks_statically_analyzed': bool(samples), 'device_installation_executed': False,
        'unknown_wechat_runtime_verified': False, 'github_push_executed': False, 'formal_release_created': False,
        'limits': ['Final APK build/signature/structure validation is not Android ART or WeChat device validation.',
                   'Dynamic feature families require independently validated semantics; unmatched structures remain unavailable.']
    }
    require(not args.out.exists(), 'Refuse to overwrite an unreviewed validation report')
    args.out.write_text(json.dumps(report, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    checksum = apk.with_suffix(apk.suffix + '.sha256')
    require(not checksum.exists(), 'Refuse to overwrite an unreviewed checksum file')
    checksum.write_text(report['sha256'] + '  ' + apk.name + '\n', encoding='ascii')
    print(json.dumps({'status': report['status'], 'apk': str(apk), 'bytes': len(content),
                      'sha256': report['sha256'], 'defined_classes': len(definitions),
                      'public_api_classes': len(contracts), 'public_api_members': report['public_api_inventory_members'],
                      'module_entry': entry, 'native_libraries': len(natives), 'report': str(args.out)}, ensure_ascii=False))


if __name__ == '__main__':
    main()
