#!/usr/bin/env python3
"""Package a local working-tree release with its exact source and validation evidence."""
import argparse
from collections import Counter
from datetime import datetime
import hashlib
import json
from pathlib import Path
import re
import subprocess
import xml.etree.ElementTree as ET
import zipfile
from zoneinfo import ZoneInfo

ROOT = Path(__file__).resolve().parent.parent

def sha(data):
    return hashlib.sha256(data).hexdigest()

def dump(value):
    return (json.dumps(value, ensure_ascii=False, indent=2) + '\n').encode()

def git(*args):
    return subprocess.check_output(['git', *args], cwd=ROOT)

def fresh(path, content):
    with path.open('xb') as output:
        output.write(content)

if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--build-log', type=Path, action='append', required=True)
    parser.add_argument('--supporting-log', type=Path, action='append', default=[], help='Earlier or interrupted logs retained as context, not successful builds')
    parser.add_argument('--verification', type=Path, required=True)
    parser.add_argument('--build-source-sha256', type=Path, required=True)
    parser.add_argument('--output-root', type=Path, default=Path('/sdcard/Download/DSH-Go'))
    args = parser.parse_args()
    config = (ROOT / 'app/build.gradle.kts').read_text()
    version = re.search(r'versionName\s*=\s*"([^"]+)"', config)[1]
    version_code = int(re.search(r'versionCode\s*=\s*(\d+)', config)[1])
    report_path = args.verification.resolve()
    report = json.loads(report_path.read_bytes())
    assert report['kind'] == 'artifact-only-not-device-validation'
    assert report['releaseNotDebuggable'] and report['release64BitNative16KiBAlignment']
    assert report['independentReleaseAndDebugCertificates'] and report['testSharesDebugCertificate']
    assert all(apk['checksPassed'] for apk in report['apks'])
    assert report['apks'][1]['versionName'] == version
    assert report['apks'][1]['signerSha256'] == '9138c44081d7ebab74f4d16df26e92d1cde9ffadb6dcc28364210c9d8d1f0b88'
    logs = [path.resolve() for path in args.build_log]
    supporting_logs = [path.resolve() for path in args.supporting_log]
    assert all(path.is_file() for path in supporting_logs)
    for path in logs:
        text = path.read_text()
        assert 'BUILD SUCCESSFUL' in text and text.rstrip().endswith('Build exit code: 0'), path
    tests = dict(tests=0, failures=0, errors=0, skipped=0)
    junit = sorted((ROOT / 'protocol/build/test-results/test').glob('TEST-*.xml'))
    for path in junit:
        suite = ET.fromstring(path.read_bytes())
        for key in tests:
            tests[key] += int(suite.get(key, '0'))
    assert tests['tests'] > 0 and not any(tests[key] for key in ('failures', 'errors', 'skipped'))
    lint = {}
    for variant in ('debug', 'release'):
        issues = ET.fromstring((ROOT / f'app/build/reports/lint-results-{variant}.xml').read_bytes()).findall('issue')
        lint[variant] = dict(Counter(issue.get('severity') for issue in issues))
        assert not any(issue.get('severity') in ('Fatal', 'Error') for issue in issues)
    files = sorted(set(filter(None, git('ls-files', '--cached', '--others', '--exclude-standard', '-z').decode().split('\0'))))
    source = {}
    for name in files:
        path = ROOT / name
        assert path.is_file() and path.resolve().is_relative_to(ROOT), name
        assert not ({'.git', '.gradle', '.kotlin', 'build', 'artifacts', 'android-sdk', 'arm64-sdk-tools'} & set(path.relative_to(ROOT).parts)), name
        assert path.suffix.lower() not in {'.p12', '.pfx', '.jks', '.keystore'}, name
        assert path.name not in {'local.properties', 'store-password.txt', 'key.properties'}, name
        data = path.read_bytes()
        assert not re.search(rb'(?:gh[pousr]_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{30,}|-----BEGIN (?:RSA |EC |ENCRYPTED )?PRIVATE KEY-----)', data), name
        source[name] = data
    hashes = {name: sha(data) for name, data in source.items()}
    build_hashes = json.loads(args.build_source_sha256.read_bytes())
    critical = {'build.gradle.kts', 'settings.gradle.kts', 'gradle.properties', 'gradlew', 'gradlew.bat',
        'tools/build-android.py', 'app/proguard-rules.pro', 'app/build.gradle.kts', 'app/gradle.lockfile',
        'protocol/build.gradle.kts', 'protocol/gradle.lockfile'}
    actual = {name: digest for name, digest in hashes.items() if name.startswith(('app/src/', 'protocol/src/', 'gradle/')) or name in critical}
    assert build_hashes == actual, 'Build inputs changed after the verified build snapshot'
    now = datetime.now(ZoneInfo('Asia/Shanghai'))
    output_root = args.output_root.expanduser().resolve()
    output_root.mkdir(parents=True, exist_ok=True)
    output = output_root / f'ZhiNengTiKa-native-{version}-{now:%Y%m%d-%H%M%S}'
    output.mkdir(exist_ok=False)
    apks = {}
    for apk, suffix in zip(report['apks'], ('debug', 'release', 'android-test')):
        data = (ROOT / apk['file']).read_bytes()
        assert len(data) == apk['bytes'] and sha(data) == apk['sha256']
        name = f'ZhiNengTiKa-native-{version}-{suffix}.apk'
        fresh(output / name, data)
        apks[name] = {'bytes': len(data), 'sha256': sha(data)}
    manifest = {
        'kind': 'native-android-local-working-tree-delivery', 'createdAt': now.isoformat(),
        'version': version, 'versionCode': version_code,
        'sourceBaseCommit': git('rev-parse', 'HEAD').decode().strip(),
        'sourceIncludesUncommittedChanges': bool(git('status', '--porcelain')),
        'sourceFiles': len(source), 'sourceSha256': hashes,
        'verifiedBuildInputSha256': build_hashes, 'buildInputsMatch': True,
        'githubReleasePublished': False,
        'protocolTests': tests, 'lint': lint,
        'instrumentationTestsCompiledOnly': True, 'deviceTestsExecuted': False,
        'realStudentApiCalled': False, 'apkVerification': report, 'apks': apks,
        'buildLogs': [path.name for path in logs],
        'supportingLogsNotSuccessfulBuilds': [path.name for path in supporting_logs],
    }
    archive_path = output / f'ZhiNengTiKa-native-{version}-source-and-evidence.zip'
    with zipfile.ZipFile(archive_path, 'x', zipfile.ZIP_DEFLATED, compresslevel=6) as archive:
        for name, data in source.items():
            archive.writestr(f'source/{name}', data)
        archive.writestr('evidence/source-sha256.json', dump(hashes))
        archive.writestr('evidence/delivery-manifest.json', dump(manifest))
        archive.writestr('evidence/working-tree.diff', git('diff', '--binary', 'HEAD'))
        archive.writestr('evidence/apk-verification.json', report_path.read_bytes())
        archive.writestr('evidence/release-certificate.pem', (report_path.parent / 'release-certificate.pem').read_bytes())
        for path in logs:
            archive.writestr('evidence/build-logs/' + path.name, path.read_bytes())
        for path in supporting_logs:
            archive.writestr('evidence/supporting-logs-not-successful-builds/' + path.name, path.read_bytes())
        for path in junit:
            archive.writestr('evidence/junit/' + path.name, path.read_bytes())
        for path in sorted((ROOT / 'protocol/build/reports/tests/test').rglob('*')):
            if path.is_file():
                archive.writestr('evidence/junit-html/' + path.relative_to(ROOT / 'protocol/build/reports/tests/test').as_posix(), path.read_bytes())
        for path in sorted((ROOT / 'app/build/reports').glob('lint-results-*')):
            if path.is_file():
                archive.writestr('evidence/lint/' + path.name, path.read_bytes())
        mapping = ROOT / 'app/build/outputs/mapping/release/mapping.txt'
        if mapping.is_file():
            archive.writestr('evidence/r8/mapping.txt', mapping.read_bytes())
    with zipfile.ZipFile(archive_path) as archive:
        assert archive.testzip() is None
        for name, digest in hashes.items():
            assert sha(archive.read('source/' + name)) == digest
    fresh(output / 'delivery-manifest.json', dump(manifest))
    notes = f'''# 新教育智能题卡 · 原生 Android {version}

收藏题卡：列表、目录匹配项和阅读页点星标；首页“我的收藏”或资料库“仅看收藏”。
继续阅读：逐卡记住题号/页签，首页和资料库一键继续。
单题标记：重点、有疑问、待复习可多选，支持仅看标记和清单跳转。
学习记录随加密备份 v2 保存，兼容恢复 1.0.4 的 v1；恢复 v1 后学习记录为空。v2 不能由 1.0.4 恢复。

安装 release.apk，可覆盖升级原生 1.0.0–1.0.4，请勿先卸载。
{tests['tests']} 项 JVM 回归通过；Debug、Release、AndroidTest 编译和静态核验通过。
AndroidTest 仅编译，本轮没有安装或执行真机测试，也未调用真实学生 API。
源码和原始构建/测试/核验证据在 source-and-evidence.zip；包含本次未提交改动，不包含签名私钥或真实题库。尚未发布 GitHub。
'''
    fresh(output / 'README.md', notes.encode())
    fresh(output / 'SHA256SUMS.txt', ''.join(f'{sha(path.read_bytes())}  {path.name}\n' for path in sorted(output.iterdir()) if path.is_file()).encode())
    print('Delivery:', output)
    print('Protocol tests:', tests)
    print('Lint:', lint)
    for path in sorted(output.iterdir()):
        print(path.name, path.stat().st_size, sha(path.read_bytes()))
