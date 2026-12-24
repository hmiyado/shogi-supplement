"""Compare archived Háo scores with Kurogane on one position per decisive game."""
import argparse
from concurrent.futures import ThreadPoolExecutor
import hashlib
import json
import math
from pathlib import Path
import statistics

from compare_drill_nodes import profile_engine, sha


def key(value):
    return int(hashlib.sha256(value.encode()).hexdigest(), 16)


def select(games_file, scores_file, count):
    games = {}
    with games_file.open() as source:
        for line in source:
            game = json.loads(line)
            if game.get('winner') in ('sente', 'gote') and game['variant'] == 'standard' and game['moves']:
                games[game['id']] = game
    if len(games) < count:
        raise ValueError('Too few decisive games')
    sample = {}
    for index, gid in enumerate(sorted(games, key=key)[:count]):
        game = games[gid]
        moves = game['moves'].split()
        ply = key('ply:' + gid) % len(moves)
        sample[gid, ply] = dict(i=index, ply=ply, moves=moves[:ply], played=moves[ply],
                                y=int((ply % 2 == 0) == (game['winner'] == 'sente')))
    with scores_file.open() as source:
        for line in source:
            item = json.loads(line)
            row = sample.get((item['game_id'], item['ply']))
            if row is None:
                continue
            if ('hao' in row or item['nodes_limit'] != 400000 or row['played'] != item['played']
                    or item['pvs'][0]['multipv'] != 1):
                raise ValueError('Ambiguous or incompatible archived score')
            row['hao'] = item['pvs'][0]['score']
    if any('hao' not in row for row in sample.values()):
        raise ValueError('Incomplete archive')
    return list(sample.values())


def collect(rows, profile, output, workers):
    evaluation = Path(profile['evaluation'])
    manifest = dict(profile=profile, binary=sha(profile['binary']), nn=sha(evaluation / 'nn.bin'),
                    progress=sha(evaluation / 'progress.bin'), collector=sha(__file__),
                    sample=hashlib.sha256(json.dumps(rows, sort_keys=True).encode()).hexdigest())
    checkpoint = output / 'manifest.json'
    if output.exists():
        if not checkpoint.is_file() or json.loads(checkpoint.read_text()) != manifest:
            raise ValueError('Output belongs to a different experiment')
    else:
        output.mkdir(parents=True)
        checkpoint.write_text(json.dumps(manifest, indent=2))

    def worker(index):
        engine = None
        try:
            for row in rows[index::workers]:
                path = output / f"{row['i']:06d}.json"
                moves = row.pop('moves')
                row.pop('played')
                if path.exists():
                    saved = json.loads(path.read_text())
                    if any(saved[k] != v for k, v in row.items()):
                        raise ValueError('Inconsistent checkpoint')
                    row.update(saved)
                    continue
                if engine is None:
                    engine = profile_engine(profile)
                result = engine.search(moves, 400000)
                first = result['pvs']['1']
                row.update(k=first['score'], bounded=first['bounded'],
                           matched=first['pv'][0] == result['bestmove'])
                temporary = path.with_suffix('.partial')
                temporary.write_text(json.dumps(row))
                temporary.replace(path)
        finally:
            if engine is not None:
                engine.close()

    with ThreadPoolExecutor(workers) as pool:
        list(pool.map(worker, range(workers)))


def probability(cp, scale):
    return 1 / (1 + math.exp(-cp / scale))


def fit(rows):
    # The log-loss derivative is monotone in the inverse scale.
    lo, hi = 1 / 5000, 1 / 50
    for _ in range(50):
        mid = (lo + hi) / 2
        gradient = sum(r['k']['cp'] * (probability(r['k']['cp'], 1 / mid) - r['y']) for r in rows)
        if gradient < 0:
            lo = mid
        else:
            hi = mid
    return 2 / (lo + hi)


def summarize(rows):
    if sorted(r['i'] for r in rows) != list(range(len(rows))):
        raise ValueError('Missing or duplicate sample index')
    pairs = [r for r in rows if 'cp' in r['hao'] and 'cp' in r['k'] and not r['bounded'] and r['matched']]
    if len({r['i'] % 5 for r in pairs}) != 5:
        raise ValueError('Insufficient numeric positions for five folds')
    folds = [fit([r for r in pairs if r['i'] % 5 != f]) for f in range(5)]
    same_sample_hao = [dict(r, k=r['hao']) for r in pairs]
    result = dict(hao_refit_scale=fit(same_sample_hao), total=len(rows), paired_cp=len(pairs), fitted_scale=fit(pairs), fold_scales=folds,
                  non_cp=sum('cp' not in r['hao'] or 'cp' not in r['k'] for r in rows),
                  bounded=sum(r['bounded'] for r in rows), mismatch=sum(not r['matched'] for r in rows))
    baseline = [probability(r['hao']['cp'], 1254) for r in pairs]
    for name, values in [
        ('hao', baseline),
        ('unchanged', [probability(r['k']['cp'], 1254) for r in pairs]),
        ('held_out', [probability(r['k']['cp'], folds[r['i'] % 5]) for r in pairs]),
    ]:
        loss = [-math.log(max(1e-15, p if r['y'] else 1 - p)) for r, p in zip(pairs, values)]
        result[name] = dict(log_loss=statistics.mean(loss),
                            brier=statistics.mean((p - r['y']) ** 2 for p, r in zip(values, pairs)),
                            mean_gap_pp=statistics.mean(abs(p - q) * 100 for p, q in zip(values, baseline)),
                            bins=[])
        for i in range(10):
            group = [(p, r['y']) for p, r in zip(values, pairs) if min(9, int(p * 10)) == i]
            if group:
                result[name]['bins'].append(dict(bin=i, n=len(group), predicted=statistics.mean(p for p, _ in group),
                                                 observed=statistics.mean(y for _, y in group)))
    return result


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--games', type=Path, required=True)
    parser.add_argument('--scores', type=Path, required=True)
    parser.add_argument('--profiles', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--count', type=int, default=1200)
    parser.add_argument('--workers', type=int, default=1)
    args = parser.parse_args()
    if args.count < 5 or args.workers < 1 or args.workers > args.count:
        parser.error('Require count >= 5 and 1 <= workers <= count')
    profile, = [p for p in json.loads(args.profiles.read_text())
                if p.get('engine_kind') == 'kurogane_micro' and p['fv_scale'] == 24]
    rows = select(args.games, args.scores, args.count)
    collect(rows, profile, args.output, args.workers)
    report = summarize(rows)
    (args.output / 'summary.json').write_text(json.dumps(report, indent=2) + '\n')
    print(json.dumps(report))
