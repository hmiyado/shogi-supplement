import json
from pathlib import Path
import tempfile
import unittest

try:
    import shogi
except ModuleNotFoundError:
    shogi = None
else:
    from verify_engine_profiles import compare_pair, verify


@unittest.skipIf(shogi is None, "Requires python-shogi")
class ProfileDiagnosticsTest(unittest.TestCase):
    def test_only_exact_matching_scores(self):
        def row(move, score, bounded=False):
            return dict(bestmove='7g7f', pvs={'1': dict(score=score, bounded=bounded, pv=[move])})

        good = row('7g7f', {'cp': 100})
        others = [row('7g7f', {'cp': -20}), row('7g7f', {'mate': 3}),
                  row('2g2f', {'cp': 250}), row('7g7f', {'cp': 250}, True)]
        result = compare_pair([(good, other) for other in others])
        self.assertEqual(result['positions'], 4)
        self.assertEqual(result['cp_pairs'], 1)
        self.assertEqual(result['median_absolute_cp_gap'], 120)

    def test_invalid_continuation_is_reported_and_strict_mode_rejects(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            position = dict(moves_before=[], sfen_before=shogi.Board().sfen())
            manifest = dict(profiles=[dict(name='probe')], count=1, positions=[position], multipv=1)
            (root / 'manifest.json').write_text(json.dumps(manifest))
            result = dict(bestmove='7g7f', pvs={'1': dict(pv=['7g7f', '7g7f'])},
                          raw=['info depth 1 score cp 0 pv 7g7f 7g7f'])
            row = dict(profile='probe', index=0, result=result)
            (root / '000-0.json').write_text(json.dumps(row))
            with self.assertRaises(AssertionError):
                verify(root)
            report = verify(root, collect_invalid=True)
            self.assertEqual(len(report['invalid_lines']), 1)
            self.assertTrue(report['invalid_lines'][0]['final'])
            self.assertFalse(report['invalid_lines'][0]['terminal'])
