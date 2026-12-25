package dev.miyado.shogisupplement.engine

import dev.miyado.shogisupplement.blunder.Score
import kotlinx.coroutines.flow.Flow

/**
 * 読みの途中経過。
 * @param candidates 評価の高い順の候補。合法手がない局面では空。
 */
data class StudySnapshot(val depth: Int, val candidates: List<PvInfo>) {
    /** 手数まで確かめた詰み。これより深く読んでも結論は変わらない。 */
    val isProvenMate: Boolean
        get() = (candidates.firstOrNull()?.score as? Score.Mate)?.verified == true
}

/** 局面を読み続け、深くなるたびに候補を届ける検討用エンジン。 */
interface LiveStudyEngine {
    /** 収集をやめるまで読み続ける。詰みを確かめたときと、読み切ったときだけ自ら終わる。 */
    fun analyze(sfen: String, moves: List<String>, multiPv: Int): Flow<StudySnapshot>

    /** 手番側の表示勝率。nullなら評価値と同じ表示にする。 */
    fun displayWinProbability(score: Score): Double?

    fun quit()
}
