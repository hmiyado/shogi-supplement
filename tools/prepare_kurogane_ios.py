"""Build the pinned local game analyzer for the optional iOS project."""
import argparse
from pathlib import Path
import subprocess

from prepare_kurogane_probe import stage_ios_engine

REVISION = 'c5d8d769cb49bfff76ca82ec71de6a0c36be5c0c'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--repo', type=Path, required=True)
    parser.add_argument('--micro', type=Path, required=True)
    args = parser.parse_args()
    output = Path(__file__).resolve().parents[1] / 'app/iosApp/build/kurogane'
    stage_ios_engine(args.repo, REVISION, args.micro, output)
    subprocess.run(['bash', 'build_ios_xcframework.sh'], cwd=output / 'engine/ios', check=True)


if __name__ == '__main__':
    main()
