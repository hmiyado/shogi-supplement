import json
import math
from pathlib import Path
import tempfile
import unittest

from calibrate_display_winprob import fit, select, summarize


class CalibrationTest(unittest.TestCase):
    def setUp(self):
        self.rows = [dict(i=i, k={'cp': 1000}, hao={'cp': 1000}, y=int(i < 15),
                          matched=True, bounded=False) for i in range(20)]

    def test_known_odds(self):
        self.assertAlmostEqual(fit(self.rows), 1000 / math.log(3))
        result = summarize(self.rows)
        self.assertAlmostEqual(result['held_out']['brier'], .1875)
        self.assertEqual(result['unchanged']['mean_gap_pp'], 0)

    def test_fold_does_not_fit_its_own_outcome(self):
        before = summarize(self.rows)
        self.rows[0]['y'] = 0
        after = summarize(self.rows)
        self.assertEqual(before['fold_scales'][0], after['fold_scales'][0])
        self.assertNotEqual(before['fitted_scale'], after['fitted_scale'])

    def test_exclusions_and_duplicates(self):
        self.rows[0]['k'] = {'mate': 3}
        self.rows[1]['matched'] = False
        self.rows[2]['bounded'] = True
        self.assertEqual(summarize(self.rows)['paired_cp'], 17)
        with self.assertRaises(ValueError):
            summarize(self.rows + self.rows[:1])

    def test_outcome_is_relative_to_side_to_move(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            games = [dict(id=str(i), moves='7g7f 3c3d', variant='standard', winner='gote') for i in range(10)]
            scores = [dict(game_id=g['id'], ply=ply, played=move, nodes_limit=400000,
                           pvs=[dict(multipv=1, score={'cp': 0})])
                      for g in games for ply, move in enumerate(g['moves'].split())]
            for name, rows in [('games', games), ('scores', scores)]:
                (root / name).write_text('\n'.join(map(json.dumps, rows)))
            sample = select(root / 'games', root / 'scores', 10)
            self.assertEqual({(r['ply'], r['y']) for r in sample}, {(0, 0), (1, 1)})
