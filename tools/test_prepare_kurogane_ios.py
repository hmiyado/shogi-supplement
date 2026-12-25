import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import prepare_kurogane_ios as target


class CheckTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.output = Path(directory.name)
        self.library = self.output / 'engine/ios/build_ios/KuroganeShogi.xcframework/ios-arm64/libkurogane.a'
        self.library.parent.mkdir(parents=True)
        self.library.write_bytes(b'library')
        self.analyzer = self.output / 'Analyzer.kt'
        self.analyzer.write_text(f'engineRev = "{target.REVISION}",')
        self.stamp(target.REVISION)
        patcher = patch.object(target, 'read_micro')
        self.read_micro = patcher.start()
        self.addCleanup(patcher.stop)

    def stamp(self, revision):
        value = {'revision': revision, 'libraries': target.library_digests(self.output)}
        (self.output / 'build.json').write_text(json.dumps(value))

    def check(self):
        target.check(self.output, self.analyzer)

    def test_matching_build_is_accepted(self):
        self.check()
        self.read_micro.assert_called_once_with(self.output / 'micro')

    def test_other_revision_is_rejected(self):
        self.stamp('0' * 40)
        with self.assertRaises(ValueError):
            self.check()

    def test_replaced_library_is_rejected(self):
        self.library.write_bytes(b'other')
        with self.assertRaises(ValueError):
            self.check()

    def test_revision_recorded_by_the_app_must_match(self):
        self.analyzer.write_text('engineRev = "abc",')
        with self.assertRaises(ValueError):
            self.check()

    def test_missing_build_is_rejected(self):
        (self.output / 'build.json').unlink()
        with self.assertRaises(FileNotFoundError):
            self.check()


if __name__ == '__main__':
    unittest.main()
