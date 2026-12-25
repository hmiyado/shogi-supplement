"""Build and check the pinned local game analyzer bundled with the iOS app."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess

from prepare_kurogane_probe import read_micro, stage_ios_engine

REVISION = '1dd3fa606d0f6ef030b4ded56d5db7c26f5ce4e6'
APP = Path(__file__).resolve().parents[1] / 'app'
OUTPUT = APP / 'iosApp/build/kurogane'
ANALYZER = APP / 'analysis/src/commonMain/kotlin/dev/miyado/shogisupplement/engine/KuroganeGameAnalyzer.kt'


def library_digests(output):
    framework = output / 'engine/ios/build_ios/KuroganeShogi.xcframework'
    return {str(path.relative_to(framework)): hashlib.sha256(path.read_bytes()).hexdigest()
            for path in sorted(framework.rglob('*.a'))}


def build(repo, micro, output=OUTPUT):
    stage_ios_engine(repo, REVISION, micro, output)
    subprocess.run(['bash', 'build_ios_xcframework.sh'], cwd=output / 'engine/ios', check=True)
    stamp = {'revision': REVISION, 'libraries': library_digests(output)}
    (output / 'build.json').write_text(json.dumps(stamp, indent=2) + '\n')


def check(output=OUTPUT, analyzer=ANALYZER):
    """The app records the revision with every analysis, so a stale library would mislabel results."""
    stamp = json.loads((output / 'build.json').read_text())
    if stamp['revision'] != REVISION:
        raise ValueError(f"Built from {stamp['revision']}, expected {REVISION}")
    if not stamp['libraries'] or stamp['libraries'] != library_digests(output):
        raise ValueError('The library differs from the recorded build')
    read_micro(output / 'micro')
    recorded = re.search(r'engineRev = "(\w+)"', analyzer.read_text())
    if recorded is None or recorded[1] != REVISION:
        raise ValueError('The app records a different engine revision')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true', help='verify the existing build without rebuilding')
    parser.add_argument('--repo', type=Path)
    parser.add_argument('--micro', type=Path)
    args = parser.parse_args()
    if args.check:
        check()
    elif args.repo and args.micro:
        build(args.repo, args.micro)
    else:
        parser.error('--repo and --micro are required unless --check is given')


if __name__ == '__main__':
    main()
