package dev.miyado.shogisupplement.blunder

import dev.miyado.shogisupplement.engine.AnalysisVersion
import kotlin.math.roundToInt

/**
 * レポート手送り時の局面評価値表示。
 *
 * position_eval は先手視点（正 = 先手優勢）で保存されているため、
 * ユーザーが後手のときは符号を反転してユーザー視点に揃える。
 *
 * 表示規約（DESIGN.md）:
 * - 符号は必ず付ける（+/−/±0）。数値は Mono フォント（表示側で指定）
 * - 正（ユーザー優勢）= 紺青、負（劣勢）= 朱、0 = 中立
 */
object PositionEvalDisplay {

    /** 表示状態: テキストと優劣（色分け用）。 */
    data class EvalLabel(
        val value: EvalText,
        /** 正 = ユーザー優勢（紺青）、負 = 劣勢（朱）、0 = 互角（中立）。 */
        val sign: Int,
    ) {
        constructor(text: String, sign: Int) : this(EvalText.Literal(text), sign)
    }

    sealed interface EvalText {
        data class Literal(val text: String) : EvalText
        data class Cp(val value: Int) : EvalText
        data class WinProbability(val percent: Int) : EvalText
        data class Mate(val moves: Int) : EvalText
        data class Win(val moves: Int) : EvalText
        data class WinTerminal(val wins: Boolean) : EvalText
        data object MateWin : EvalText
        data object MateLoss : EvalText
    }

    /** 評価値の表示ラベルを返す。 @param scoreCp 先手視点cp。 @param mateIn 詰みまでの手数。 @param userIsGote 後手視点か。 @param evalDisplay 表示単位。 @param ply 局面の手数。 */
    fun format(
        scoreCp: Int?,
        mateIn: Int?,
        userIsGote: Boolean,
        evalDisplay: String,
        ply: Int? = null,
        mateVerified: Boolean = true,
        version: AnalysisVersion = AnalysisVersion.LEGACY,
    ): EvalLabel? {
        if (evalDisplay == "wp" && version == AnalysisVersion.UNSUPPORTED) return null
        if (evalDisplay == "wp" && version == AnalysisVersion.KUROGANE_V2) {
            val senteProbability = when {
                mateIn == 0 && mateVerified && ply != null -> if (ply % 2 == 0) 0.0 else 1.0
                mateIn == 0 -> null
                mateIn != null -> KuroganeWinProb.forMover(Score.Mate(mateIn, mateVerified))
                scoreCp != null -> KuroganeWinProb.forMover(Score.Cp(scoreCp))
                else -> null
            }
            if (senteProbability != null) {
                val p = if (userIsGote) 1 - senteProbability else senteProbability
                return EvalLabel(EvalText.WinProbability((p * 100).roundToInt()), p.compareTo(0.5))
            }
        }
        // 詰み局面: 手数つきで「N手詰」。ユーザー視点の勝ち負けで符号を決める
        if (mateIn != null) {
            // mate_in=0: その局面の手番側が詰まされている。ply の奇偶から手番を特定する
            if (mateIn == 0) {
                val userWins = if (ply != null) {
                    val isSenteToMove = (ply % 2 == 0)
                    userIsGote == isSenteToMove
                } else {
                    false // ply 不明時は負けとして安全側に倒す
                }
                val text = if (!mateVerified) EvalText.WinTerminal(userWins)
                           else if (userWins) EvalText.MateWin else EvalText.MateLoss
                return EvalLabel(text, sign = if (userWins) 1 else -1)
            }
            val userMate = if (userIsGote) -mateIn else mateIn
            val text = if (mateVerified) EvalText.Mate(userMate) else EvalText.Win(userMate)
            return EvalLabel(text, sign = if (userMate > 0) 1 else -1)
        }
        val cp = scoreCp ?: return null
        val userCp = if (userIsGote) -cp else cp
        return when (evalDisplay) {
            "wp" -> {
                val pct = (DisplayWinProb.winProb(userCp) * 100).roundToInt()
                EvalLabel(
                    EvalText.WinProbability(pct),
                    sign = userCp.compareTo(0),
                )
            }
            else -> EvalLabel(
                EvalText.Cp(userCp),
                sign = userCp.compareTo(0),
            )
        }
    }
}
