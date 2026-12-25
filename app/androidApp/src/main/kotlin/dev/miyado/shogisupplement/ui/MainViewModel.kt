package dev.miyado.shogisupplement.ui

import dev.miyado.shogisupplement.repertoire.forRepertoire
import dev.miyado.shogisupplement.drill.DrillMode

import dev.miyado.shogisupplement.importing.KifFileReader

import dev.miyado.shogisupplement.ui.text.LocalizedStrings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import dev.miyado.shogisupplement.navigation.NavigationEvent
import dev.miyado.shogisupplement.navigation.NavigationMachine

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.miyado.shogisupplement.ShogiApp
import dev.miyado.shogisupplement.board.PieceType
import dev.miyado.shogisupplement.board.ShogiSquare
import dev.miyado.shogisupplement.crash.RecoveryDiagnostic
import dev.miyado.shogisupplement.crash.SanitizedRecoveryException
import dev.miyado.shogisupplement.crash.SentryCrashReporter
import dev.miyado.shogisupplement.crash.sanitizeRecoveryDiagnostic
import dev.miyado.shogisupplement.db.AppDatabase
import dev.miyado.shogisupplement.db.DrillRepository
import dev.miyado.shogisupplement.db.GameRecord
import dev.miyado.shogisupplement.db.GameRepository
import dev.miyado.shogisupplement.db.RatingSettings
import dev.miyado.shogisupplement.db.SettingsRepository
import dev.miyado.shogisupplement.db.SavedGameFilter
import dev.miyado.shogisupplement.engine.Engine
import dev.miyado.shogisupplement.engine.PvInfo
import dev.miyado.shogisupplement.engine.UsiEngineProcess
import dev.miyado.shogisupplement.db.saveRatingSettingsBundle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import dev.miyado.shogisupplement.kifu.GameImportFlow
import dev.miyado.shogisupplement.kifu.KifImportController
import dev.miyado.shogisupplement.ui.drillrecord.DrillRecordDetailViewModel
import dev.miyado.shogisupplement.ui.report.toScreenState
import dev.miyado.shogisupplement.kifu.KifImportRequest
import dev.miyado.shogisupplement.pipeline.InProgressAnalysisRegistry
import dev.miyado.shogisupplement.pipeline.ProgressiveReportState
import dev.miyado.shogisupplement.service.AnalysisService
import dev.miyado.shogisupplement.service.AnalysisServiceBus
import dev.miyado.shogisupplement.service.AnalysisServiceBus.ServiceEvent
import dev.miyado.shogisupplement.ui.common.AppSettingsController
import dev.miyado.shogisupplement.ui.common.PvExtState
import dev.miyado.shogisupplement.ui.home.HomeViewModel
import dev.miyado.shogisupplement.ui.report.ReportViewModel
import dev.miyado.shogisupplement.ui.strength.StrengthDetailViewModel
import dev.miyado.shogisupplement.ui.report.StudyOrigin
import dev.miyado.shogisupplement.ui.report.StudyState
import dev.miyado.shogisupplement.upload.DeleteGameOutcome
import dev.miyado.shogisupplement.upload.GameDeleter
import dev.miyado.shogisupplement.upload.resultMessage
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.UUID
import kotlinx.coroutines.withContext

/** [MainUiState]とAndroid固有の解析配線を管理するトップレベルViewModel。 */
class MainViewModel(application: Application) : AndroidViewModel(application) {

    data class ManualKifRequest(val text: String, val fileName: String)

    private val gameRepository = AppDatabase.gameRepository(application)
    val gameListQueries get() = checkNotNull(gameRepository.gameListQueries)
    private val drillRepository = AppDatabase.drillRepository(application)
    private val settingsRepository = AppDatabase.settingsRepository(application)
    private val app get() = getApplication<ShogiApp>()

    private val _state = MutableStateFlow<MainUiState>(MainUiState.Loading)
    val state: StateFlow<MainUiState> = _state

    /** 解析画面を離れた後も確認できる、未確認の解析失敗。 */
    private val _analysisError = MutableStateFlow<String?>(null)
    val analysisError: StateFlow<String?> = _analysisError

    private val _manualKifRequest = MutableStateFlow<ManualKifRequest?>(null)
    val manualKifRequest: StateFlow<ManualKifRequest?> = _manualKifRequest

    fun enqueueManualKif(text: String, fileName: String = "manual.kif") {
        _manualKifRequest.value = ManualKifRequest(text, fileName)
    }

    fun consumeManualKifRequest() {
        _manualKifRequest.value = null
    }

    fun clearAnalysisError() {
        _analysisError.value = null
    }

    private val crashReporter = SentryCrashReporter()
    private var homeLoadJob: Job? = null
    private var statisticsRefreshJob: Job? = null

    private fun reportDiagnostic(diagnostic: RecoveryDiagnostic) {
        crashReporter.captureException(SanitizedRecoveryException(diagnostic), diagnostic.toExtras())
    }

    private val appSettings = AppSettingsController(settingsRepository, viewModelScope, onDiagnostic = ::reportDiagnostic)

    /** テーマモード（'system' / 'light' / 'dark'）。 */
    val themeMode: StateFlow<String> = appSettings.themeMode

    /** 盤と駒の表示スタイル（'normal' / 'simple'）。 */
    val boardStyle: StateFlow<String> = appSettings.boardStyle

    /** 形勢の表示単位（'cp' = 評価値 / 'wp' = 勝率）。 */
    val evalDisplay: StateFlow<String> = appSettings.evalDisplay

    val skipSideConfirm: StateFlow<Boolean> = appSettings.skipSideConfirm

    /** ホーム画面（games一覧・推定棋力カード・今日の1問）のロードを担う協力オブジェクト。 */
    private val homeViewModel: HomeViewModel by lazy {
        HomeViewModel(
            statisticsOwner = { app.uploadOrchestrator.statisticsOwner },
            gameRepository = gameRepository,
            drillRepository = drillRepository,
            settingsRepository = settingsRepository,
            onDiagnostic = ::reportDiagnostic,
        )
    }

    /** 棋力統計画面のロードを担う協力オブジェクト。 */
    private val strengthDetailViewModel: StrengthDetailViewModel by lazy {
        StrengthDetailViewModel(gameRepository, settingsRepository, statisticsOwner = { app.uploadOrchestrator.statisticsOwner })
    }

    /** 学習の記録の詳細画面のロードを担う協力オブジェクト。 */
    private val drillRecordDetailViewModel: DrillRecordDetailViewModel by lazy {
        DrillRecordDetailViewModel(drillRepository = drillRepository)
    }

    /** レポート表示状態・読み筋延長・検討モードを担う協力オブジェクト。 */
    private val reportViewModel: ReportViewModel by lazy {
        ReportViewModel(
            scope = viewModelScope,
            repository = gameRepository,
            engineFactory = ::createEngine,
            evalDisplayProvider = { appSettings.evalDisplay.value },
        )
    }

    /** 読み筋オンデマンド延長の状態 Map（blunderId → PvExtState）。ReportViewModel へ委譲。 */
    val pvExtState: StateFlow<Map<Long, PvExtState>> get() = reportViewModel.pvExtState

    /** レポート画面の検討モード状態（null = 検討していない）。ReportViewModel へ委譲。 */
    val studyState: StateFlow<StudyState?> get() = reportViewModel.studyState

    var rootNavigation by androidx.compose.runtime.mutableStateOf(dev.miyado.shogisupplement.navigation.RootNavigation())
        private set

    init {
        loadHome()
        // ServiceBus からの完了イベントを監視
        viewModelScope.launch {
            AnalysisServiceBus.events.collect { event ->
                val requestId = when (event) {
                    is ServiceEvent.Completed -> event.requestId
                    is ServiceEvent.Failed -> event.requestId
                    is ServiceEvent.PositionResult -> event.requestId
                }
                val watching = _state.value as? MainUiState.AnalyzingReport
                if (watching != null && !NavigationMachine.acceptsAnalysisEvent(watching.destination, watching.requestId, requestId)) {
                    return@collect
                }
                when (event) {
                    is ServiceEvent.Completed -> onAnalysisCompleted(event.gameId, event.alreadyExisted)
                    is ServiceEvent.Failed -> onAnalysisFailed(event.message, event.requestId)
                    is ServiceEvent.PositionResult -> onPositionResult(event.ply, event.pvs)
                }
            }
        }
        // 認証状態の変化を監視（ホーム画面の isLoggedIn を更新）
        viewModelScope.launch {
            app.authRepository.currentUser.collect { user ->
                rootNavigation = rootNavigation.consumeCompletion()
                val s = _state.value
                if (s is MainUiState.Home) {
                    _state.value = s.copy(isLoggedIn = user != null, strengthCard = null)
                    loadHome(backgroundRefresh = true)
                } else if (s is MainUiState.StrengthDetail || s is MainUiState.OpeningRecord) {
                    loadHome(forceHome = true)
                }
            }
        }
        // 解析中セッションの一覧を監視し、ホーム表示中なら進捗をそのまま反映する
        // （書き手はAnalysisService。本ViewModelは読み手専属——バック操作でHomeへ戻っても
        // セッション自体はAnalysisServiceが生存期間を管理しているため失われない）。
        viewModelScope.launch {
            InProgressAnalysisRegistry.shared.sessions.collect { sessions ->
                val s = _state.value
                if (s is MainUiState.Home) {
                    _state.value = s.copy(analyzingSessions = sessions.values.toList())
                }
            }
        }
    }

    fun openCompletedReport() {
        val gameId = rootNavigation.completedGameId ?: return
        rootNavigation = rootNavigation.consumeCompletion()
        showReport(gameId)
    }

    fun selectRoot(tab: dev.miyado.shogisupplement.navigation.RootTab) {
        rootNavigation = rootNavigation.select(tab)
        when (tab) {
            dev.miyado.shogisupplement.navigation.RootTab.HOME -> loadHome(forceHome = true)
            dev.miyado.shogisupplement.navigation.RootTab.GAMES -> openGameList()
            dev.miyado.shogisupplement.navigation.RootTab.REPERTOIRE -> _state.value = MainUiState.Repertoire
        }
    }

    fun loadHome(backgroundRefresh: Boolean = false, forceHome: Boolean = false) {
        if (!backgroundRefresh && !forceHome && _state.value.destination != dev.miyado.shogisupplement.navigation.AppDestination.HOME) {
            val target = rootNavigation.back(_state.value.destination)
            if (target == dev.miyado.shogisupplement.navigation.AppDestination.GAME_LIST) { openGameList(); return }
            if (target == dev.miyado.shogisupplement.navigation.AppDestination.REPERTOIRE) { _state.value = MainUiState.Repertoire; return }
            rootNavigation = rootNavigation.select(dev.miyado.shogisupplement.navigation.RootTab.HOME)
        }
        val originState = _state.value
        val originTab = rootNavigation.selected
        val expectedVisit = if (backgroundRefresh) {
            (_state.value as? MainUiState.Home)?.visitId ?: return
        } else null
        homeLoadJob?.cancel()
        homeLoadJob = viewModelScope.launch {
            try {
                val owner = app.uploadOrchestrator.statisticsOwner
                val isLoggedIn = owner != null
                val result = homeViewModel.loadHomeData()
                if (owner != app.uploadOrchestrator.statisticsOwner || _state.value !== originState || rootNavigation.selected != originTab) return@launch
                if (backgroundRefresh && (_state.value as? MainUiState.Home)?.visitId !== expectedVisit) return@launch
                _state.value = MainUiState.Home(
                    result.games,
                    isLoggedIn = isLoggedIn,
                    strengthCard = result.strengthCard,
                    todaysDrillHint = result.todaysDrillHint,
                    drillRecordCard = result.drillRecordCard,
                    // ここで同期スナップショットを取る（init の sessions.collect は「変化」でしか
                    // 発火しないため、既に進行中のセッションがある状態でHomeへ戻ったときに
                    // 次の局面到着まで一覧が空のままになるのを防ぐ）。
                    analyzingSessions = InProgressAnalysisRegistry.shared.sessions.value.values.toList(),
                    visitId = expectedVisit ?: Any(),
                )
                refreshStatistics()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                reportDiagnostic(sanitizeRecoveryDiagnostic("android.loadHome", e))
            }
        }
    }

    /** ドリル画面に遷移する。 */
    fun startDrill(mode: DrillMode = DrillMode.NORMAL) {
        navigateTo(MainUiState.Drill(mode))
    }

    /** アカウント画面に遷移する。 */
    fun openAccount() {
        navigateTo(MainUiState.Account)
    }

    /** OSSライセンス一覧画面に遷移する。 */
    fun openLicenses() {
        navigateTo(MainUiState.Licenses)
    }

    val repertoireRepository by lazy { AppDatabase.repertoireRepository(app) }
    val repertoireOwner get() = app.authRepository.currentUser
    val repertoireSync by lazy {
        dev.miyado.shogisupplement.repertoire.RepertoireSync(repertoireRepository, app.repertoireRemote) {
            app.authRepository.currentUser.value?.id
        }
    }
    suspend fun refreshPositionLabels() {
        if (app.authRepository.currentUser.value == null) return
        try { repertoireSync.synchronize() }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { return }
        val current = _state.value as? MainUiState.GameList ?: return
        _state.value = current.copy(dataRevision = current.dataRevision + 1)
    }

    fun openRepertoire() = selectRoot(dev.miyado.shogisupplement.navigation.RootTab.REPERTOIRE)
    suspend fun createRepertoireEngine(): dev.miyado.shogisupplement.engine.StudyEngine =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            dev.miyado.shogisupplement.engine.BlockingStudyEngine(createEngine(), kotlinx.coroutines.Dispatchers.IO)
        }

    /** 設定画面に遷移する。 */
    fun openSettings() {
        navigateTo(MainUiState.Settings)
    }

    /** 共通状態機械が許可した遷移だけをAndroidの表示状態へ反映する。 */
    private fun navigateTo(target: MainUiState) {
        val current = _state.value.destination
        val destination = target.destination
        val event = if (NavigationMachine.resolve(current, NavigationEvent.Back) == destination) {
            NavigationEvent.Back
        } else {
            NavigationEvent.Open(destination)
        }
        if (NavigationMachine.resolve(current, event) == destination) {
            _state.value = target
        }
    }

    /**
     * 棋力統計画面に遷移する（ホーム画面の推定棋力カードタップ）。
     * ロード結果が null（解析済み対局が無い）の場合は何もしない
     * （カード自体がその場合は表示されないため、通常到達しない）。
     */
    val statisticsUpload get() = app.uploadOrchestrator

    fun refreshStatistics() {
        statisticsRefreshJob?.cancel()
        statisticsRefreshJob = viewModelScope.launch {
            try {
                val owner = app.uploadOrchestrator.statisticsOwner
                val synced = withContext(Dispatchers.IO) { app.uploadOrchestrator.syncStatistics() }
                if (!synced || owner == null || owner != app.uploadOrchestrator.statisticsOwner) return@launch
                val before = _state.value
                val updated = when (before) {
                    is MainUiState.Home -> before.copy(strengthCard = homeViewModel.loadHomeData().strengthCard)
                    is MainUiState.StrengthDetail, is MainUiState.OpeningRecord -> {
                        val data = strengthDetailViewModel.loadStrengthDetail()
                        // 読み込み中に棋力統計と戦型別の成績を行き来しても、いま開いている側へ反映する。
                        val current = _state.value
                        if (owner != app.uploadOrchestrator.statisticsOwner) return@launch
                        if (data != null) {
                            _state.value = current.withStrengthDetail(data)
                        } else if (current is MainUiState.StrengthDetail || current is MainUiState.OpeningRecord) {
                            loadHome()
                        }
                        return@launch
                    }
                    else -> return@launch
                }
                if (_state.value === before && owner == app.uploadOrchestrator.statisticsOwner) _state.value = updated
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                reportDiagnostic(sanitizeRecoveryDiagnostic("android.refreshStatistics", e))
            }
        }
    }

    fun openStrengthDetail() {
        val origin = _state.value
        viewModelScope.launch {
            val data = strengthDetailViewModel.loadStrengthDetail() ?: return@launch
            if (_state.value !== origin) return@launch
            navigateTo(MainUiState.StrengthDetail(data))
            refreshStatistics()
        }
    }

    fun openOpeningRecord() {
        val current = _state.value as? MainUiState.StrengthDetail ?: return
        navigateTo(MainUiState.OpeningRecord(current.data))
    }

    fun closeOpeningRecord() {
        val current = _state.value as? MainUiState.OpeningRecord ?: return
        navigateTo(MainUiState.StrengthDetail(current.data))
    }

    /**
     * 学習の記録の詳細画面に遷移する（ホーム画面の学習の記録カードタップ）。
     * ロード結果が null（1問も解いていない）の場合は何もしない
     * （カード自体がその場合は表示されないため、通常到達しない）。
     */
    fun openDrillRecordDetail() {
        val origin = _state.value
        viewModelScope.launch {
            val data = drillRecordDetailViewModel.loadDrillRecordDetail() ?: return@launch
            if (_state.value !== origin) return@launch
            navigateTo(MainUiState.DrillRecordDetail(data))
        }
    }

    /** デバッグ画面に遷移する（BuildConfig.DEBUG のみ呼ばれる）。 */
    fun openDebug() {
        navigateTo(MainUiState.Debug)
    }

    /** 棋譜一覧画面に遷移する。 */
    fun openGameList() {
        rootNavigation = rootNavigation.select(dev.miyado.shogisupplement.navigation.RootTab.GAMES)
        viewModelScope.launch {
            reloadGameList()
        }
    }

    private suspend fun reloadGameList() {
        val originState = _state.value
        val isLoggedIn = app.authRepository.currentUser.value != null
        val pendingCount = if (isLoggedIn) {
            withContext(Dispatchers.IO) { gameRepository.gameListQueries!!.pendingUploadCount() }
        } else 0
        val savedFilters = withContext(Dispatchers.IO) { settingsRepository.getSavedGameFilters() }
        if (_state.value !== originState || rootNavigation.selected != dev.miyado.shogisupplement.navigation.RootTab.GAMES) return
        _state.value = MainUiState.GameList(
            dataRevision = ((originState as? MainUiState.GameList)?.dataRevision ?: 0) + 1,
            pendingUploadCount = pendingCount,
            savedFilters = savedFilters,
        )
    }

    fun saveGameFilter(filter: SavedGameFilter) {
        settingsRepository.saveGameFilter(filter)
        val current = _state.value as? MainUiState.GameList ?: return
        _state.value = current.copy(savedFilters = settingsRepository.getSavedGameFilters())
    }

    fun deleteGameFilter(name: String) {
        settingsRepository.deleteGameFilter(name)
        val current = _state.value as? MainUiState.GameList ?: return
        _state.value = current.copy(savedFilters = settingsRepository.getSavedGameFilters())
    }

    /**
     * 棋譜1局を削除する。棋譜一覧から呼ばれたときは一覧を再読込し、それ以外（レポート画面）はホームへ戻る。
     * 再読込は完了を待ってから返す（投げっぱなしだと連続呼び出し時に完了順が入れ替わり、
     * 削除済みの棋譜が一覧に残って見えることがある）。
     */
    fun deleteGame(
        game: GameRecord,
        deleteServer: Boolean,
        onResult: (DeleteGameOutcome) -> Unit,
    ) {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                GameDeleter(gameRepository, app.uploadOrchestrator).delete(game, deleteServer)
            }
            if (outcome == DeleteGameOutcome.Success) {
                if (_state.value is MainUiState.GameList) reloadGameList() else loadHome()
            }
            onResult(outcome)
        }
    }

    fun updatePlayers(gameId: Long, senteName: String?, goteName: String?) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { gameRepository.updateGamePlayers(gameId, senteName, goteName) }
            val current = _state.value as? MainUiState.ShowReport ?: return@launch
            if (current.report.game.id != gameId) return@launch
            val renamed = current.report.game.copy(senteName = senteName, goteName = goteName)
            _state.value = current.copy(report = current.report.copy(game = renamed))
        }
    }

    /** 棋譜一覧画面から未アップロード局を一括アップロードする。 */
    fun uploadFromGameList() {
        val s = _state.value as? MainUiState.GameList ?: return
        if (s.isUploading) return
        _state.value = s.copy(isUploading = true, uploadResult = null)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { app.uploadOrchestrator.uploadAll() }
            val pendingCount = withContext(Dispatchers.IO) { gameRepository.gameListQueries!!.pendingUploadCount() }
            val cur = _state.value as? MainUiState.GameList ?: return@launch
            _state.value = cur.copy(
                dataRevision = cur.dataRevision + 1,
                pendingUploadCount = pendingCount,
                isUploading = false,
                uploadResult = result.resultMessage(),
            )
        }
    }

    /** KIFを受け取ってから保存を依頼するまでの手順。 */
    val kifImport = KifImportController(
        settingsRepository = settingsRepository,
        scope = viewModelScope,
        dateTimeLabel = { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date()) },
        onImport = { request -> importConfirmedKif(request) },
    )

    /**
     * 選ばれたURIのKIFを読む。表示名と本文を1回の読み取りで返す
     * （読み込み・文字コードの判定に失敗した本文はnull）。
     */
    suspend fun readKifFromUri(uri: Uri): Pair<String, String?> = withContext(Dispatchers.IO) {
        resolveKifFileName(uri) to runCatching { readKifContentFromUri(uri) }.getOrNull()
    }

    /** KIFを取り込み、新規なら解析を即開始する（単発の取り込みは「即解析」体験を保つ）。 */
    private suspend fun importConfirmedKif(request: KifImportRequest) {
        val next = withContext(Dispatchers.IO) {
            GameImportFlow(gameRepository).import(
                kifContent = request.kifText,
                fileName = request.fileName,
                userSide = request.userSide,
                ratingService = request.ratingService,
                ratingRaw = request.ratingRaw,
                ratingRule = request.ratingRule,
                ratingDeclaredAt = request.ratingDeclaredAt,
            )
        }
        when (next) {
            is GameImportFlow.Next.Analyze -> analyzeStoredGame(next.game)
            is GameImportFlow.Next.OpenReport -> showReport(next.gameId)
            is GameImportFlow.Next.Failed -> _state.value = MainUiState.Error(next.message.ifEmpty { LocalizedStrings.UNKNOWN_ERROR() })
        }
    }

    fun analyzeStoredGame(game: GameRecord, forceReanalysis: Boolean = false) {
        if (game.kifText == null) return
        val requestId = UUID.randomUUID().toString()
        _state.value = MainUiState.AnalyzingReport(
            titleHint = game.fileName,
            moves = game.movesUsi,
            userSide = game.userSide,
            progressive = ProgressiveReportState.initial(game.movesUsi),
            requestId = requestId,
        )
        val ctx = getApplication<Application>()
        val intent = Intent(ctx, AnalysisService::class.java).apply {
            putExtra(AnalysisService.EXTRA_GAME_ID, game.id)
            putExtra(AnalysisService.EXTRA_FORCE_REANALYSIS, forceReanalysis)
            putExtra(
                AnalysisService.EXTRA_REQUEST_ID,
                requestId,
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ctx.startForegroundService(intent)
        } else {
            ctx.startService(intent)
        }
    }

    /** @param justCompleted trueなら解析完了バナーを一度だけ表示する。 */
    fun showReport(
        gameId: Long,
        justCompleted: Boolean = false,
        expectedRequestId: String? = null,
        initialPlyIndex: Int = 0,
        returnToRepertoire: Boolean = false,
    ) {
        viewModelScope.launch {
            val report = reportViewModel.loadReport(gameId).toScreenState()
            if (expectedRequestId != null) {
                val current = _state.value
                if (!NavigationMachine.acceptsAnalysisEvent(current.destination,
                        (current as? MainUiState.AnalyzingReport)?.requestId, expectedRequestId)) return@launch
            }
            _state.value = if (report != null) {
                MainUiState.ShowReport(
                    report = report,
                    evalDisplay = appSettings.evalDisplay.value,
                    justCompleted = justCompleted,
                    initialPlyIndex = initialPlyIndex,
                    returnToRepertoire = returnToRepertoire,
                )
            } else {
                MainUiState.Error(LocalizedStrings.gameNotFound(gameId))
            }
        }
    }

    suspend fun loadAllGamesForRepertoire(): List<GameRecord> =
        withContext(Dispatchers.IO) { gameRepository.getAllGames().map { it.forRepertoire() } }

    /** 未アップロードの全ゲームをアップロードする。 */
    fun uploadAll() {
        val s = _state.value
        if (s !is MainUiState.Home) return
        _state.value = s.copy(isUploading = true)
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                app.uploadOrchestrator.uploadAll()
            }
            loadHome()
        }
    }

    private fun readKifContentFromUri(uri: Uri): String =
        KifFileReader.read(getApplication<Application>().contentResolver, uri)

    /** content URIでは末尾パスが表示名とは限らないため、Providerの表示名を優先する。 */
    private fun resolveKifFileName(uri: Uri): String {
        if (uri.scheme == "file") return uri.lastPathSegment ?: "unknown.kif"
        val displayName = runCatching {
            getApplication<Application>().contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
                } else {
                    null
                }
            }
        }.getOrNull()
        return displayName ?: uri.lastPathSegment ?: "unknown.kif"
    }

    fun saveSkipSideConfirm(skip: Boolean) = appSettings.saveSkipSideConfirm(skip)

    /** 保存済みレートを取得する（ダイアログのデフォルト値として使用）。 */
    fun getSavedRating(): Int = settingsRepository.getRating()

    /** 保存済みレート・サービス・raw値を取得する。 */
    fun getSavedRatingFull(): Triple<Int, String, Int> = settingsRepository.getRatingFull()

    /** 保存済みのレート設定を取得する（棋力設定ダイアログのデフォルト値として使用）。 */
    fun getSavedRatingSettings(): RatingSettings = settingsRepository.getRatingSettings()

    /** 保存済みのサービスアカウント名を返す（未設定なら null）。旧API（後方互換）。 */
    fun getSavedServiceAccountName(): String? = settingsRepository.getServiceAccountName()

    /** 全サービスのアカウント名を取得する（棋力設定ダイアログ用）。 */
    fun getAllServiceAccounts(): Map<String, String> = settingsRepository.getAllServiceAccounts()

    /** 申告情報は強さ判定には含めず、記録と較正にのみ保存する。 */
    fun saveRatingSettings(
        service: String?,
        ratingRaw: Int?,
        ratingRule: String?,
        serviceAccounts: Map<String, String>,
        serviceRanks: Map<String, Map<String, Int>> = emptyMap(),
    ) = settingsRepository.saveRatingSettingsBundle(service, ratingRaw, ratingRule, serviceAccounts, serviceRanks)

    /** 最後に選んだ user_side を取得する。 */
    fun getSavedUserSide(): String? = settingsRepository.getLastUserSide()

    /** 全サービスのルール別棋力を取得する（棋力設定ダイアログ用）。 */
    fun getAllServiceRanks(): Map<String, Map<String, Int>> = settingsRepository.getAllServiceRanks()

    /** @param themeMode 'system' / 'light' / 'dark' */
    fun saveThemeMode(themeMode: String) = appSettings.saveThemeMode(themeMode)

    /** @param style 'normal'（新版）/ 'simple'（現行） */
    fun saveBoardStyle(style: String) = appSettings.saveBoardStyle(style)

    /** @param mode 'cp'（評価値）/ 'wp'（勝率） */
    fun saveEvalDisplay(mode: String) = appSettings.saveEvalDisplay(mode)

    /** 完了との競合でセッションが消えていれば、画面遷移しない。 */
    fun resumeAnalyzing(id: String) {
        val session = InProgressAnalysisRegistry.shared.snapshot(id) ?: return
        _state.value = MainUiState.AnalyzingReport(
            titleHint = session.fileName,
            moves = session.progressive.moves,
            userSide = session.userSide,
            progressive = session.progressive,
            requestId = session.requestId,
        )
    }

    private fun onAnalysisCompleted(gameId: Long, alreadyExisted: Boolean) {
        if (!alreadyExisted) rootNavigation = rootNavigation.completed(gameId, _state.value is MainUiState.AnalyzingReport)
        // 解析中レポート画面を実際に見ているときだけレポートへ遷移する。
        // ホーム等の他画面にいる間に裏で完了しても、その画面から強制的に連れ去らない
        // （画面はレジストリの購読者に過ぎず、遷移は「見ている」ときの一度きりの体験でよい）。
        val wasWatching = _state.value is MainUiState.AnalyzingReport
        if (wasWatching) {
            // alreadyExisted=true は重複KIFの再取込（実際には何も解析していない）ため、
            // 解析完了バナーは出さない。
            showReport(gameId, justCompleted = !alreadyExisted,
                expectedRequestId = (_state.value as MainUiState.AnalyzingReport).requestId)
        } else if (_state.value is MainUiState.Home) {
            loadHome(backgroundRefresh = true)
        }
    }

    private fun onAnalysisFailed(message: String, requestId: String?) {
        val wasWatching = _state.value is MainUiState.AnalyzingReport
        if (wasWatching) {
            viewModelScope.launch {
                val games = withContext(Dispatchers.IO) {
                    gameRepository.getAllGames()
                }
                val current = _state.value
                if (!NavigationMachine.acceptsAnalysisEvent(current.destination,
                        (current as? MainUiState.AnalyzingReport)?.requestId, requestId)) return@launch
                _state.value = MainUiState.Error(message, games)
            }
        } else {
            // システム通知を使わないため、解析画面以外にいる場合も
            // 画面状態とは独立して保持し、アプリ内ダイアログで知らせる。
            _analysisError.value = message
            if (_state.value is MainUiState.Home) {
                loadHome(backgroundRefresh = true)
            }
        }
    }

    private fun onPositionResult(ply: Int, pvs: List<PvInfo>) {
        val s = _state.value
        if (s is MainUiState.AnalyzingReport) {
            _state.value = s.copy(progressive = s.progressive.withPosition(ply, pvs))
        }
    }

    /**
     * 読み筋のオンデマンド延長。ロジック本体は ReportViewModel が持つ。
     * ここでは延長成功時に現在表示中の MainUiState.ShowReport.reports を更新する
     * （レポート表示状態は MainUiState 側にあるため、その反映だけがこの層の責務）。
     */
    fun extendBestPv(blunderId: Long, sfenAtLineEnd: String, currentPvStr: String?) {
        reportViewModel.extendBestPv(blunderId, sfenAtLineEnd, currentPvStr) { id, newPv ->
            val s = _state.value
            if (s is MainUiState.ShowReport) {
                _state.value = s.copy(
                    report = s.report.copy(
                        reports = s.report.reports.map { r -> if (r.id == id) r.copy(bestPv = newPv) else r },
                    ),
                )
            }
        }
    }

    // ═══ 検討モード: ReportViewModel（内部の StudyController）へ委譲 ══════════════

    fun startStudy(
        baseSfen: String,
        flip: Boolean,
        originIsBestPv: Boolean,
        originPlyIndex: Int,
        originSelectedIdx: Int?,
        originAbsolutePly: Int,
        origin: StudyOrigin,
        tappedSquare: ShogiSquare? = null,
        tappedHandPieceType: PieceType? = null,
    ) = reportViewModel.startStudy(
        baseSfen, flip, originIsBestPv, originPlyIndex, originSelectedIdx, originAbsolutePly, origin,
        tappedSquare, tappedHandPieceType,
    )

    fun onStudySquareTapped(sq: ShogiSquare) = reportViewModel.onStudySquareTapped(sq)
    fun onStudyHandPieceTapped(pieceType: PieceType) = reportViewModel.onStudyHandPieceTapped(pieceType)
    fun onStudyPromoteDecision(promote: Boolean) = reportViewModel.onStudyPromoteDecision(promote)
    fun studyStepBack() = reportViewModel.studyStepBack()
    fun studyResetToStart() = reportViewModel.studyResetToStart()
    fun endStudy() = reportViewModel.endStudy()
    fun saveStudy(onResult: (Boolean) -> Unit) = reportViewModel.saveStudy(onResult)
    fun savedKifForExport(gameId: Long): String? = reportViewModel.savedKifForExport(gameId)
    fun hasUnsavedStudy(): Boolean = reportViewModel.hasUnsavedStudy()
    fun deleteStudyBranch(baseSfen: String, moves: List<String>, nodeId: Long? = null): Boolean = reportViewModel.deleteStudyBranch(baseSfen, moves, nodeId)

    fun onStudyChipTapped(depth: Int) = reportViewModel.onStudyChipTapped(depth)
    fun onStudyBranchChipTapped(depth: Int) = reportViewModel.onStudyBranchChipTapped(depth)
    fun onStudyBranchPopupDismiss() = reportViewModel.onStudyBranchPopupDismiss()
    fun onStudyBranchOptionSelected(depth: Int, nodeId: Long) = reportViewModel.onStudyBranchOptionSelected(depth, nodeId)
    fun onStudyAnalyze() = reportViewModel.onStudyAnalyze()
    fun onStudyAutoAnalyze() = reportViewModel.onStudyAutoAnalyze()
    fun onStudyCandidateSelected(moveUsi: String) = reportViewModel.onStudyCandidateSelected(moveUsi)

    override fun onCleared() {
        super.onCleared()
        // リーク厳禁: ViewModel破棄時に検討エンジンが生きていればquitする（ReportViewModel委譲）。
        reportViewModel.dispose()
    }

    /** ReportViewModel/StudyController に注入するエンジン生成関数（Android実装）。 */
    private fun createEngine(): Engine {
        val appInfo = getApplication<Application>().applicationInfo
        val evalDir = File(getApplication<Application>().filesDir, "eval")
        return UsiEngineProcess.create(appInfo, evalDir)
    }
}
