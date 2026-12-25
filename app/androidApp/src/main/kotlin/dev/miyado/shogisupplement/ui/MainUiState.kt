package dev.miyado.shogisupplement.ui

import dev.miyado.shogisupplement.drill.DrillMode
import dev.miyado.shogisupplement.db.BlunderRecord
import dev.miyado.shogisupplement.db.GameRecord
import dev.miyado.shogisupplement.db.SavedGameFilter
import dev.miyado.shogisupplement.db.PositionEvalRow
import dev.miyado.shogisupplement.pipeline.InProgressAnalysis
import dev.miyado.shogisupplement.pipeline.ProgressiveReportState
import dev.miyado.shogisupplement.ui.report.ReportScreenState
import dev.miyado.shogisupplement.ui.home.DrillRecordCardData
import dev.miyado.shogisupplement.ui.home.StrengthCardData
import dev.miyado.shogisupplement.ui.home.TodaysDrillHint
import dev.miyado.shogisupplement.ui.drillrecord.DrillRecordDetailData
import dev.miyado.shogisupplement.ui.strength.StrengthDetailData
import dev.miyado.shogisupplement.navigation.AppDestination

/** メイン画面のUI状態。 */
sealed class MainUiState {
    object Repertoire : MainUiState()
    object Loading : MainUiState()
    data class Home(
        val pastGames: List<GameRecord>,
        val isLoggedIn: Boolean = false,
        val isUploading: Boolean = false,
        val strengthCard: StrengthCardData? = null,
        val todaysDrillHint: TodaysDrillHint? = null,
        val drillRecordCard: DrillRecordCardData? = null,
        /**
         * 解析中セッション（[dev.miyado.shogisupplement.pipeline.InProgressAnalysisRegistry]の
         * 現在スナップショット）。カードタップで [MainViewModel.resumeAnalyzing] へ渡し、
         * AnalyzingReport画面へ再接続する。
         */
        val analyzingSessions: List<InProgressAnalysis> = emptyList(),
        /** 同じホーム表示中のデータ更新と、別の画面からの再入場を区別する。 */
        val visitId: Any = Any(),
    ) : MainUiState()

    /**
     * 解析中レポート画面。解析開始と同時にこの状態へ遷移し、完了したら
     * [ShowReport] へ差し替わる。GameRecordはDB保存後にしか存在しないため、
     * このデータクラスはGameRecordを持たずKIFパース直後に確定する情報だけで構成する。
     *
     * @param titleHint トップバーの暫定タイトル。確定後の表示名とは一致しないことがある
     */
    data class AnalyzingReport(
        val titleHint: String,
        val moves: List<String>,
        val userSide: String?,
        val progressive: ProgressiveReportState,
        val requestId: String? = null,
    ) : MainUiState()
    data class ShowReport(
        val report: ReportScreenState,
        /** 形勢の表示単位（'cp' = 評価値 / 'wp' = 勝率）。 */
        val evalDisplay: String = "cp",
        /**
         * この画面遷移が[AnalyzingReport]からの解析完了直後かどうか。trueのときだけ
         * 解析完了バナーを一度出す（棋譜一覧経由の表示ではfalseのまま）。
         */
        val justCompleted: Boolean = false,
        val initialPlyIndex: Int = 0,
        val returnToRepertoire: Boolean = false,
    ) : MainUiState()
    data class Error(val message: String, val pastGames: List<GameRecord> = emptyList()) : MainUiState()
    /** ドリル画面に遷移する。 */
    data class Drill(val mode: DrillMode = DrillMode.NORMAL) : MainUiState()
    /** アカウント画面に遷移する。 */
    object Account : MainUiState()
    /** OSSライセンス一覧画面に遷移する（戻り先は設定画面）。 */
    object Licenses : MainUiState()
    /** 設定画面（棋力・アカウント・規約・ライセンスの集約ハブ）。 */
    object Settings : MainUiState()
    /** 棋力統計画面（ホーム画面の推定棋力カードタップで遷移）。 */
    data class StrengthDetail(val data: StrengthDetailData) : MainUiState()

    data class OpeningRecord(val data: StrengthDetailData) : MainUiState()

    /** 学習の記録の詳細画面。 */
    data class DrillRecordDetail(val data: DrillRecordDetailData) : MainUiState()
    /** デバッグ画面（BuildConfig.DEBUG のみ表示）。 */
    object Debug : MainUiState()
    /** 棋譜一覧画面。 */
    data class GameList(
        val dataRevision: Long = 0,
        /** ログイン中かつ未アップロードがある場合のカウント（0 = ボタン非表示）。 */
        val pendingUploadCount: Int = 0,
        val isUploading: Boolean = false,
        val uploadResult: String? = null,
        val savedFilters: List<SavedGameFilter> = emptyList(),
    ) : MainUiState()
}

/** 棋力統計のデータを持つ画面だけを差し替え、他の画面はそのまま返す。 */
internal fun MainUiState.withStrengthDetail(data: StrengthDetailData): MainUiState = when (this) {
    is MainUiState.StrengthDetail -> copy(data = data)
    is MainUiState.OpeningRecord -> copy(data = data)
    else -> this
}

/** 表示用データを持つAndroid状態を、共通の遷移先へ対応付ける。 */
internal val MainUiState.destination: AppDestination
    get() = when (this) {
        MainUiState.Loading, is MainUiState.Home, is MainUiState.Error -> AppDestination.HOME
        is MainUiState.AnalyzingReport -> AppDestination.ANALYZING
        is MainUiState.ShowReport -> AppDestination.REPORT
        MainUiState.Repertoire -> AppDestination.REPERTOIRE
        is MainUiState.Drill -> AppDestination.DRILL
        MainUiState.Account -> AppDestination.ACCOUNT
        MainUiState.Licenses -> AppDestination.LICENSES
        MainUiState.Settings -> AppDestination.SETTINGS
        is MainUiState.StrengthDetail -> AppDestination.STRENGTH_DETAIL
        is MainUiState.OpeningRecord -> AppDestination.OPENING_RECORD
        is MainUiState.DrillRecordDetail -> AppDestination.DRILL_RECORD_DETAIL
        MainUiState.Debug -> AppDestination.DEBUG
        is MainUiState.GameList -> AppDestination.GAME_LIST
    }
