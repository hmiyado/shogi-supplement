package dev.miyado.shogisupplement.ui

import dev.miyado.shogisupplement.engine.KuroganeGameAnalyzer
import dev.miyado.shogisupplement.engine.storedAnalysisVersion
import dev.miyado.shogisupplement.engine.AnalysisVersion
import dev.miyado.shogisupplement.engine.displayMessage

import dev.miyado.shogisupplement.ui.text.LocalizedStrings

import dev.miyado.shogisupplement.navigation.AppDestination
import dev.miyado.shogisupplement.navigation.NavigationMachine
import dev.miyado.shogisupplement.navigation.NavigationCompletionGuard
import dev.miyado.shogisupplement.db.GameAnalysisStatus

import dev.miyado.shogisupplement.analytics.AnalyticsChoiceSource
import dev.miyado.shogisupplement.analytics.AnalyticsEvent
import dev.miyado.shogisupplement.analytics.AnalyticsManager
import dev.miyado.shogisupplement.analytics.AnalyticsStorage
import dev.miyado.shogisupplement.analytics.AnalyticsTracker
import dev.miyado.shogisupplement.analytics.NoopAnalyticsTracker
import dev.miyado.shogisupplement.auth.AuthRepository
import dev.miyado.shogisupplement.board.PieceType
import dev.miyado.shogisupplement.board.ShogiSquare
import dev.miyado.shogisupplement.db.DrillRepository
import dev.miyado.shogisupplement.db.GameRecord
import dev.miyado.shogisupplement.db.GameRepository
import dev.miyado.shogisupplement.gameshare.GameShareService
import dev.miyado.shogisupplement.gameshare.RemoteGameShareService
import dev.miyado.shogisupplement.db.RatingSettings
import dev.miyado.shogisupplement.crash.NoopCrashReporter
import dev.miyado.shogisupplement.crash.RecoveryDiagnostic
import dev.miyado.shogisupplement.crash.sanitizeRecoveryDiagnostic
import dev.miyado.shogisupplement.db.SettingsRepository
import dev.miyado.shogisupplement.download.GameImportOutcome
import dev.miyado.shogisupplement.download.ReconstructedGame
import dev.miyado.shogisupplement.engine.AnalysisOrchestrator
import dev.miyado.shogisupplement.engine.AnalysisSession
import dev.miyado.shogisupplement.engine.AnalysisSessionCoordinator
import dev.miyado.shogisupplement.engine.AnalysisEngineRoute
import dev.miyado.shogisupplement.engine.AnalysisRunner
import dev.miyado.shogisupplement.engine.AuthRetryingAnalyzer
import dev.miyado.shogisupplement.engine.Engine
import dev.miyado.shogisupplement.engine.GameAnalyzer
import dev.miyado.shogisupplement.engine.IosCoefficients
import dev.miyado.shogisupplement.engine.IosEngineHost
import dev.miyado.shogisupplement.engine.IsolatedEngine
import dev.miyado.shogisupplement.engine.FailoverAnalyzer
import dev.miyado.shogisupplement.engine.FailoverEngine
import dev.miyado.shogisupplement.engine.RemoteAnalysisRunner
import dev.miyado.shogisupplement.engine.RemoteAnalysisException
import dev.miyado.shogisupplement.engine.WasmAnalysisRunner
import dev.miyado.shogisupplement.engine.WasmStudyBridge
import dev.miyado.shogisupplement.engine.WasmStudyEngine
import dev.miyado.shogisupplement.engine.PvInfo
import dev.miyado.shogisupplement.engine.selectAnalysisEngineRoute
import dev.miyado.shogisupplement.engine.shouldResumeAnalysisAfterForeground
import dev.miyado.shogisupplement.kifu.KifParser
import dev.miyado.shogisupplement.db.saveRatingSettingsBundle
import dev.miyado.shogisupplement.kifu.GameImportFlow
import dev.miyado.shogisupplement.kifu.KifImportController
import dev.miyado.shogisupplement.kifu.KifImportRequest
import dev.miyado.shogisupplement.kifu.GameImporter
import dev.miyado.shogisupplement.pipeline.InProgressAnalysisRegistry
import dev.miyado.shogisupplement.pipeline.ProgressiveReportState
import dev.miyado.shogisupplement.policy.ForceUpdateJudge
import dev.miyado.shogisupplement.policy.ForceUpdatePolicyChecker
import dev.miyado.shogisupplement.ui.common.AppSettingsController
import dev.miyado.shogisupplement.ui.common.PvExtState
import dev.miyado.shogisupplement.ui.common.defaultIoDispatcher
import dev.miyado.shogisupplement.ui.home.HomeViewModel
import dev.miyado.shogisupplement.ui.report.ReportViewModel
import dev.miyado.shogisupplement.ui.report.StudyAnalysisAvailability
import dev.miyado.shogisupplement.ui.report.StudyOrigin
import dev.miyado.shogisupplement.ui.report.StudyState
import dev.miyado.shogisupplement.upload.AnalysisBackup
import dev.miyado.shogisupplement.upload.DeleteGameOutcome
import dev.miyado.shogisupplement.upload.GameDeleter
import dev.miyado.shogisupplement.upload.UploadOrchestrator
import dev.miyado.shogisupplement.util.currentEpochSeconds
import dev.miyado.shogisupplement.util.sha256Hex
import dev.miyado.shogisupplement.announcement.AnnouncementApi
import dev.miyado.shogisupplement.announcement.Announcements
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.isActive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.time.Instant
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSUUID
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIPasteboard

/**
 * iOSはプロセス内エンジンを一度しか起動できないため、`quit()`をno-opにしたラッパーで
 * ドリル・取込・検討・読み筋延長の常駐エンジンを共有する。
 * バックグラウンド遷移でストリームが失われてもサーバー解析はmoves_hashで冪等に完走するため、
 * [PendingAnalysisStore]の申告情報から再実行して復旧する。
 */
class IosMainController(
    private val gameRepository: GameRepository,
    private val drillRepository: DrillRepository,
    private val settingsRepository: SettingsRepository,
    /** null = Supabase未設定ビルド（自動アップロードなし）。 */
    private val uploadOrchestrator: UploadOrchestrator? = null,
    /** null = Supabase未設定ビルド（サーバー解析なし・匿名サインイン保証もしない）。 */
    private val authRepository: AuthRepository? = null,
    /** null = ANALYSIS_BASE_URL未設定（端末解析にフォールバックする。graceful degradation）。 */
    private val analysisBaseUrl: String? = null,
    /**
     * null = Supabase未設定ビルド（強制アップデートチェックをスキップする。
     * 同意オンボーディングと同じgraceful degradation）。
     */
    private val forceUpdatePolicyChecker: ForceUpdatePolicyChecker? = null,
    private val analyticsTracker: AnalyticsTracker = NoopAnalyticsTracker,
    private val analyticsStorage: AnalyticsStorage? = null,
    private val onDiagnostic: (RecoveryDiagnostic) -> Unit = { CrashDiagnosticBridge.report(it) },
) {

    /** 保存後の状態。保存までの手順は [kifImport] が持つ。 */
    sealed class ImportState {
        object Idle : ImportState()

        /**
         * 解析中。手順（moves）はKIF原文パース直後に確定するため解析開始と同時に持ち、
         * [progressive] を解析結果到着のたびに畳み込んでいく。
         */
        data class Analyzing(
            val fileName: String,
            val moves: List<String>,
            val userSide: String?,
            val progressive: ProgressiveReportState,
            val requestId: String? = null,
        ) : ImportState()

        /** 保存または解析の失敗。 */
        data class Error(val message: String) : ImportState()
    }

    private val scope = CoroutineScope(SupervisorJob() + defaultIoDispatcher)
    private val coefTable = IosCoefficients.getInstance()
    private val analysisSessionCoordinator = AnalysisSessionCoordinator(InProgressAnalysisRegistry.shared)

    /**
     * 全局面のストリーム完了前に切れないよう、Cloud Runより長いタイムアウトで使い回す。
     */
    private val analysisHttpClient: HttpClient? = analysisBaseUrl?.let {
        HttpClient(Darwin) {
            install(HttpTimeout) {
                requestTimeoutMillis = SERVER_ANALYSIS_REQUEST_TIMEOUT_MS
                socketTimeoutMillis = SERVER_ANALYSIS_SOCKET_TIMEOUT_MS
            }
        }
    }

    /**
     * 検討パネルにはキャンセル手段がないため、単発局面解析は短いタイムアウトへ分離する。
     */
    private val studyAnalysisHttpClient: HttpClient? = analysisBaseUrl?.let {
        HttpClient(Darwin) {
            install(HttpTimeout) {
                requestTimeoutMillis = STUDY_ANALYSIS_REQUEST_TIMEOUT_MS
                socketTimeoutMillis = STUDY_ANALYSIS_SOCKET_TIMEOUT_MS
            }
        }
    }

    val announcements by lazy {
        val defaults = platform.Foundation.NSUserDefaults.standardUserDefaults
        val key = "dismissedAnnouncements." + DebugBackendStore.namespace.orEmpty()
        Announcements(
            fetch = {
                AnnouncementApi(
                    checkNotNull(analysisBaseUrl), "ios", checkNotNull(analysisHttpClient),
                ).fetch()
            },
            readDismissed = { defaults.stringArrayForKey(key)?.filterIsInstance<String>()?.toSet().orEmpty() },
            saveDismissed = { defaults.setObject(it.toList(), forKey = key) },
        )
    }

    private val gameShareBaseUrl = IosSupabaseConfig.loadGameShareBaseUrl() ?: analysisBaseUrl
    val gameShareService: GameShareService? = if (gameShareBaseUrl != null && authRepository != null) {
        RemoteGameShareService(
            baseUrl = gameShareBaseUrl,
            authRepository = authRepository,
            platform = "ios",
            httpClient = HttpClient(Darwin) {
                install(HttpTimeout) { requestTimeoutMillis = 30_000 }
            },
            appCheckTokenProvider = { if (DebugBackendStore.active == null) AppCheckTokenBridge.getToken() else null },
            sharePageUrl = IosSupabaseConfig.loadGameShareWebUrl(),
        )
    } else {
        null
    }

    /** ホーム画面（games一覧・推定棋力カード・今日の1問）のロードを担う協力オブジェクト。 */
    private val homeViewModel = HomeViewModel(
        statisticsOwner = { uploadOrchestrator?.statisticsOwner },
        gameRepository = gameRepository,
        drillRepository = drillRepository,
        settingsRepository = settingsRepository,
        onDiagnostic = onDiagnostic,
    )

    private val appSettings = AppSettingsController(settingsRepository, scope, onDiagnostic = onDiagnostic)

    private val gameDeleter = GameDeleter(gameRepository, uploadOrchestrator)
    private val accountConsentKey = "pendingAccountConsent." + DebugBackendStore.namespace.orEmpty()
    private val analysisBackup = uploadOrchestrator?.let {
        val defaults = NSUserDefaults.standardUserDefaults
        val key = "pendingAnalysisBackups." + DebugBackendStore.namespace.orEmpty()
        AnalysisBackup(
            it, gameRepository, settingsRepository,
            readPending = { defaults.stringArrayForKey(key)?.filterIsInstance<String>()?.toSet().orEmpty() },
            savePending = { hashes -> defaults.setObject(hashes.toList(), forKey = key) },
        )
    }

    /** 形勢の表示単位（'cp'/'wp'）。 */
    val evalDisplay: StateFlow<String> = appSettings.evalDisplay

    /** レポート表示状態・読み筋延長・検討モードを担う協力オブジェクト（androidApp と同型）。 */
    val reportViewModel: ReportViewModel = ReportViewModel(
        scope = scope,
        repository = gameRepository,
        engineFactory = studyEngineFactory(),
        evalDisplayProvider = { appSettings.evalDisplay.value },
        localEngineLikelyAvailable = studyLocalEngineLikelyAvailable(),
        liveStudy = KuroganeAnalysisBridge.liveStudy(),
    )

    suspend fun createRepertoireEngine(): dev.miyado.shogisupplement.engine.StudyEngine =
        withContext(defaultIoDispatcher) {
            val delegate = dev.miyado.shogisupplement.engine.BlockingStudyEngine(studyEngineFactory()(), defaultIoDispatcher)
            object : dev.miyado.shogisupplement.engine.StudyEngine by delegate {
                override fun quit() {
                    delegate.quit()
                    WasmStudyBridge.releaseHandler?.invoke()
                }
            }
        }

    fun studyAnalysisAvailability(): StudyAnalysisAvailability {
        val userId = authRepository?.currentUser?.value?.id
        val resetAt = userId?.let { NSUserDefaults.standardUserDefaults.doubleForKey(studyQuotaKey(it)) } ?: 0.0
        return StudyAnalysisAvailability(
            local = KuroganeAnalysisBridge.open != null || IosEngineHost.ENGINE_LINKED || WasmStudyBridge.workerReadyProvider?.invoke() == true,
            cloud = !IosEngineHost.ENGINE_LINKED && serverAnalysisAvailable() &&
                resetAt <= currentEpochSeconds(),
        )
    }

    private fun studyQuotaKey(userId: String): String = "studyCloudQuotaReset.$userId"

    @OptIn(kotlin.time.ExperimentalTime::class)
    private fun studyEngineFactory(): () -> Engine {
        if (IosEngineHost.ENGINE_LINKED) return IosEngineHost.studyEngineFactory()

        val auth = authRepository
        val baseUrl = analysisBaseUrl
        val runnerHttpClient = studyAnalysisHttpClient
        if (auth == null || baseUrl == null || runnerHttpClient == null) {
            return { WasmStudyEngine() }
        }
        val runner = RemoteAnalysisRunner(
            baseUrl = baseUrl,
            accessTokenProvider = { checkNotNull(auth.accessToken()) { "アクセストークンが取得できない" } },
            platform = "ios",
            httpClient = runnerHttpClient,
            // 検討では失敗後に画面から再試行できる。自動再送で待機時間を積み増さない。
            maxRetries = 0,
            appCheckTokenProvider = { if (DebugBackendStore.active == null) AppCheckTokenBridge.getToken() else null },
        )
        val remoteEngine = RemoteStudyEngine { sfen, moves, multiPv ->
            check(!settingsRepository.isAccountDeclined()) { "サーバー解析は利用できません" }
            // サーバー解析はJWT必須のため、未ログインならここで匿名サインインする
            // （通常は取込解析時に済んでいるはずで、ここに来るのは保険）。
            if (auth.currentUser.value == null) {
                auth.signInAnonymously()
            }
            val userId = auth.currentUser.value?.id
            try {
                runner.analyzePosition(sfen, moves, multiPv)
            } catch (e: RemoteAnalysisException.QuotaExceeded) {
                val resetAt = runCatching { Instant.parse(e.resetAt).epochSeconds }.getOrNull()
                if (userId != null && resetAt != null) {
                    NSUserDefaults.standardUserDefaults.setDouble(resetAt.toDouble(), forKey = studyQuotaKey(userId))
                }
                throw e
            }
        }
        // ローカルWASM優先・不可時（WASMバイナリ未準備・ホスト起動失敗）はサーバーへ
        // （FailoverEngine KDoc参照。WasmStudyEngineはfail-fastで即座に例外を投げるため
        // ダウンロード中等で数十秒待たせてから切り替わることはない）。
        return { FailoverEngine(primary = WasmStudyEngine(), secondary = remoteEngine) }
    }

    /**
     * 自動解析でサーバーの枠を消費しないよう、WASMの準備完了を待つ。
     */
    private fun studyLocalEngineLikelyAvailable(): () -> Boolean {
        return if (IosEngineHost.ENGINE_LINKED) {
            { true }
        } else {
            { WasmStudyBridge.localReadyProvider?.invoke() ?: false }
        }
    }

    /** 読み筋オンデマンド延長の状態 Map（blunderId → PvExtState）。ReportViewModel へ委譲。 */
    val pvExtState: StateFlow<Map<Long, PvExtState>> get() = reportViewModel.pvExtState

    /** レポート画面の検討モード状態（null = 検討していない）。ReportViewModel へ委譲。 */
    val studyState: StateFlow<StudyState?> get() = reportViewModel.studyState

    private val _homeData = MutableStateFlow<HomeViewModel.HomeResult?>(null)
    val homeData: StateFlow<HomeViewModel.HomeResult?> = _homeData.asStateFlow()

    private val _importState = MutableStateFlow<ImportState>(ImportState.Idle)
    val importState: StateFlow<ImportState> = _importState.asStateFlow()

    /** KIFを受け取ってから保存を依頼するまでの手順。 */
    val kifImport = KifImportController(
        settingsRepository = settingsRepository,
        scope = scope,
        // 未ログインのまま解析へ進むと匿名アカウントが新規に作られる。
        analysisWouldCreateAccount = {
            val needsAccount = if (KuroganeAnalysisBridge.open != null) settingsRepository.getAutoUpload() else analysisBaseUrl != null
            needsAccount && authRepository != null && authRepository.currentUser.value == null
        },
        dateTimeLabel = { currentDateTimeLabel() },
        analyticsTracker = analyticsTracker,
        onImport = { request -> importConfirmedKif(request) },
    )

    /** 現在進行中の解析コルーチン（再開時に前回分をキャンセルするため保持する）。 */
    private var currentAnalysisJob: Job? = null

    /** 直近の進捗更新のエポック秒。 */
    private var lastProgressAtEpochSeconds: Long? = null

    private var analyzingOnDevice = false

    /**
     * 解析完了イベント。UI側（MainViewController）がレポート画面への遷移に使い、
     * 遷移したら [consumeCompletedAnalysis] で消費する（androidApp の
     * onAnalysisCompleted → showReport と同じ「完了したらレポートへ」の挙動）。
     * ImportState に Completed を足さない理由: 遷移は一度きりのイベントで、
     * 状態として残すと再コンポーズのたびに遷移が再発火する。
     */
    data class CompletedAnalysis(
        val gameId: Long,
        val navigationTicket: Any,
        val requestId: String? = null,
        /** falseは重複KIFの再取込（何も解析していない）。 */
        val justCompleted: Boolean,
    )

    val backgroundCompletedGame = MutableStateFlow<Long?>(null)

    private val _completedAnalysis = MutableStateFlow<CompletedAnalysis?>(null)
    val completedAnalysis: StateFlow<CompletedAnalysis?> = _completedAnalysis.asStateFlow()
    private val completionGuard = NavigationCompletionGuard()

    fun invalidateCompletedNavigation() {
        completionGuard.invalidate()
        _completedAnalysis.value = null
    }

    fun consumeCompletedAnalysis(expected: CompletedAnalysis): Boolean =
        _completedAnalysis.compareAndSet(expected, null) && completionGuard.consume(expected.navigationTicket)

    /** テーマモード（'system'/'light'/'dark'）。 */
    val themeMode: StateFlow<String> = appSettings.themeMode

    /** 盤と駒の表示スタイル（'normal'/'simple'）。 */
    val boardStyle: StateFlow<String> = appSettings.boardStyle

    private val _analyticsEnabled = MutableStateFlow(analyticsStorage?.isEnabled() ?: false)
    val analyticsEnabled: StateFlow<Boolean> = _analyticsEnabled.asStateFlow()

    fun saveAnalyticsEnabled(enabled: Boolean) {
        scope.launch {
            try {
                val source = if (enabled) AnalyticsChoiceSource.USER_ON else AnalyticsChoiceSource.USER_OFF
                val persisted = persistAnalyticsEnabled(enabled, source)
                _analyticsEnabled.value = persisted
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                onDiagnostic(sanitizeRecoveryDiagnostic("analytics.settings.save", e))
            }
        }
    }

    /** 新規規約同意の直後に送信を有効化し、確定後に同意イベントを記録する。 */
    fun enableAnalyticsForNewConsent(withAccount: Boolean) {
        scope.launch {
            try {
                val persisted = persistAnalyticsEnabled(true, AnalyticsChoiceSource.NEW_CONSENT)
                _analyticsEnabled.value = persisted
                if (persisted) {
                    analyticsTracker.track(AnalyticsEvent.TermsAccepted(withAccount = withAccount))
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                onDiagnostic(sanitizeRecoveryDiagnostic("analytics.consent.enable", e))
            }
        }
    }

    private suspend fun persistAnalyticsEnabled(
        enabled: Boolean,
        source: AnalyticsChoiceSource,
    ): Boolean = when (val tracker = analyticsTracker) {
        is AnalyticsManager -> tracker.updateEnabled(enabled, source)
        else -> withContext(defaultIoDispatcher) {
            val storage = analyticsStorage ?: return@withContext enabled
            if (enabled) storage.setEnabled(true, source) else storage.disableAndClear(source)
            storage.isEnabled()
        }
    }

    val skipSideConfirm: StateFlow<Boolean> = appSettings.skipSideConfirm

    /**
     * 強制アップデート判定。null = 未チェック（[MainViewController] 側はこの間、
     * 通常の同意/ホーム分岐を出す＝取得中に誤ってブロック画面を出さない）。
     * checker が null（Supabase未設定ビルド）のときは常にnullのまま。
     */
    private val _forceUpdateDecision = MutableStateFlow<ForceUpdateJudge.Decision?>(null)
    val forceUpdateDecision: StateFlow<ForceUpdateJudge.Decision?> = _forceUpdateDecision.asStateFlow()

    private val homeReloadGeneration = MutableStateFlow(0L)
    private val homeReloadMutex = Mutex()
    private var statsSyncJob: Job? = null

    init {
        reloadHome()
        // 起動直後はセッションを読み込み中で未ログインに見えるため、確定を待って送り直す。
        authRepository?.let { auth ->
            scope.launch { createConsentedAccount() }
            scope.launch { auth.currentUser.filterNotNull().collect { analysisBackup?.retry() } }
        }
        // 起動時チェック。フォアグラウンド復帰時は onWillEnterForeground 内で再チェックする。
        checkForceUpdate()
        // Why not MainViewController側で登録: IosMainControllerはプロセス生存期間中1個しか
        // rememberされないため、ここに置くだけで観察者の二重登録が起きない。
        NSNotificationCenter.defaultCenter.addObserverForName(
            UIApplicationWillEnterForegroundNotification,
            null,
            NSOperationQueue.mainQueue,
        ) { onWillEnterForeground() }
    }

    /**
     * 強制アップデート判定を実行し [forceUpdateDecision] を更新する。
     * checker自体が取得失敗→キャッシュ→fail-openの調停を担うため、ここでは結果を
     * そのまま反映するだけでよい（[ForceUpdatePolicyChecker] のKDoc参照）。
     */
    private fun checkForceUpdate() {
        if (!analysisBaseUrl.isNullOrBlank()) {
            scope.launch(kotlinx.coroutines.Dispatchers.Main) { announcements.refresh() }
        }
        val checker = forceUpdatePolicyChecker ?: return
        scope.launch {
            try {
                _forceUpdateDecision.value = checker.check()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                onDiagnostic(sanitizeRecoveryDiagnostic("ios.checkForceUpdate", e))
            }
        }
    }

    fun reloadHome() {
        val generation = homeReloadGeneration.updateAndGet { it + 1 }
        scope.launch { runHomeReload(generation) }
    }

    /** 完了を待ってから返す（reloadHomeは投げっぱなしのため、完了順序を保証したい場面では使えない）。 */
    suspend fun reloadHomeAndWait() {
        val generation = homeReloadGeneration.updateAndGet { it + 1 }
        runHomeReload(generation)
    }

    private suspend fun runHomeReload(generation: Long) {
        try {
            homeReloadMutex.withLock {
                if (generation != homeReloadGeneration.value) return
                val owner = uploadOrchestrator?.statisticsOwner
                val result = homeViewModel.loadHomeData()
                if (generation != homeReloadGeneration.value || owner != uploadOrchestrator?.statisticsOwner) return
                _homeData.value = result
                val orchestrator = uploadOrchestrator ?: return
                statsSyncJob?.cancel()
                statsSyncJob = scope.launch {
                    try {
                        val synced = withContext(defaultIoDispatcher) {
                            orchestrator.syncStatistics()
                        }
                        if (!synced) return@launch
                        if (generation != homeReloadGeneration.value || owner == null || owner != orchestrator.statisticsOwner) return@launch
                        val refreshed = homeReloadMutex.withLock {
                            if (generation != homeReloadGeneration.value || owner != orchestrator.statisticsOwner) return@withLock null
                            homeViewModel.loadHomeData()
                        } ?: return@launch
                        if (generation == homeReloadGeneration.value && owner == orchestrator.statisticsOwner && _homeData.value == result) {
                            _homeData.value = refreshed
                        }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (e: Exception) {
                        onDiagnostic(sanitizeRecoveryDiagnostic("ios.syncStatistics", e))
                    }
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            onDiagnostic(sanitizeRecoveryDiagnostic("ios.reloadHome", e))
        }
    }

    /**
     * 起動時の自動再開。pendingがありローカルDB未保存なら解析を再実行する。
     * 既にDB保存済み（pending削除だけ失敗したケース）なら、二重解析を避けpendingを削除するだけに留める。
     */
    fun resumeIfPending() {
        scope.launch {
            try {
                val pending = PendingAnalysisStore.load() ?: return@launch
                val contentHash = pending.contentHash ?: sha256Hex(pending.kifText)
                val existing = gameRepository.getByHash(contentHash)?.let(gameRepository::getGameById)
                if (!pending.forceReanalysis && existing?.analysisStatus == GameAnalysisStatus.COMPLETED) {
                    PendingAnalysisStore.clear()
                    return@launch
                }
                launchAnalysis(pending)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                onDiagnostic(sanitizeRecoveryDiagnostic("ios.resumeIfPending", e))
            }
        }
    }

    /**
     * フォアグラウンド復帰時の再問い合わせ。無進捗時間が閾値を超えた場合のみ再実行する。
     * Why not 無条件に再実行: 短時間のバックグラウンドはストリームが生きていることが多く、
     * 再送すると二重POSTになるため。
     */
    private fun onWillEnterForeground() {
        reloadHome()
        scope.launch {
            createConsentedAccount()
            analysisBackup?.retry()
        }
        // 強制アップデート判定は解析再開の無進捗しきい値とは無関係の独立した関心事のため、
        // 常に（無条件で）再チェックする。
        checkForceUpdate()
        analyticsTracker.flush()
        // 端末内の探索は中断した局面から続くため、再実行すると進んだ分を失う。
        if (analyzingOnDevice) return
        if (!shouldResumeAnalysisAfterForeground(
                isAnalyzing = _importState.value is ImportState.Analyzing,
                lastProgressAtEpochSeconds = lastProgressAtEpochSeconds,
                nowEpochSeconds = currentEpochSeconds(),
            )
        ) {
            return
        }
        val pending = PendingAnalysisStore.load() ?: return
        launchAnalysis(pending)
    }

    /** 特定のゲームIDのレポート表示状態をDBから読み込む（ReportViewModel へ委譲）。 */
    suspend fun loadReport(gameId: Long): ReportViewModel.ReportResult = reportViewModel.loadReport(gameId)

    suspend fun deleteGame(game: GameRecord, deleteServer: Boolean): DeleteGameOutcome =
        withContext(defaultIoDispatcher) { gameDeleter.delete(game, deleteServer) }

    suspend fun updateGamePlayers(gameId: Long, senteName: String?, goteName: String?) =
        withContext(defaultIoDispatcher) { gameRepository.updateGamePlayers(gameId, senteName, goteName) }

    fun saveThemeMode(mode: String) = appSettings.saveThemeMode(mode)

    fun saveBoardStyle(style: String) = appSettings.saveBoardStyle(style)

    fun saveEvalDisplay(mode: String) = appSettings.saveEvalDisplay(mode)

    fun saveSkipSideConfirm(skip: Boolean) = appSettings.saveSkipSideConfirm(skip)

    /**
     * UIPasteboardの同期読みはIPCやiCloud取得でブロックし得るため、[scope]で読む。
     */
    fun handleClipboardImport() {
        scope.launch {
            val text = UIPasteboard.generalPasteboard.string
            handlePastedText(text)
        }
    }

    fun handlePastedText(text: String?) = kifImport.beginFromClipboard(text)

    fun beginManualImport(kifText: String, fileName: String = "manual.kif") =
        kifImport.beginManual(kifText, fileName)

    /** 引き継ぎ復元の成功時に、作らない判断を戻すために渡す。 */
    val settings: SettingsRepository get() = settingsRepository

    /** アカウントを作らないと決めた端末か。設定に作成の導線を出すかが分かれる。 */
    fun isAccountDeclined(): Boolean = settingsRepository.isAccountDeclined()

    /**
     * 断ったあとに気が変わったときの受け皿。次の解析からサーバーを使う。
     * アカウント自体は解析時に作られるため、ここでは判断だけを戻す。
     */
    fun undoAccountDecline() {
        settingsRepository.saveAccountDeclined(false)
    }

    /** 棋力設定の一括保存（設定画面から。取込フロー中は [kifImport] が保存する）。 */
    fun saveRatingSettings(
        service: String?,
        ratingRaw: Int?,
        ratingRule: String?,
        serviceAccounts: Map<String, String>,
        serviceRanks: Map<String, Map<String, Int>>,
    ) = settingsRepository.saveRatingSettingsBundle(service, ratingRaw, ratingRule, serviceAccounts, serviceRanks)

    /** 棋力設定ダイアログの初期値（設定画面・取込フロー共用）。 */
    fun getRatingSettings(): RatingSettings = settingsRepository.getRatingSettings()

    fun getAllServiceAccounts(): Map<String, String> = settingsRepository.getAllServiceAccounts()

    fun getAllServiceRanks(): Map<String, Map<String, Int>> = settingsRepository.getAllServiceRanks()

    /**
     * レジストリの現在スナップショットからImportState.Analyzingへ入る（0からやり直さない）。
     * 完了・失敗との競合でスナップショットが消えていれば何もしない。
     */
    fun resumeAnalyzing(id: String) {
        val session = InProgressAnalysisRegistry.shared.snapshot(id) ?: return
        invalidateCompletedNavigation()
        _importState.value = ImportState.Analyzing(
            fileName = session.fileName,
            moves = session.progressive.moves,
            userSide = session.userSide,
            progressive = session.progressive,
            requestId = session.requestId,
        )
    }

    /** 保存・解析の失敗ダイアログを閉じる。中断した解析の再開情報も破棄する。 */
    fun dismissAnalysisError() {
        PendingAnalysisStore.clear()
        _importState.value = ImportState.Idle
    }

    /** 解析中の画面から離れる。解析自体は続くため再開情報は残す。 */
    fun leaveAnalyzingView() {
        invalidateCompletedNavigation()
        _importState.value = ImportState.Idle
    }

    /**
     * @param text nullはUTF-8/Shift_JISのデコード失敗で、空・不正と同じエラーにする。
     */
    fun handleFileImport(fileName: String, text: String?) = kifImport.beginFromFile(fileName, text)

    fun handleShareImport(fileName: String?, text: String?) = kifImport.beginFromShare(text, fileName)

    /** 新規なら解析を即開始し、既存棋譜と同一ハッシュなら再解析しない。 */
    private suspend fun importConfirmedKif(request: KifImportRequest) {
        val next = GameImportFlow(gameRepository).import(
            kifContent = request.kifText,
            fileName = request.fileName,
            userSide = request.userSide,
            ratingService = request.ratingService,
            ratingRaw = request.ratingRaw,
            ratingRule = request.ratingRule,
            ratingDeclaredAt = request.ratingDeclaredAt,
        )
        when (next) {
            is GameImportFlow.Next.Analyze -> {
                val isFirstKifu = withContext(defaultIoDispatcher) {
                    analyticsStorage?.markFirstKifuSavedIfUnrecorded() ?: false
                }
                analyticsTracker.track(
                    AnalyticsEvent.KifuSaved(
                        origin = request.origin,
                        isFirstKifu = isFirstKifu,
                    ),
                )
                analyzeStoredGame(next.game)
            }
            is GameImportFlow.Next.OpenReport -> {
                _importState.value = ImportState.Idle
                reloadHome()
                _completedAnalysis.value = CompletedAnalysis(next.gameId, completionGuard.snapshot(), justCompleted = false)
            }
            is GameImportFlow.Next.Failed -> {
                analyticsTracker.track(
                    AnalyticsEvent.KifuImportFailed(
                        origin = request.origin,
                        reason = "save_failed",
                    ),
                )
                _importState.value = ImportState.Error(next.message.ifEmpty { LocalizedStrings.UNKNOWN_ERROR() })
            }
        }
    }

    fun analyzeStoredGame(game: dev.miyado.shogisupplement.db.GameRecord, forceReanalysis: Boolean = false) {
        val pending = game.toPendingAnalysis(forceReanalysis) ?: return
        PendingAnalysisStore.save(pending)
        launchAnalysis(pending)
    }

    /** 3経路（通常取込・フォアグラウンド復帰・起動時再開）が共通で通る。既存ジョブは先にキャンセルするため二重に走らない。 */
    private fun launchAnalysis(input: PendingAnalysis) {
        invalidateCompletedNavigation()
        val pending = if (input.requestId == null) input.copy(requestId = NSUUID().UUIDString) else input
        PendingAnalysisStore.save(pending)
        currentAnalysisJob?.cancel()
        lastProgressAtEpochSeconds = currentEpochSeconds()
        val moves = runCatching { KifParser().parse(pending.kifText).moves }.getOrElse { emptyList() }
        // idは保存時のcontent_hashと同一。
        // レジストリは共通コーディネータが書く。画面を離れてimportStateが畳まれても
        // セッション側は生き続ける。
        val id = pending.contentHash ?: sha256Hex(pending.kifText)
        _importState.value = ImportState.Analyzing(
            fileName = pending.fileName,
            moves = moves,
            userSide = pending.userSide,
            progressive = ProgressiveReportState.initial(moves),
            requestId = pending.requestId,
        )

        currentAnalysisJob = scope.launch {
            var version = AnalysisVersion.LEGACY
            val outcome = analysisSessionCoordinator.run(
                session = AnalysisSession(id, pending.fileName, moves, pending.userSide, pending.requestId),
                analyze = { onPositionResult -> runAnalysis(pending, onPositionResult) { version = it } },
                onPositionResult = { ply, pvs ->
                    val current = _importState.value
                    if (current is ImportState.Analyzing && NavigationMachine.acceptsAnalysisEvent(
                            AppDestination.ANALYZING, current.requestId, pending.requestId)) {
                        _importState.value = current.copy(progressive = current.progressive.copy(version = version).withPosition(ply, pvs))
                    }
                },
            )
            // 再開でキャンセルされた旧ジョブが結果を持ち帰っても状態を触らせない
            // （新ジョブの表示をキャンセル起因のエラーで上書きさせないため）
            if (!isActive) return@launch
            // 解析中レポート画面を実際に見ているときだけ完了・失敗を画面へ反映する。
            // ホーム等の他画面にいる間に裏で完了しても、その画面から強制的に連れ去らない
            // （画面はレジストリの購読者に過ぎず、遷移は「見ている」ときの一度きりの体験でよい）。
            fun isWatching(): Boolean {
                val current = _importState.value as? ImportState.Analyzing ?: return false
                return NavigationMachine.acceptsAnalysisEvent(AppDestination.ANALYZING, current.requestId, pending.requestId)
            }
            when (outcome) {
                is AnalysisOrchestrator.Outcome.Completed -> {
                    // 通信を待つ間、できあがったレポートを見せずに止めない。
                    scope.launch { analysisBackup?.backUp(outcome.gameId) }
                    reloadHome()
                    if (!isActive) return@launch
                    if (PendingAnalysisStore.load()?.requestId == pending.requestId) PendingAnalysisStore.clear()
                    if (!isWatching() && !outcome.alreadyExisted) backgroundCompletedGame.value = outcome.gameId
                    val navigationTicket = completionGuard.snapshot()
                    if (isWatching()) {
                        _importState.value = ImportState.Idle
                        _completedAnalysis.value = CompletedAnalysis(
                            gameId = outcome.gameId,
                            navigationTicket = navigationTicket,
                            requestId = pending.requestId,
                            justCompleted = !outcome.alreadyExisted,
                        )
                    }
                }
                is AnalysisOrchestrator.Outcome.Failed -> {
                    // Why not pendingをここで消す: 失敗ダイアログを閉じるまで「再開すべき解析」
                    // として残しておくことで、切断が実は継続中でも後で再問い合わせできる。
                    if (isWatching()) {
                        _importState.value = ImportState.Error(outcome.displayMessage())
                    } else {
                        // システム通知を使わないため、ホーム表示中もアプリ内ダイアログで知らせる。
                        _importState.value = ImportState.Error(outcome.displayMessage())
                        reloadHome()
                    }
                }
            }
        }
    }

    /** 「続ける」を選んだ取込を進める。端末内解析はサインインなしで終わるため、保存先のアカウントをここで作る。 */
    fun confirmAccountCreation() {
        if (KuroganeAnalysisBridge.open != null) {
            NSUserDefaults.standardUserDefaults.setBool(true, forKey = accountConsentKey)
            scope.launch { createConsentedAccount() }
        }
        kifImport.confirmAccountCreation()
    }

    /** 同意済みのアカウントを作る。オフラインなどで作れなければ同意を残し、次の機会に作る。 */
    private suspend fun createConsentedAccount() {
        val auth = authRepository ?: return
        val defaults = NSUserDefaults.standardUserDefaults
        if (!defaults.boolForKey(accountConsentKey)) return
        if (!settingsRepository.getAutoUpload() || settingsRepository.isAccountDeclined()) return
        if (auth.signInAnonymously().isSuccess) defaults.removeObjectForKey(accountConsentKey)
    }

    /** analyzer構築〜orchestrator実行のみを担う（状態遷移は呼び出し元 [launchAnalysis] の責務）。 */
    private suspend fun runAnalysis(
        pending: PendingAnalysis,
        onPositionResult: (Int, List<PvInfo>) -> Unit = { _, _ -> },
        onVersion: (AnalysisVersion) -> Unit = {},
    ): AnalysisOrchestrator.Outcome {
        val hash = pending.contentHash ?: sha256Hex(pending.kifText)
        val stored = gameRepository.getByHash(hash)?.let(gameRepository::getGameById)?.storedAnalysisVersion()
        val open = KuroganeAnalysisBridge.open
        val local = open != null && (stored == null || stored == AnalysisVersion.KUROGANE_V2)
        if (!local && stored != null && stored != AnalysisVersion.LEGACY) {
            return AnalysisOrchestrator.Outcome.Failed(LocalizedStrings.UNKNOWN_ERROR())
        }
        if (!local) analyzerConfigurationError()?.let { return it }
        if (local) onVersion(AnalysisVersion.KUROGANE_V2)
        analyzingOnDevice = local

        val auth = authRepository
        val baseUrl = analysisBaseUrl
        // サーバー解析はJWTでユーザーを識別するため、未ログインならここで匿名サインインする。
        // signInAnonymously の自動呼び出しはここ（明示的なサーバー解析経路）に限定し、
        // 既存アカウントがある場合は currentUser が非null のため再発行されない。
        if (!local && serverAnalysisAvailable() && auth != null && baseUrl != null && auth.currentUser.value == null) {
            val signInResult = auth.signInAnonymously()
            if (signInResult.isFailure) {
                return AnalysisOrchestrator.Outcome.Failed(LocalizedStrings.AUTH_ERROR_ANON_SIGN_IN_GENERIC())
            }
        }

        val orchestrator = AnalysisOrchestrator(
            repository = gameRepository,
            coefTable = coefTable,
            analyzer = if (local) KuroganeGameAnalyzer(open = {
                val session = checkNotNull(open?.invoke())
                KuroganeGameAnalyzer.Session(session::search, session::close)
            }) else buildAnalyzer(),
        )
        suspend fun analyze() = orchestrator.analyzeAndSave(
            kifContent = pending.kifText,
            fileName = pending.fileName,
            userSide = pending.userSide,
            ratingService = pending.ratingService,
            ratingRaw = pending.ratingRaw,
            ratingRule = pending.ratingRule,
            contentHash = pending.contentHash,
            sourcePlaceOverride = pending.sourcePlaceOverride,
            forceReanalysis = pending.forceReanalysis,
            requestId = pending.requestId,
            // NDJSONのprogress行は無進捗判定だけを更新し、局面状態とは分離する。
            onProgress = { _, _ -> lastProgressAtEpochSeconds = currentEpochSeconds() },
            onPositionResult = onPositionResult,
        )
        val result = if (local) AnalysisScreenAwake.hold { analyze() } else analyze()
        return if (local && result is AnalysisOrchestrator.Outcome.Failed) {
            result.copy(message = LocalizedStrings.UNKNOWN_ERROR())
        } else result
    }

    /**
     * 棋譜ダウンロード復元（[dev.miyado.shogisupplement.ui.restore.GameRestoreViewModel]）の
     * 1局ぶんの取込コールバック。ここではDB保存だけを行い、解析は全局の復元後に
     * [analyzePendingGames] から順番に開始する。
     */
    suspend fun importDownloadedGame(game: ReconstructedGame): GameImportOutcome {
        val outcome = GameImporter(gameRepository).importGame(
            kifContent = game.kifText,
            fileName = game.fileName,
            userSide = game.userSide,
            ratingService = game.ratingService,
            ratingRaw = game.ratingRaw,
            ratingRule = game.ratingRule,
            ratingDeclaredAt = game.ratingDeclaredAt,
            contentHash = game.contentHash,
            sourcePlaceOverride = game.sourcePlaceOverride,
            studyKif = game.studyKif,
            restoredEngineMetaJson = game.restoredEngineMetaJson,
        )
        return when (outcome) {
            is GameImporter.Outcome.Imported -> GameImportOutcome(success = true, gameId = outcome.gameId)
            is GameImporter.Outcome.Failed -> GameImportOutcome(success = false)
        }
    }

    fun analyzePendingGames() {
        if (currentAnalysisJob?.isActive == true) return
        currentAnalysisJob = scope.launch {
            for (game in gameRepository.getPendingGames()) {
                val pending = game.toPendingAnalysis() ?: continue
                val id = game.contentHash
                lastProgressAtEpochSeconds = currentEpochSeconds()
                val outcome = analysisSessionCoordinator.run(
                    session = AnalysisSession(id, game.fileName, game.movesUsi, game.userSide, pending.requestId),
                    analyze = { onPositionResult -> runAnalysis(pending, onPositionResult) },
                )
                when (outcome) {
                    is AnalysisOrchestrator.Outcome.Completed -> {
                        analysisBackup?.backUp(outcome.gameId)
                    }
                    is AnalysisOrchestrator.Outcome.Failed -> {
                        _importState.value = ImportState.Error(outcome.displayMessage())
                    }
                }
            }
            reloadHome()
        }
    }

    private fun dev.miyado.shogisupplement.db.GameRecord.toPendingAnalysis(forceReanalysis: Boolean = false): PendingAnalysis? {
        val text = kifText ?: return null
        return PendingAnalysis(
            kifText = text,
            userSide = userSide,
            fileName = fileName,
            ratingService = ratingService,
            ratingRaw = ratingRaw,
            ratingRule = ratingRule,
            contentHash = contentHash,
            sourcePlaceOverride = sourcePlace,
            forceReanalysis = forceReanalysis,
            requestId = NSUUID().UUIDString,
            createdAtEpochSeconds = currentEpochSeconds(),
        )
    }

    /**
     * Why not アカウントを作らない端末にも返す: その場合は端末内WASMで解析するため、
     * サーバーURLの有無は結果に影響しない。
     */
    private suspend fun analyzerConfigurationError(): AnalysisOrchestrator.Outcome.Failed? =
        if (!IosEngineHost.ENGINE_LINKED && analysisBaseUrl == null && DebugBackendStore.active == null &&
            !settingsRepository.isAccountDeclined()
        ) {
            AnalysisOrchestrator.Outcome.Failed(LocalizedStrings.ANALYSIS_SERVER_NOT_CONFIGURED())
        } else {
            null
        }

    /** アカウントを作らないと決めた端末はサーバーへ出さない（解析も送信も端末内で完結する）。 */
    private fun serverAnalysisAvailable(): Boolean =
        authRepository != null && analysisBaseUrl != null && !settingsRepository.isAccountDeclined()

    private fun buildAnalyzer(): GameAnalyzer {
        val auth = authRepository
        val baseUrl = analysisBaseUrl
        // アカウントを作らない端末はサーバーを使えないため、エンジン非同梱ビルドでも
        // 動く端末内WASMを単独で使う（else側はネイティブエンジンを前提にしている）。
        return when (selectAnalysisEngineRoute(serverAnalysisAvailable(), IosEngineHost.ENGINE_LINKED)) {
            AnalysisEngineRoute.REMOTE_WITH_WASM_FALLBACK -> {
                val remoteAuth = checkNotNull(auth)
                val remoteBaseUrl = checkNotNull(baseUrl)
                // 429・障害・接続断では同条件のWASMで最初から再解析する。426では切り替えない。
                FailoverAnalyzer(
                    delegate = AuthRetryingAnalyzer(
                        delegate = RemoteAnalysisRunner(
                            baseUrl = remoteBaseUrl,
                            accessTokenProvider = {
                                checkNotNull(remoteAuth.accessToken()) { "アクセストークンが取得できない" }
                            },
                            platform = "ios",
                            httpClient = checkNotNull(analysisHttpClient),
                            appCheckTokenProvider = { if (DebugBackendStore.active == null) AppCheckTokenBridge.getToken() else null },
                        ),
                        authRepository = remoteAuth,
                    ),
                    fallbackAnalyzer = WasmAnalysisRunner(),
                )
            }
            AnalysisEngineRoute.LOCAL_WASM -> WasmAnalysisRunner()
            AnalysisEngineRoute.LOCAL_NATIVE -> {
                // ANALYSIS_BASE_URL未設定ビルドでの graceful degradation（従来の端末エンジン）。
                AnalysisRunner(
                    // iOS はプロセス内で1エンジンのみ（in-process制約）のため workers=1。
                    workers = 1,
                    crashReporter = NoopCrashReporter,
                    // 1局の中で複数局面を続けて解析しても局面ごとに置換表がクリアされるよう
                    // IsolatedEngine で包む（解析結果が解析順に依存しないようにするため）。
                    engineFactory = { IsolatedEngine(IosEngineHost.newGameEngineFactory()()) },
                    disposeEngine = IosEngineHost.keepAliveDispose,
                )
            }
        }
    }

    private fun currentDateTimeLabel(): String {
        val formatter = NSDateFormatter()
        formatter.dateFormat = "yyyy-MM-dd HH:mm"
        return formatter.stringFromDate(NSDate())
    }

    // ═══ 検討モード・読み筋延長: ReportViewModel へ委譲 ══════════════

    fun extendBestPv(
        blunderId: Long,
        sfenAtLineEnd: String,
        currentPvStr: String?,
        onUpdated: (blunderId: Long, newPv: String) -> Unit = { _, _ -> },
    ) = reportViewModel.extendBestPv(blunderId, sfenAtLineEnd, currentPvStr, onUpdated)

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
    fun endStudy() {
        reportViewModel.endStudy()
        WasmStudyBridge.releaseHandler?.invoke()
    }
    fun saveStudy(onResult: (Boolean) -> Unit) = reportViewModel.saveStudy(onResult)
    fun savedKifForExport(gameId: Long): String? = reportViewModel.savedKifForExport(gameId)
    fun hasUnsavedStudy(): Boolean = reportViewModel.hasUnsavedStudy()
    fun deleteStudyBranch(baseSfen: String, moves: List<String>, nodeId: Long? = null): Boolean = reportViewModel.deleteStudyBranch(baseSfen, moves, nodeId)

    fun onStudyChipTapped(depth: Int) = reportViewModel.onStudyChipTapped(depth)
    fun onStudyBranchChipTapped(depth: Int) = reportViewModel.onStudyBranchChipTapped(depth)
    fun onStudyBranchPopupDismiss() = reportViewModel.onStudyBranchPopupDismiss()
    fun onStudyBranchOptionSelected(depth: Int, nodeId: Long) = reportViewModel.onStudyBranchOptionSelected(depth, nodeId)
    fun onStudyPanelVisibilityChanged(visible: Boolean) = reportViewModel.onStudyPanelVisibilityChanged(visible)
    fun onStudyAutoAnalyze() = reportViewModel.onStudyAutoAnalyze()
    fun onStudyAnalyze() = reportViewModel.onStudyAnalyze()

    fun onStudyCandidateSelected(moveUsi: String) = reportViewModel.onStudyCandidateSelected(moveUsi)

    /** リーク厳禁: 呼び出し元（MainViewController）が破棄されるタイミングで呼ぶこと。 */
    fun dispose() {
        reportViewModel.dispose()
        WasmStudyBridge.releaseHandler?.invoke()
    }

    companion object {
        // Android の DebugServerAnalysisReceiver と同じ値（Cloud Runのリクエストタイムアウトより長く取る）。
        private const val SERVER_ANALYSIS_REQUEST_TIMEOUT_MS = 10 * 60 * 1000L
        private const val SERVER_ANALYSIS_SOCKET_TIMEOUT_MS = 5 * 60 * 1000L

        // 検討モード・読み筋延長の単発局面解析用（1局面だけの解析なので1局まるごとの解析用より短くて十分）。
        private const val STUDY_ANALYSIS_REQUEST_TIMEOUT_MS = 30_000L
        private const val STUDY_ANALYSIS_SOCKET_TIMEOUT_MS = 30_000L

    }
}
