"""Stage an isolated iOS probe and serial USI profiles without building or searching."""
import argparse
import hashlib
import json
from pathlib import Path
import subprocess

MICRO = {
    'nn.bin': '7f9545dbf73b87acf312146daabf59c4f17d0845c87d587fa19caed51707dddb',
    'progress.bin': 'a2d18f0564639c945b5d6469e9b437cd64a526ad4fbcef02ab1d8f547d08e5f1',
}


def read_micro(directory):
    assets = {}
    for name, digest in MICRO.items():
        data = (directory / name).read_bytes()
        if hashlib.sha256(data).hexdigest() != digest:
            raise ValueError(f'Unexpected micro file: {name}')
        assets[name] = data
    return assets


def prepare(repo, revision, micro, baseline, output):
    first = json.loads(baseline.read_text())
    if first.get('engine_kind', 'yaneuraou') != 'yaneuraou':
        raise ValueError('Expected a YaneuraOu baseline')
    for key in ('binary', 'evaluation'):
        first[key] = str(Path(first[key]).resolve(strict=True))
    if not Path(first['binary']).is_file() or not (Path(first['evaluation']) / 'nn.bin').is_file():
        raise ValueError('Incomplete baseline')
    rev = stage_ios_engine(repo, revision, micro, output)
    profiles = [first] + [
        dict(name=f'kurogane-micro-{scale}', engine_kind='kurogane_micro', engine_revision=rev,
             evaluation=str((output / 'micro').resolve()), binary=str((output / 'kurogane_usi').resolve()),
             fv_scale=scale) for scale in (24, 20)]
    (output / 'profiles.json').write_text(json.dumps(profiles, indent=2) + '\n')


def stage_ios_engine(repo, revision, micro, output):
    def git(*args):
        return subprocess.check_output(['git', '-C', str(repo), *args])

    rev = git('rev-parse', '--verify', '--end-of-options', revision + '^{commit}').decode().strip()
    assets = read_micro(micro)
    files = ['engine/ios/build_ios_xcframework.sh',
             'engine/cpp/c_api.cpp', 'engine/cpp/usi_main.cpp']
    entries = git('ls-tree', '-r', '--name-only', rev, 'engine/cpp').decode().splitlines()
    files.extend(name for name in entries if name.endswith(('.hpp', '.h')))
    sources = {name: git('show', f'{rev}:{name}') for name in files}
    # Xcode 27 cannot inspect LLVM bitcode members in the static archive.
    script = 'engine/ios/build_ios_xcframework.sh'
    sources[script] = sources[script].replace(b'  -flto\n', b'').replace(b'version-min=14.0', b'version-min=17.0')
    output.mkdir(parents=True, exist_ok=False)
    for name, data in sources.items():
        path = output / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data)
    # XCFramework copies the header and module map into the same Headers directory.
    (output / 'engine/ios/module.modulemap').write_text(
        'module KuroganeShogiC {\n    header "c_api.h"\n    export *\n}\n')
    (output / 'micro').mkdir()
    for name, data in assets.items():
        (output / 'micro' / name).write_bytes(data)
    return rev


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    for arg in ('repo', 'micro', 'baseline', 'output'):
        parser.add_argument('--' + arg, type=Path, required=True)
    parser.add_argument('--revision', required=True)
    prepare(**vars(parser.parse_args()))
