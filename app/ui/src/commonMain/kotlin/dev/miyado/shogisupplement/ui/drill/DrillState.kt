package dev.miyado.shogisupplement.ui.drill

import dev.miyado.shogisupplement.board.PieceType
import dev.miyado.shogisupplement.board.ShogiMove
import dev.miyado.shogisupplement.board.ShogiSquare
import dev.miyado.shogisupplement.db.BlunderRecord
import dev.miyado.shogisupplement.drill.DrillJudge

/**
 * ドリル画面の UI 状態。
 *
 * lifecycle 依存のないプレーンな Kotlin 型。
 */
sealed class DrillUiState {
    /** 候補読み込み中。 */
    object Loading : DrillUiState()

    /** ドリル出題対象がない（◎/○ がゼロ件）。 */
    object NoCandidates : DrillUiState()

    /** 出題中。ユーザーが盤面で手を選ぶ状態。 */
    data class Question(
        val blunder: BlunderRecord,
        /** 現在表示中の SFEN（出題局面）。 */
        val sfenCurrent: String,
        /** 選択中の盤上マス（駒を選んだ場合）。 */
        val selectedFrom: ShogiSquare? = null,
        /** 選択中の持ち駒種（持ち駒を選んだ場合）。 */
        val selectedDropType: PieceType? = null,
        /** ハイライトすべき合法目的マス。 */
        val legalDestinations: Set<ShogiSquare> = emptySet(),
        /** 成り選択ダイアログを表示中かどうか。 */
        val showPromoteDialog: Boolean = false,
        /** 成り選択待ちの手（ダイアログ表示中のみセット）。 */
        val pendingPromoteMove: ShogiMove? = null,
        /** この問題のこれまでの解答回数（周回情報表示用）。 */
        val attemptCount: Int = 0,
        /** 出題候補の総問題数（周回情報表示用）。 */
        val totalCandidates: Int = 0,
        /** 盤を180度反転するか（出題元の局で自分が後手の場合）。 */
        val flip: Boolean = false,
        /** ここまでに盤へ入力した手（USI）。先頭が予測手、以降は任意で続けた読み筋。 */
        val moves: List<String> = emptyList(),
        /**
         * エンジン判定の待ち。
         * Why not 別の状態にする: 盤ごと差し替わると、答えた直後に自分が何を指したか
         * 確かめられなくなる。待ちは押したボタンの中だけで示す。
         */
        val isJudging: Boolean = false,
        /** 出題開始からの経過時間（ミリ秒）。バックグラウンド中は停止する。 */
        val elapsedMs: Long = 0L,
    ) : DrillUiState()

    /** 判定結果を表示中。 */
    data class Result(
        val drillResult: DrillJudge.DrillResult,
        val blunder: BlunderRecord,
        /** 出題局面の SFEN（結果画面でも盤を表示するため保持する）。 */
        val sfenBefore: String,
        /**
         * 出題時の flip 設定（後手視点フラグ）。 = game.userSide == "gote"。
         * DrillScreen のナビラベル形勢サフィックス（evalSuffixText）計算で userIsGote
         * としても再利用する（MainActivity.kt の BEST_PV 形勢行と同じ定義のため）。
         */
        val flip: Boolean = false,
        /** 予測手のあとにユーザーが続けて入力した読み筋（USI手列をスペース区切り）。未入力ならnull。 */
        val readPv: String? = null,
        /**
         * ユーザーのラインの末尾からエンジンが返した続き。
         * Why not blunderへ持たせない: blunder.bestPvは悪手レコードの最善手順で、
         * 保存対象。ユーザーの手順の続きは今回の解答の話なので画面の状態に留める。
         */
        val userLineExtension: List<String> = emptyList(),
        /** 解答までにかかった時間（ミリ秒）。 */
        val elapsedMs: Long? = null,
    ) : DrillUiState()
}

/** 経過ミリ秒をタイマー表示（MM:SS、1時間以上は H:MM:SS）へ整形する。 */
fun formatDrillElapsedTime(elapsedMs: Long): String {
    val totalSeconds = (elapsedMs.coerceAtLeast(0L)) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    val mm = minutes.toString().padStart(2, '0')
    val ss = seconds.toString().padStart(2, '0')
    return if (hours > 0L) "$hours:$mm:$ss" else "$mm:$ss"
}
