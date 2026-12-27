package dev.miyado.shogisupplement.opening

import dev.miyado.shogisupplement.board.PieceType.BISHOP
import dev.miyado.shogisupplement.board.PieceType.GOLD
import dev.miyado.shogisupplement.board.PieceType.KING
import dev.miyado.shogisupplement.board.PieceType.PAWN
import dev.miyado.shogisupplement.board.PieceType.SILVER
import dev.miyado.shogisupplement.board.PieceType

private const val PLY_CAP = 40
private const val QUICK_ATTACK = "対振り急戦"

private fun p(type: PieceType, file: Int, rank: Int) = PiecePlacement(type, BfSquare(file, rank))

private fun sample(label: String, moves: String, matches: Boolean) =
    OpeningSample(label, usi(moves), matches)

/** 振り飛車を相手にした居飛車側の戦型。 */
internal val AGAINST_FURIBISHA_DEFS = listOf(
    PlacementDef(
        name = "対振り持久戦",
        slug = "taifuri-jikyusen",
        kind = OpeningKind.STRATEGY,
        required = listOf(p(KING, 7, 8), p(BISHOP, 7, 7), p(SILVER, 7, 9), p(GOLD, 5, 8)),
        plyCap = PLY_CAP,
        conditions = listOf(AgainstFuribisha, NoCaptureBeforeAchievement),
        source = "ameblo.jp/kazeninaritai81/entry-12420626006.html（「▲７七角と上がってじっくり戦う将棋」）。" +
            "玉7八・銀7九・金5八と手数の上限はこのアプリの定義",
        samples = listOf(
            sample("成立する手順", "7g7f 4c4d 5i6h 8b4b 6h7h 3c3d 8h7g 5a6b 4i5h", matches = true),
            sample("相手が振っていないので成立しない", "7g7f 4c4d 5i6h 8c8d 6h7h 3c3d 8h7g 5a6b 4i5h", matches = false),
        ),
    ),
    PlacementDef(
        name = "エルモ急戦",
        slug = "elmo-kyusen",
        kind = OpeningKind.STRATEGY,
        required = listOf(p(KING, 7, 8), p(SILVER, 6, 8), p(GOLD, 7, 9)),
        plyCap = PLY_CAP,
        conditions = listOf(AgainstFuribisha),
        broaderTag = QUICK_ATTACK,
        source = "振り飛車に対してエルモ囲いから仕掛ける指し方の一般的な呼び方。手数の上限はこのアプリの定義",
        samples = listOf(
            sample("成立する手順", "5i6h 8b4b 6h7h 4c4d 7i6h 3c3d 6i7i 5a6b", matches = true),
            sample("相手が振っていないので成立しない", "5i6h 8c8d 6h7h 4c4d 7i6h 3c3d 6i7i 5a6b", matches = false),
        ),
    ),
    PlacementDef(
        name = "対振り金無双急戦",
        slug = "taifuri-kinmusou-kyusen",
        kind = OpeningKind.STRATEGY,
        required = listOf(p(KING, 7, 8), p(SILVER, 7, 9), p(GOLD, 6, 8), p(GOLD, 5, 8), p(PAWN, 7, 6)),
        plyCap = PLY_CAP,
        conditions = listOf(AgainstFuribisha),
        broaderTag = QUICK_ATTACK,
        source = "このアプリの定義（角道を開けた居飛車の金無双）",
        samples = listOf(
            sample(
                "成立する手順",
                "7g7f 4c4d 5i6h 8b4b 6h7h 3c3d 6i6h 5a6b 4i5h 6b7b",
                matches = true,
            ),
            sample(
                "角道を開けていないので成立しない",
                "5g5f 4c4d 5i6h 8b4b 6h7h 3c3d 6i6h 5a6b 4i5h 6b7b",
                matches = false,
            ),
        ),
    ),
    PlacementDef(
        name = QUICK_ATTACK,
        slug = "taifuri-kyusen",
        kind = OpeningKind.STRATEGY,
        required = listOf(p(KING, 7, 8), p(SILVER, 4, 6)),
        plyCap = PLY_CAP,
        conditions = listOf(AgainstFuribisha),
        source = "このアプリの定義（舟囲いの玉から右銀を4六へ繰り出す形）",
        samples = listOf(
            sample(
                "成立する手順",
                "3g3f 8b4b 5i6h 4c4d 6h7h 3c3d 3i3h 5a6b 3h3g 6b7b 3g4f 7b8b",
                matches = true,
            ),
            sample(
                "右銀が4六へ出る前なので成立しない",
                "3g3f 8b4b 5i6h 4c4d 6h7h 3c3d 3i3h 5a6b 3h3g 6b7b",
                matches = false,
            ),
        ),
    ),
)
