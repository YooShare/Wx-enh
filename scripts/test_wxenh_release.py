#!/usr/bin/env python3
"""正式发布门禁的离线测试。仅使用临时目录、只读 Git 和模拟 GitHub，不触发发布。"""
from contextlib import redirect_stdout
import io
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import zipfile

import wxenh_release as rel


class ReleaseTests(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.folder = Path(tmp.name) / 'out'
        self.release = rel.identity()
        self.release.update(version_name='4.0.7', version_code=69, tag='v4.0.7')
        self.files = rel.paths(self.folder, self.release)
        self.commit = self.release['source_commit']
        self.body = '- [修复] 测试说明'

    def test_notes_only_one_version(self):
        md = '# 更新日志\n## 4.0.7 / Code69（测试）\n' + self.body + '\n## 4.0.6 / Code68\nold'
        self.assertEqual(rel.notes(md, '4.0.7', 69), self.body)
        for text in [md.replace('69', '68'), md.replace('[修复]', 'commit'), md.replace(self.body, '')]:
            with self.assertRaises(ValueError):
                rel.notes(text, '4.0.7', 69)

    def test_no_dynamic_version_or_reuse(self):
        self.assertEqual(rel.check_version(self.release, ['v4.0.5', 'v4.0.6']), 'v4.0.6')
        for change in [dict(tag='v4.0.6'), dict(tag='v3.1.5'), dict(version_code=68)]:
            with self.assertRaises(ValueError):
                rel.check_version({**self.release, **change}, ['v4.0.6'])
        build = rel.git('show', 'v4.0.6:' + rel.BUILD)
        for invalid in [build + '\n' + build, build.replace('4.0.6', '4.0.10'), build.replace('?: 68', '?: 0')]:
            with self.assertRaises(ValueError):
                rel.version(invalid)

    def test_reject_wrong_dispatch_or_dirty_tree(self):
        env = dict(GITHUB_REPOSITORY=rel.REPO, GITHUB_SHA=self.commit, GITHUB_EVENT_NAME='workflow_dispatch',
                    GITHUB_REF='refs/heads/main', WXENH_CONFIRM_TAG='v4.0.7')
        with patch.dict(os.environ, env), patch.object(rel, 'git', return_value=' M unrelated') as git:
            for key in env:
                with patch.dict(os.environ, {key: 'other'}), self.assertRaises(ValueError):
                    rel.preflight(self.release)
            git.assert_not_called()
            with self.assertRaisesRegex(ValueError, '工作树'):
                rel.preflight(self.release)

    def test_wrong_certificate_and_version(self):
        signature = f'Verified using v2 scheme (APK Signature Scheme v2): true\nSigner #1 certificate SHA-256 digest: {rel.CERT}\n'.encode()
        with patch.object(rel, 'run', return_value=signature.replace(rel.CERT.encode(), b'aa')):
            with self.assertRaisesRegex(ValueError, '签名'):
                rel.verify_apk(self.files[0], self.folder, self.release)
        with patch.object(rel, 'run', side_effect=[signature, b'', b"package: name='dev.yoo.wxenh' versionCode='68' versionName='4.0.7'"]):
            with self.assertRaisesRegex(ValueError, '身份'):
                rel.verify_apk(self.files[0], self.folder, self.release)

    def test_five_files_bound_to_commit_and_staged_checks(self):
        checks = dict(certificate_sha256=rel.CERT, signature_v2='PASS', zipalign_16kb='PASS',
                      application_id=rel.PACKAGE, version_name='4.0.7', version_code=69)
        gate = dict(run_id='fixture', release=self.release, tests=[
            dict(command='python -B scripts/' + s, status='PASS', script_sha256=rel.sha((rel.ROOT / 'scripts' / s).read_bytes()))
            for s in rel.TESTS])
        apk, source, record, text, manifest = self.files
        with patch.dict(os.environ, GITHUB_RUN_ID='fixture'), patch.object(rel, 'verify_apk', return_value=checks), \
                patch.object(rel.shutil, 'copyfile', side_effect=lambda _, dst: dst.write_bytes(b'fixture')):
            rel.package(self.folder, self.release, None, gate)
            self.assertEqual({f.name for f in self.folder.iterdir()}, {
                'Wx-enh-4.0.7.apk', 'Wx-enh-4.0.7-source.zip', 'Wx-enh-4.0.7-validation.json',
                'Wx-enh-4.0.7-validation.txt', 'Wx-enh-4.0.7-SHA256SUMS.txt'})
            self.assertEqual(len(manifest.read_bytes().splitlines()), 4)
            self.assertEqual(json.loads(record.read_bytes())['device_verification'], 'NOT_PERFORMED')
            with zipfile.ZipFile(source) as archive:
                self.assertEqual(archive.comment.decode(), self.commit)
                self.assertNotIn('local.properties', archive.namelist())
            with patch.dict(os.environ, GITHUB_RUN_ID='another'), self.assertRaises(ValueError):
                rel.verify_bundle(self.folder, self.release)
            apk.write_bytes(b'changed')
            with self.assertRaisesRegex(ValueError, 'SHA256SUMS'):
                rel.verify_bundle(self.folder, self.release)
            manifest.write_bytes(rel.sums(self.files[:-1]).encode())
            with self.assertRaisesRegex(ValueError, '摘要'):
                rel.verify_bundle(self.folder, self.release)
            text.rename(self.folder / 'other')
            with self.assertRaisesRegex(ValueError, '五项'):
                rel.verify_bundle(self.folder, self.release)

    def exercise(self, fault=None):
        self.folder.mkdir(exist_ok=True)
        for p in self.files:
            p.write_bytes(p.name.encode())
        old = rel.git('rev-parse', 'v4.0.6^{commit}')
        events = self.events = []
        def api(path, method='GET', **data):
            if method != 'GET':
                events.append((method, path))
            if path == 'git/ref/heads/main':
                return {'object': {'sha': old if fault == 'branch' and events else self.commit}}
            if path == 'tags?per_page=100':
                return [{'name': 'v4.0.6', 'commit': {'sha': old}}]
            if path == 'releases?per_page=100':
                return [{'tag_name': 'v4.0.7'}] if fault == 'draft' else []
            if path == 'releases':
                self.assertTrue(data['draft'])
                self.assertEqual(data['target_commitish'], self.commit)
                self.remote = data
                return {'id': 10}
            if path == 'git/refs':
                self.assertEqual(data, dict(ref='refs/tags/v4.0.7', sha=self.commit))
                return {}
            if path == 'git/ref/tags/v4.0.7':
                return {'object': {'type': 'commit', 'sha': old if fault == 'tag' else self.commit}}
            if path == 'releases/10':
                self.remote.update(data)
                assets = [dict(id=i, name=p.name, size=p.stat().st_size, state='uploaded',
                               digest='sha256:' + rel.sha(p.read_bytes())) for i, p in enumerate(self.files)]
                if fault == 'extra':
                    assets.append(assets[0])
                return dict(self.remote, id=10, assets=assets)
            if path == 'releases/latest':
                return {'id': 10}
            self.fail(path)

        real_run = rel.run
        def run(*args):
            if args == ('git', 'tag', '--list'):
                return b'v4.0.6\n'
            if args[0] == 'git':
                return real_run(*args)
            if args[:3] == ('gh', 'release', 'upload'):
                self.assertNotIn('--clobber', args)
                self.assertEqual(list(args[-5:]), list(map(str, self.files)))
                events.append('upload')
                return b''
            self.assertEqual(args[:2], ('gh', 'api'))
            events.append('read')
            if fault == 'corrupt' or (fault == 'late' and not self.remote['draft']):
                return b'corrupt'
            return self.files[int(args[-1].split('/')[-1])].read_bytes()
        with patch.object(rel, 'api', api), patch.object(rel, 'run', run), redirect_stdout(io.StringIO()):
            rel.publish(self.release, self.body, self.files)

    def test_publish_order_with_ten_downloads(self):
        self.exercise()
        self.assertEqual(self.events, [('POST', 'git/refs'), ('POST', 'releases'), 'upload'] + ['read'] * 5 +
                         [('PATCH', 'releases/10')] + ['read'] * 5)

    def test_fail_closed_before_publishing(self):
        for fault in ['draft', 'extra', 'corrupt', 'branch', 'tag']:
            with self.subTest(fault=fault), self.assertRaises(ValueError):
                self.exercise(fault)
            self.assertNotIn(('PATCH', 'releases/10'), self.events)
            if fault == 'tag':
                self.assertNotIn('upload', self.events)
            if fault == 'draft':
                self.assertNotIn(('POST', 'git/refs'), self.events)

    def test_bad_public_download_cannot_report_success(self):
        with self.assertRaisesRegex(ValueError, '回读'):
            self.exercise('late')
        self.assertIn(('PATCH', 'releases/10'), self.events)


if __name__ == '__main__':
    unittest.main(verbosity=2)
