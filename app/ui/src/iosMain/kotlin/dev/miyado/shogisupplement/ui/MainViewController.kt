package dev.miyado.shogisupplement.ui

import dev.miyado.shogisupplement.ui.navigation.LocalNativeRootTabs
import dev.miyado.shogisupplement.ui.navigation.WindowControlsMeter
import dev.miyado.shogisupplement.ui.navigation.rootTabHostController
import dev.miyado.shogisupplement.ui.common.thinTopBarScaffoldInsets
import dev.miyado.shogisupplement.ui.common.LocalWindowControlsArea
import dev.miyado.shogisupplement.repertoire.forRepertoire
import dev.miyado.shogisupplement.ui.text.title

import dev.miyado.shogisupplement.ui.text.message

import dev.miyado.shogisupplement.ui.text.UiStrings

import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import dev.miyado.shogisupplement.ui.generated.resources.*

import dev.miyado.shogisupplement.navigation.AppDestination
import dev.miyado.shogisupplement.navigation.NavigationEvent
import dev.miyado.shogisupplement.navigation.NavigationMachine

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Checkbox
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import com.mikepenz.aboutlibraries.Libs
import dev.miyado.shogisupplement.auth.AuthRepository
import dev.miyado.shogisupplement.crypto.IosTransferSecretStore
import dev.miyado.shogisupplement.db.BlunderRecord
import dev.miyado.shogisupplement.db.DatabaseFactory
import dev.miyado.shogisupplement.db.GameRecord
import dev.miyado.shogisupplement.db.GameAnalysisStatus
import dev.miyado.shogisupplement.db.DrillRepository
import dev.miyado.shogisupplement.db.GameRepository
import dev.miyado.shogisupplement.db.SettingsRepository
import dev.miyado.shogisupplement.pipeline.InProgressAnalysisRegistry
import dev.miyado.shogisupplement.policy.currentBuildNumber
import dev.miyado.shogisupplement.policy.resolvePolicyPlatform
import dev.miyado.shogisupplement.supabase.SupabaseServices
import dev.miyado.shogisupplement.analytics.AnalyticsEvent
import dev.miyado.shogisupplement.crash.sanitizeRecoveryDiagnostic
import dev.miyado.shogisupplement.analytics.AnalyticsManager
import dev.miyado.shogisupplement.analytics.AnalyticsTracker
import dev.miyado.shogisupplement.analytics.NoopAnalyticsTracker
import dev.miyado.shogisupplement.analytics.PostHogAnalyticsTransport
import dev.miyado.shogisupplement.kifu.KifImportController
import dev.miyado.shogisupplement.ui.common.LocalAnalyticsTracker
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import dev.miyado.shogisupplement.kifu.KifOrigin
import dev.miyado.shogisupplement.transfer.RemoteTransferRestoreService
import dev.miyado.shogisupplement.ui.account.AccountScreen
import dev.miyado.shogisupplement.ui.account.AccountViewModel
import dev.miyado.shogisupplement.ui.common.ShogiThinTopBar
import dev.miyado.shogisupplement.ui.consent.ConsentScreen
import dev.miyado.shogisupplement.ui.debug.DebugScreen
import dev.miyado.shogisupplement.ui.drill.DrillQuestionContent
import dev.miyado.shogisupplement.ui.drill.DrillResultContent
import dev.miyado.shogisupplement.drill.DrillMode
import dev.miyado.shogisupplement.ui.drill.DrillUiState
import dev.miyado.shogisupplement.ui.forceupdate.ForceUpdateScreen
import dev.miyado.shogisupplement.ui.gamelist.GameListScreen
import dev.miyado.shogisupplement.ui.generated.resources.Res
import dev.miyado.shogisupplement.ui.home.HomeScreen
import dev.miyado.shogisupplement.ui.license.LicenseInfoScreen
import dev.miyado.shogisupplement.ui.manual.ManualKifuScreen
import dev.miyado.shogisupplement.ui.report.StudyOrigin
import dev.miyado.shogisupplement.ui.report.AnalyzingReportScreen
import dev.miyado.shogisupplement.ui.report.ReportScreen
import dev.miyado.shogisupplement.ui.report.ReportScreenState
import dev.miyado.shogisupplement.ui.report.toScreenState
import dev.miyado.shogisupplement.ui.restore.GameRestoreScreen
import dev.miyado.shogisupplement.ui.restore.GameRestoreViewModel
import dev.miyado.shogisupplement.ui.settings.RatingSettingsDialog
import dev.miyado.shogisupplement.ui.settings.SettingsScreen
import dev.miyado.shogisupplement.ui.drillrecord.DrillRecordDetailData
import dev.miyado.shogisupplement.ui.drillrecord.DrillRecordDetailScreen
import dev.miyado.shogisupplement.ui.drillrecord.DrillRecordDetailViewModel
import dev.miyado.shogisupplement.ui.strength.EstimatedStrengthDetailScreen
import dev.miyado.shogisupplement.ui.strength.OpeningRecordScreen
import dev.miyado.shogisupplement.ui.strength.StrengthDetailData
import dev.miyado.shogisupplement.ui.strength.StrengthDetailViewModel
import dev.miyado.shogisupplement.ui.common.LocalBoardBaseHeight
import dev.miyado.shogisupplement.ui.common.LocalScaffoldContentInsets
import dev.miyado.shogisupplement.ui.common.scaffoldTopAndSides
import dev.miyado.shogisupplement.ui.common.LocalWindowWidthClass
import dev.miyado.shogisupplement.ui.common.windowWidthClassOf
import dev.miyado.shogisupplement.ui.theme.ShogiTheme
import dev.miyado.shogisupplement.ui.transfercode.TransferCodeInputDialog
import dev.miyado.shogisupplement.ui.transfercode.TransferCodeInputUiState
import dev.miyado.shogisupplement.ui.transfercode.TransferCodeInputViewModel
import dev.miyado.shogisupplement.ui.transfercode.TransferCodeScreen
import dev.miyado.shogisupplement.upload.DeleteGameOutcome
import dev.miyado.shogisupplement.upload.resultMessage
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.Platform
import platform.Foundation.NSBundle
import platform.Foundation.NSURL
import platform.darwin.NSObject
import platform.UIKit.UIApplication
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIActivityItemSourceProtocol
import platform.UIKit.UIActivityType
import platform.UIKit.UIImage
import platform.UIKit.UIPasteboard
import platform.LinkPresentation.LPLinkMetadata
import platform.UIKit.UIWindowScene
import platform.UIKit.UIWindow
import platform.UIKit.UIViewController
import platform.UIKit.popoverPresentationController
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.UIKit.UIGraphicsBeginImageContextWithOptions
import platform.UIKit.UIGraphicsEndImageContext
import platform.UIKit.UIGraphicsGetImageFromCurrentImageContext

/** Supabase設定時、未同意なら他ルートを遮断し、同意処理の完了後だけホームへ進める。 */
@OptIn(ExperimentalNativeApi::class)
fun MainViewController(windowControlsMeter: WindowControlsMeter): UIViewController = rootTabHostController(windowControlsMeter) {
    val walkthroughTest = remember {
        if (Platform.isDebugBinary) platform.Foundation.NSProcessInfo.processInfo.arguments
            .filterIsInstance<String>().firstOrNull { it.matches(Regex("walkthrough-[A-Fa-f0-9-]{36}")) }
        else null
    }
    remember { DatabaseFactory.configureNamespace(walkthroughTest ?: DebugBackendStore.namespace) }
    val gameRepository = remember { DatabaseFactory.gameRepository() }
    val drillRepository = remember { DatabaseFactory.drillRepository() }
    val settingsRepository = remember { DatabaseFactory.settingsRepository() }
    val analyticsStorage = remember { DatabaseFactory.analyticsStorage() }
    val analyticsScope = rememberCoroutineScope()
    // Supabase設定が供給されているときだけアカウント導線と自動アップロードを有効化する
    // （未設定ビルドでは設定画面の行ごと非表示 = graceful degradation）。
    val supabaseServices = remember {
        if (walkthroughTest != null) null else IosSupabaseConfig.load()?.let { config ->
            SupabaseServices(
                config.url,
                config.key,
                gameRepository,
                drillRepository,
                settingsRepository,
                IosTransferSecretStore(DebugBackendStore.namespace),
                // framework実体との不一致を避けるため、Swift側ではなくKotlinバイナリのDebug判定を使う。
                platform = resolvePolicyPlatform("ios", Platform.isDebugBinary),
                authStorage = DebugBackendStore.authStorage(),
            )
        }
    }
    // 同意オンボーディング（iOS専用・初回起動必須）: Supabase設定が供給されているビルドで
    // かつ consent_accepted_at 未保存のときだけ表示する（未設定ビルド=開発用は従来どおり
    // スキップして直接ホームへ進む。graceful degradation）。
    // 一度同意すれば以後のアプリ再起動でも再表示しない（フラグはDB永続化のため）。
    var showConsent by remember {
        mutableStateOf(
            supabaseServices != null &&
                settingsRepository.getConsentAcceptedAt() == null &&
                !settingsRepository.isAccountDeclined(),
        )
    }
    val analyticsConfig = remember {
        if (!Platform.isDebugBinary && walkthroughTest == null) IosPostHogConfig.load() else null
    }
    val analyticsHttpClient = remember(analyticsConfig) {
        analyticsConfig?.let { HttpClient(Darwin) }
    }
    DisposableEffect(analyticsHttpClient) {
        onDispose { analyticsHttpClient?.close() }
    }
    fun isPersistedConsentGranted(): Boolean =
        settingsRepository.getConsentAcceptedAt() != null || settingsRepository.isAccountDeclined()
    val analyticsTracker: AnalyticsTracker = remember(analyticsConfig, analyticsHttpClient) {
        val config = analyticsConfig ?: return@remember NoopAnalyticsTracker
        val client = analyticsHttpClient ?: return@remember NoopAnalyticsTracker
        val versionName = (NSBundle.mainBundle.infoDictionary?.get("CFBundleShortVersionString") as? String) ?: "-"
        AnalyticsManager(
            storage = analyticsStorage,
            transport = PostHogAnalyticsTransport(
                apiKey = config.apiKey,
                host = config.host,
                platform = "ios",
                appVersion = versionName,
                client = client,
            ),
            scope = analyticsScope,
            isConsentGranted = ::isPersistedConsentGranted,
            ioDispatcher = dev.miyado.shogisupplement.ui.common.defaultIoDispatcher,
        )
    }
    var appOpenedTracked by remember { mutableStateOf(false) }
    LaunchedEffect(showConsent) {
        if (!showConsent && !appOpenedTracked && isPersistedConsentGranted()) {
            appOpenedTracked = true
            analyticsTracker.track(AnalyticsEvent.AppOpened)
        }
    }
    // サーバー解析のベースURL。Supabase設定とは独立に判定する（IosSupabaseConfig参照）。
    // 未設定ならnullのままIosMainControllerが端末解析へフォールバックする。
    val analysisBaseUrl = remember { IosSupabaseConfig.loadAnalysisBaseUrl() }
    val controller = remember {
        IosMainController(
            gameRepository,
            drillRepository,
            settingsRepository,
            supabaseServices?.uploadOrchestrator,
            authRepository = supabaseServices?.authRepository,
            analysisBaseUrl = analysisBaseUrl,
            forceUpdatePolicyChecker = supabaseServices?.forceUpdatePolicyChecker,
            analyticsTracker = analyticsTracker,
            analyticsStorage = analyticsStorage,
        )
    }

    val themeMode by controller.themeMode.collectAsState()
    val boardStyle by controller.boardStyle.collectAsState()
    // 強制アップデート判定は同意オンボーディングより前段でゲートする（同意もできない
    // ビルドで同意画面を出しても無意味なため）。checker未配線（Supabase未設定ビルド）
    // またはチェック未完了（起動直後）はnullで、通常どおり以降の分岐に進む。
    val forceUpdateDecision by controller.forceUpdateDecision.collectAsState()
    ShogiTheme(themeMode = themeMode, boardStyle = boardStyle) {
        // 背景は画面の端まで通し、safe areaは各Scaffoldが内容にだけ掛ける（edge-to-edge）。
        // imeを含めない理由: Scaffoldがキーボードを別途扱うため、含めると二重に空く。
        Surface(modifier = Modifier.fillMaxSize()) {
            val contentInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
            // 幅の区分はsafe areaを引く前のウィンドウ幅で決める。引いたあとの幅で判定すると、
            // 横向きの電話（852pt）がノッチの分だけ840ptの境界を下回って1カラムのままになる。
            val windowWidthClass = with(LocalDensity.current) {
                windowWidthClassOf(LocalWindowInfo.current.containerSize.width.toDp())
            }
            val windowControls = LocalNativeRootTabs.current.windowControls
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val density = LocalDensity.current
                // 盤の基準はsafe areaを引いた高さ。引く前だと盤がその分だけ大きくなり画面下が入らない。
                val boardBaseHeight = maxHeight - with(density) {
                    (contentInsets.getTop(density) + contentInsets.getBottom(density)).toDp()
                } + windowControls.height
                CompositionLocalProvider(
                    LocalBoardBaseHeight provides boardBaseHeight,
                    LocalScaffoldContentInsets provides contentInsets,
                    LocalWindowWidthClass provides windowWidthClass,
                    LocalWindowControlsArea provides windowControls,
                    LocalAnalyticsTracker provides analyticsTracker,
                ) {
                    val decision = forceUpdateDecision
                    val services = supabaseServices
                    if (decision != null && decision.blocked) {
                        val versionName = remember {
                            (NSBundle.mainBundle.infoDictionary?.get("CFBundleShortVersionString") as? String) ?: "-"
                        }
                        ForceUpdateScreen(
                            message = decision.message,
                            storeUrl = decision.storeUrl,
                            versionName = versionName,
                            buildNumber = currentBuildNumber(),
                            onOpenStore = { decision.storeUrl?.let { openUrl(it) } },
                        )
                    } else {
                        dev.miyado.shogisupplement.ui.walkthrough.WalkthroughGate(settingsRepository) {
                            if (showConsent && services != null) {
                                IosConsentScreenHost(
                                    services = services,
                                    onConsentSaved = controller::enableAnalyticsForNewConsent,
                                    onAccepted = { showConsent = false },
                                )
                            } else {
                                DemoApp(
                                    gameRepository,
                                    drillRepository,
                                    settingsRepository,
                                    supabaseServices,
                                    controller,
                                    analysisBaseUrl,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 送信中は二重送信を防ぎ、戻る経路を持たせず同意完了まで他ルートを遮断する。 */
@Composable
private fun IosConsentScreenHost(
    services: SupabaseServices,
    onConsentSaved: suspend (withAccount: Boolean) -> Unit,
    onAccepted: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var isSubmitting by remember { mutableStateOf(false) }

    ConsentScreen(
        isSubmitting = isSubmitting,
        onAccept = { withAccount ->
            if (!isSubmitting) {
                isSubmitting = true
                scope.launch {
                    try {
                        if (withAccount) {
                            services.consentOrchestrator.acceptConsent(onConsentSaved = { onConsentSaved(true) })
                        } else {
                            services.consentOrchestrator.declineAccount()
                            onConsentSaved(false)
                        }
                        onAccepted()
                    } catch (cancel: kotlinx.coroutines.CancellationException) {
                        throw cancel
                    } catch (e: Exception) {
                        CrashDiagnosticBridge.report(sanitizeRecoveryDiagnostic("consent.save", e))
                    } finally {
                        isSubmitting = false
                    }
                }
            }
        },
        onOpenTerms = { openUrl(IOS_TERMS_URL) },
    )
}

/**
 * iOSデモの画面遷移先。
 */
private sealed class DemoRoute {
    object Home : DemoRoute()
    data class Report(
        val gameId: Long,
        val justCompleted: Boolean = false,
        val initialPlyIndex: Int = 0,
        val returnToRepertoire: Boolean = false,
    ) : DemoRoute()
    data class Drill(val mode: DrillMode = DrillMode.NORMAL) : DemoRoute()
    object Settings : DemoRoute()
    object Licenses : DemoRoute()
    object Account : DemoRoute()
    object TransferCode : DemoRoute()
    object GameList : DemoRoute()
    object Repertoire : DemoRoute()
    object ManualKifu : DemoRoute()
    object Debug : DemoRoute()
    /** 棋力統計画面（ホーム画面の推定棋力カードタップで遷移）。 */
    data class StrengthDetail(val data: StrengthDetailData) : DemoRoute()

    data class OpeningRecord(val data: StrengthDetailData) : DemoRoute()

    data class DrillRecordDetail(val data: DrillRecordDetailData) : DemoRoute()

    /** 引き継ぎコード復元成功後の遷移先（サーバー上の自分の棋譜をダウンロード復元する画面）。 */
    object GameRestore : DemoRoute()
}

private val DemoRoute.destination: AppDestination
    get() = when (this) {
        DemoRoute.Home -> AppDestination.HOME
        is DemoRoute.Report -> AppDestination.REPORT
        is DemoRoute.Drill -> AppDestination.DRILL
        DemoRoute.Settings -> AppDestination.SETTINGS
        DemoRoute.Licenses -> AppDestination.LICENSES
        DemoRoute.Account -> AppDestination.ACCOUNT
        DemoRoute.TransferCode -> AppDestination.TRANSFER_CODE
        DemoRoute.GameList -> AppDestination.GAME_LIST
        DemoRoute.Repertoire -> AppDestination.REPERTOIRE
        DemoRoute.ManualKifu -> AppDestination.MANUAL_KIFU
        DemoRoute.Debug -> AppDestination.DEBUG
        is DemoRoute.StrengthDetail -> AppDestination.STRENGTH_DETAIL
        is DemoRoute.OpeningRecord -> AppDestination.OPENING_RECORD
        is DemoRoute.DrillRecordDetail -> AppDestination.DRILL_RECORD_DETAIL
        DemoRoute.GameRestore -> AppDestination.GAME_RESTORE
    }

@OptIn(ExperimentalNativeApi::class)
@Composable
private fun DemoApp(
    gameRepository: GameRepository,
    drillRepository: DrillRepository,
    settingsRepository: SettingsRepository,
    supabaseServices: SupabaseServices?,
    controller: IosMainController,
    analysisBaseUrl: String? = null,
) {
    val shareTitle = stringResource(Res.string.app_title)
    val tabStateHolder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val gameListSession = dev.miyado.shogisupplement.ui.gamelist.rememberGameListSession()
    var route by remember { mutableStateOf<DemoRoute>(DemoRoute.Home) }
    var rootNavigation by remember { mutableStateOf(dev.miyado.shogisupplement.navigation.RootNavigation()) }
    fun rootRoute(destination: AppDestination): DemoRoute = when(destination) {
        AppDestination.GAME_LIST -> DemoRoute.GameList
        AppDestination.REPERTOIRE -> DemoRoute.Repertoire
        else -> DemoRoute.Home
    }
    fun navigate(target: DemoRoute, event: NavigationEvent = NavigationEvent.Open(target.destination)) {
        val previousRoute = route
        if (event == NavigationEvent.Back) {
            val destination = rootNavigation.back(route.destination)
            controller.invalidateCompletedNavigation()
            route = when {
                destination == AppDestination.SETTINGS -> DemoRoute.Settings
                previousRoute is DemoRoute.OpeningRecord -> DemoRoute.StrengthDetail(previousRoute.data)
                else -> rootRoute(destination)
            }
            if (dev.miyado.shogisupplement.navigation.RootTab.from(route.destination) != null) {
                rootNavigation = rootNavigation.select(requireNotNull(dev.miyado.shogisupplement.navigation.RootTab.from(route.destination)))
            }
        } else if (dev.miyado.shogisupplement.navigation.RootTab.from(target.destination) != null || NavigationMachine.resolve(route.destination, event) == target.destination) {
            controller.invalidateCompletedNavigation()
            dev.miyado.shogisupplement.navigation.RootTab.from(target.destination)?.let { rootNavigation = rootNavigation.select(it) }
            route = target
        }
        if (previousRoute is DemoRoute.Report && route !is DemoRoute.Report) {
            val savedGameCount = controller.homeData.value?.games?.size ?: 0
            onIosReportClosed(previousRoute.gameId, savedGameCount)
        }
    }

    // 「棋譜を追加する」タップで最初に出す、ファイル/クリップボードの選択ダイアログ。
    var showKifSourceDialog by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val strengthDetailViewModel = remember { StrengthDetailViewModel(gameRepository, settingsRepository, statisticsOwner = { supabaseServices?.uploadOrchestrator?.statisticsOwner }) }
    val drillRecordDetailViewModel = remember { DrillRecordDetailViewModel(drillRepository) }

    // リーク厳禁: 画面（ComposeUIViewController）が破棄されるタイミングで検討エンジンを解放する。
    DisposableEffect(controller) {
        onDispose { controller.dispose() }
    }

    // Swift側 UIDocumentPickerViewController の選択結果を受け取り、
    // KIF取込フロー（IosMainController.handleFileImport）へ渡す。
    LaunchedEffect(controller) {
        IosFileImportBridge.result.collect { picked ->
            controller.handleFileImport(picked.fileName, picked.text)
        }
    }

    val pendingSharedKif by IosShareImportBridge.pending.collectAsState()
    LaunchedEffect(controller, pendingSharedKif) {
        val payload = pendingSharedKif ?: return@LaunchedEffect
        if (IosShareImportBridge.consume(payload)) {
            controller.handleShareImport(payload.fileName, payload.text)
        }
    }

    // Why not 同意ゲート通過後の条件を明示的に確認する: DemoAppはshowConsent=falseの時だけ
    // 組み立てられるため、ここに置くだけで自然に満たせる。
    LaunchedEffect(controller) {
        controller.resumeIfPending()
    }

    val tabOwner = supabaseServices?.authRepository?.currentUser?.collectAsState()?.value?.id
    supabaseServices?.uploadOrchestrator?.let { sync ->
        StatisticsSyncDialog(sync) { controller.reloadHome() }
    }
    LaunchedEffect(tabOwner) {
        controller.reloadHome()
        if (route is DemoRoute.StrengthDetail || route is DemoRoute.OpeningRecord) route = DemoRoute.Home
        rootNavigation = rootNavigation.consumeCompletion()
        controller.backgroundCompletedGame.value = null
    }
    suspend fun refreshStrengthRoute(current: DemoRoute, updatedRoute: (StrengthDetailData) -> DemoRoute) {
        val sync = supabaseServices?.uploadOrchestrator ?: return
        if (tabOwner == null) return
        kotlinx.coroutines.withContext(dev.miyado.shogisupplement.ui.common.defaultIoDispatcher) {
            sync.syncStatistics()
        }
        val updated = strengthDetailViewModel.loadStrengthDetail()
        if (route == current && sync.statisticsOwner == tabOwner) {
            route = updated?.let(updatedRoute) ?: DemoRoute.Home
        }
    }
    val backgroundCompletedGame by controller.backgroundCompletedGame.collectAsState()
    LaunchedEffect(backgroundCompletedGame) {
        backgroundCompletedGame?.let { rootNavigation = rootNavigation.completed(it, false) }
    }
    val homeData by controller.homeData.collectAsState()
    val importState by controller.importState.collectAsState()
    val importStep by controller.kifImport.step.collectAsState()
    // ホームの解析中カード用。importStateとは別軸（dismissでImportStateが消えても
    // レジストリ側は生き続ける）ため、ここは直接購読する。
    val analyzingSessions by InProgressAnalysisRegistry.shared.sessions.collectAsState()

    // 解析完了 → 解析した棋譜のレポート画面へ遷移（androidApp と同じ挙動）。
    val completedAnalysis by controller.completedAnalysis.collectAsState()
    LaunchedEffect(completedAnalysis) {
        completedAnalysis?.let { completed ->
            if (controller.consumeCompletedAnalysis(completed)) {
                route = DemoRoute.Report(completed.gameId, justCompleted = completed.justCompleted)
            }
        }
    }

    // 取込フローが完了(Idle)に戻ったタイミングでホームへ復帰する
    // （Analyzing/SideConfirm/Error 中は現在のルートを維持し、ダイアログ/進捗画面を重ねて出す）。

    when (val step = importStep) {
        is KifImportController.Step.RatingSetup -> {
            // アカウント名未設定の初回取込: 先に棋力設定。キャンセルは取込フローごと中止する。
            RatingSettingsDialog(
                savedService = controller.getRatingSettings().service,
                savedRatingRaw = controller.getRatingSettings().ratingRaw,
                savedRatingRule = controller.getRatingSettings().ratingRule,
                savedServiceAccounts = controller.getAllServiceAccounts(),
                savedServiceRanks = controller.getAllServiceRanks(),
                onConfirm = { service, ratingRaw, ratingRule, serviceAccountsNew, ranks ->
                    controller.kifImport.completeRatingSetup(
                        service,
                        ratingRaw,
                        ratingRule,
                        serviceAccountsNew,
                        ranks,
                    )
                },
                onDismiss = { controller.kifImport.dismiss() },
            )
        }
        is KifImportController.Step.SideConfirm -> {
            UserSideSimpleDialog(
                senteName = step.kif.senteName,
                goteName = step.kif.goteName,
                suggestedSide = step.suggestion.side,
                showSkipOption = step.suggestion.matchedByAccount,
                onConfirm = { side, skipNext -> controller.kifImport.confirmSide(side, skipNext) },
                onDismiss = { controller.kifImport.dismiss() },
            )
        }
        is KifImportController.Step.AccountCreationConfirm -> {
            AlertDialog(
                onDismissRequest = { controller.kifImport.dismiss() },
                title = { Text(stringResource(Res.string.import_account_notice_title)) },
                text = { Text(UiStrings.IMPORT_ACCOUNT_NOTICE_BODY) },
                confirmButton = {
                    TextButton(onClick = { controller.confirmAccountCreation() }) {
                        Text(stringResource(Res.string.import_account_notice_continue))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { controller.kifImport.declineAccount() }) {
                        Text(stringResource(Res.string.import_account_notice_decline))
                    }
                },
            )
        }
        is KifImportController.Step.Failed -> {
            ImportErrorDialog(
                title = when (step.origin) {
                    KifOrigin.FILE -> stringResource(Res.string.kif_source_file)
                    KifOrigin.SHARE -> stringResource(Res.string.kif_source_share)
                    else -> stringResource(Res.string.kif_source_clipboard)
                },
                message = step.message,
                onDismiss = { controller.kifImport.dismiss() },
            )
        }
        else -> {}
    }

    (importState as? IosMainController.ImportState.Error)?.let { error ->
        ImportErrorDialog(
            title = stringResource(Res.string.kif_source_clipboard),
            message = error.message,
            onDismiss = { controller.dismissAnalysisError() },
        )
    }

    // 「棋譜を追加する」タップ後、ファイル/クリップボードの選択ダイアログ。
    val analytics = LocalAnalyticsTracker.current
    val currentScreenName = route.destination.name.lowercase()
    LaunchedEffect(currentScreenName) {
        analytics.track(AnalyticsEvent.ScreenViewed(currentScreenName))
    }
    if (showKifSourceDialog) {
        KifSourceDialog(
            onPickFile = {
                showKifSourceDialog = false
                analytics.track(AnalyticsEvent.ActionPerformed("select_kifu_source", currentScreenName, "file"))
                IosFileImportBridge.requestOpenFilePicker()
            },
            onPickClipboard = {
                showKifSourceDialog = false
                analytics.track(AnalyticsEvent.ActionPerformed("select_kifu_source", currentScreenName, "clipboard"))
                controller.handleClipboardImport()
            },
            onPickManual = {
                showKifSourceDialog = false
                analytics.track(AnalyticsEvent.ActionPerformed("select_kifu_source", currentScreenName, "manual"))
                navigate(DemoRoute.ManualKifu)
            },
            onDismiss = { showKifSourceDialog = false },
        )
    }

    val analyzingState = importState as? IosMainController.ImportState.Analyzing
    LaunchedEffect(analyzingState != null) {
        if (analyzingState != null) {
            analytics.track(AnalyticsEvent.ScreenViewed("analyzing_report"))
        }
    }

    if (analyzingState != null) {
        AnalyzingReportScreen(
            titleHint = analyzingState.fileName,
            moves = analyzingState.moves,
            userSide = analyzingState.userSide,
            progressive = analyzingState.progressive,
            // 手動棋譜入力から解析中に入った場合、routeがDemoRoute.ManualKifuのまま
            // 更新されていないため、ここで明示的にHomeへ戻す（route=Homeからの入場では無害）。
            onBack = {
                controller.leaveAnalyzingView()
                route = rootRoute(rootNavigation.selected.destination)
            },
        )
        return
    }

    dev.miyado.shogisupplement.ui.navigation.RootTabShell(
        selected = rootNavigation.selected, visible = rootNavigation.showsTabs(route.destination),
        holder = tabStateHolder,
        emptyHome = route == DemoRoute.Home && homeData?.games?.isEmpty() == true && analyzingSessions.isEmpty(),
        onResumeAnalysis = controller::resumeAnalyzing,
        onAddGame = {
            analytics.track(AnalyticsEvent.ActionPerformed("open_kifu_source", currentScreenName, "tab_bar"))
            showKifSourceDialog = true
        },
        completed = rootNavigation.completedGameId != null,
        onOpenCompleted = {
            rootNavigation.completedGameId?.let { navigate(DemoRoute.Report(it)) }
            rootNavigation = rootNavigation.consumeCompletion()
            controller.backgroundCompletedGame.value = null
        }, screenKey = route.destination.name, onSelect = {
            if (it != rootNavigation.selected) {
                analytics.track(AnalyticsEvent.TabSelected("root", it.name.lowercase()))
            }
            navigate(rootRoute(it.destination))
        },
    ) {
    when (val r = route) {
        DemoRoute.Home -> {
            val data = homeData
            if (data == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                val labelOwner = supabaseServices?.authRepository?.currentUser?.collectAsState()?.value?.id
                val labelRepo = remember { DatabaseFactory.repertoireRepository() }
                val labelSync = remember(supabaseServices) { supabaseServices?.let { srv ->
                    dev.miyado.shogisupplement.repertoire.RepertoireSync(labelRepo, srv.repertoireRemote) { srv.authRepository.currentUser.value?.id }
                } }
                val labelledHomeGames = dev.miyado.shogisupplement.ui.repertoire.rememberLabelledGames(data.games, labelRepo, labelOwner, labelSync)
                HomeScreen(
                    pastGames = labelledHomeGames,
                    announcement = controller.announcements.visible.collectAsState().value,
                    onDismissAnnouncement = controller.announcements::dismiss,
                    strengthCard = data.strengthCard,
                    todaysDrillHint = data.todaysDrillHint,
                    drillRecordCard = data.drillRecordCard,
                    analyzingSessions = analyzingSessions.values.toList(),
                    onOpenKif = {
                        analytics.track(AnalyticsEvent.ActionPerformed("open_kifu_source", "home", "home_cta"))
                        showKifSourceDialog = true
                    },
                    onGameClick = { game -> navigate(DemoRoute.Report(game.id)) },
                    onAnalyzingClick = { session -> controller.resumeAnalyzing(session.id) },
                    onStartDrill = {
                        analytics.track(AnalyticsEvent.ActionPerformed("start_drill", "home", "normal"))
                        navigate(DemoRoute.Drill())
                    },
                    onStartMateDrill = {
                        analytics.track(AnalyticsEvent.ActionPerformed("start_drill", "home", "mate"))
                        navigate(DemoRoute.Drill(DrillMode.MATE))
                    },
                    onOpenSettings = { navigate(DemoRoute.Settings) },
                    onOpenRepertoire = { navigate(DemoRoute.Repertoire) },
                    onViewAllGames = { navigate(DemoRoute.GameList) },
                    onOpenStrengthHelp = { openUrl(IOS_HELP_STRENGTH_URL) },
                    onOpenDrillRecordDetail = {
                        scope.launch {
                            drillRecordDetailViewModel.loadDrillRecordDetail()?.let {
                                navigate(DemoRoute.DrillRecordDetail(it))
                            }
                        }
                    },
                    onOpenStrengthDetail = {
                        scope.launch {
                            strengthDetailViewModel.loadStrengthDetail()?.let { navigate(DemoRoute.StrengthDetail(it)) }
                        }
                    },
                )
            }
        }
        DemoRoute.Repertoire -> {
            val repo = remember { DatabaseFactory.repertoireRepository() }
            val gameRepo = remember { DatabaseFactory.gameRepository() }
            val owner = supabaseServices?.authRepository?.currentUser?.collectAsState()?.value?.id
            val sync = remember(supabaseServices) { supabaseServices?.let { services ->
                dev.miyado.shogisupplement.repertoire.RepertoireSync(repo, services.repertoireRemote) {
                    services.authRepository.currentUser.value?.id
                }
            } }
            var repertoireGames by remember { mutableStateOf<List<dev.miyado.shogisupplement.db.GameRecord>?>(null) }
            LaunchedEffect(Unit) {
                repertoireGames = kotlinx.coroutines.withContext(dev.miyado.shogisupplement.ui.common.defaultIoDispatcher) {
                    gameRepo.getAllGames().map { it.forRepertoire() }
                }
            }
            dev.miyado.shogisupplement.ui.repertoire.RepertoireScreen(
                repo,
                owner,
                sync,
                controller::createRepertoireEngine,
                onBack = { navigate(DemoRoute.Home, NavigationEvent.Back) },
                evalDisplay = controller.evalDisplay.collectAsState().value,
                games = repertoireGames,
                onOpenGame = { gameId, ply ->
                    navigate(DemoRoute.Report(gameId, initialPlyIndex = ply, returnToRepertoire = true))
                },
                liveStudy = remember { KuroganeAnalysisBridge.liveStudy() },
            )
        }
        DemoRoute.ManualKifu -> {
            // route切替をsave直後ではなく保存確定後（Analyzing/Reportへの遷移）に遅らせる
            // （直後に切り替えると、「自分の側」キャンセル時に入力を復元する手段がなくなるため）。
            ManualKifuScreen(
                onClose = { navigate(DemoRoute.Home, NavigationEvent.Back) },
                onSave = { draft ->
                    controller.beginManualImport(draft.toKifText())
                },
            )
        }
        is DemoRoute.DrillRecordDetail -> {
            DrillRecordDetailScreen(data = r.data, onBack = { navigate(DemoRoute.Home, NavigationEvent.Back) }, onShare = { shareCurrentScreen(shareTitle) })
        }
        is DemoRoute.StrengthDetail -> {
            // 対局サービスの編集ダイアログはこの画面専用（Settings画面の棋力入力は廃止済み）。
            var showEditDialog by remember { mutableStateOf(false) }
            if (showEditDialog) {
                RatingSettingsDialog(
                    savedService = controller.getRatingSettings().service,
                    savedRatingRaw = controller.getRatingSettings().ratingRaw,
                    savedRatingRule = controller.getRatingSettings().ratingRule,
                    savedServiceAccounts = controller.getAllServiceAccounts(),
                    savedServiceRanks = controller.getAllServiceRanks(),
                    onConfirm = { service, ratingRaw, ratingRule, serviceAccountsNew, ranks ->
                        controller.saveRatingSettings(service, ratingRaw, ratingRule, serviceAccountsNew, ranks)
                        showEditDialog = false
                        scope.launch {
                            strengthDetailViewModel.loadStrengthDetail()?.let { route = DemoRoute.StrengthDetail(it) }
                        }
                    },
                    onDismiss = { showEditDialog = false },
                )
            }
            LaunchedEffect(tabOwner) { refreshStrengthRoute(r) { DemoRoute.StrengthDetail(it) } }
            EstimatedStrengthDetailScreen(
                data = r.data,
                onBack = { navigate(DemoRoute.Home, NavigationEvent.Back) },
                onEditAccounts = { showEditDialog = true },
                onShare = { shareCurrentScreen(shareTitle) },
                onOpenOpeningRecord = { navigate(DemoRoute.OpeningRecord(r.data)) },
            )
        }
        is DemoRoute.OpeningRecord -> {
            LaunchedEffect(tabOwner) { refreshStrengthRoute(r) { DemoRoute.OpeningRecord(it) } }
            OpeningRecordScreen(
                games = r.data.openingGames,
                owner = r.data.owner,
                onBack = { navigate(DemoRoute.StrengthDetail(r.data), NavigationEvent.Back) },
                onShare = { shareCurrentScreen(shareTitle) },
            )
        }
        is DemoRoute.Report -> {
            IosReportScreenHost(
                services = supabaseServices,
                gameId = r.gameId,
                justCompleted = r.justCompleted,
                initialPlyIndex = r.initialPlyIndex,
                controller = controller,
                onBack = { navigate(if (r.returnToRepertoire) DemoRoute.Repertoire else DemoRoute.Home, NavigationEvent.Back) },
                onShare = { shareCurrentScreen(shareTitle) },
                onShareGameUrl = { url -> shareCurrentScreen(shareTitle, url) },
            )
        }
        is DemoRoute.Drill -> {
            IosDrillScreen(
                mode = r.mode,
                authRepository = supabaseServices?.authRepository,
                analysisBaseUrl = analysisBaseUrl,
                services = supabaseServices,
                onBack = {
                    navigate(DemoRoute.Home, NavigationEvent.Back)
                    controller.reloadHome()
                },
            )
        }
        DemoRoute.Settings -> {
            IosSettingsScreenHost(
                controller = controller,
                onBack = { navigate(DemoRoute.Home, NavigationEvent.Back) },
                onOpenLicenses = { navigate(DemoRoute.Licenses) },
                onOpenAccount = if (supabaseServices != null) {
                    { navigate(DemoRoute.Account) }
                } else {
                    null
                },
                onOpenTransferCode = if (supabaseServices != null) {
                    { navigate(DemoRoute.TransferCode) }
                } else {
                    null
                },
                // Kotlin/NativeにBuildConfig相当が無いため、DEBUGビルド判定はPlatform.isDebugBinaryで行う。
                onOpenDebug = if (Platform.isDebugBinary) {
                    { navigate(DemoRoute.Debug) }
                } else {
                    null
                },
                services = supabaseServices,
                analysisBaseUrl = analysisBaseUrl,
                onRestoreSuccess = { navigate(DemoRoute.GameRestore, NavigationEvent.RestoreAuthenticated) },
            )
        }
        DemoRoute.Debug -> {
            IosDebugScreenHost(
                onBack = { navigate(DemoRoute.Settings, NavigationEvent.Back) },
                gameRepository = gameRepository,
                services = supabaseServices,
            )
        }
        DemoRoute.Licenses -> {
            val libraries = remember { loadBundledLibraries() }
            LicenseInfoScreen(
                libraries = libraries,
                onBack = { navigate(DemoRoute.Settings, NavigationEvent.Back) },
                onOpenSourceRepo = { openUrl(IOS_SOURCE_REPO_URL) },
                kuroganeBundled = KuroganeAnalysisBridge.open != null,
            )
        }
        DemoRoute.Account -> {
            val services = supabaseServices
            if (services == null) {
                // 設定なしでこのルートには到達しない（導線自体が非表示）が、念のため戻す。
                navigate(DemoRoute.Settings, NavigationEvent.Back)
            } else {
                IosAccountScreenHost(
                    services = services,
                    gameRepository = gameRepository,
                    settingsRepository = settingsRepository,
                    onBack = { navigate(DemoRoute.Settings, NavigationEvent.Back) },
                )
            }
        }
        DemoRoute.TransferCode -> {
            val services = supabaseServices
            if (services == null) {
                // 設定なしでこのルートには到達しない（導線自体が非表示）が、念のため戻す。
                navigate(DemoRoute.Settings, NavigationEvent.Back)
            } else {
                IosTransferCodeScreenHost(
                    services = services,
                    onBack = { navigate(DemoRoute.Settings, NavigationEvent.Back) },
                )
            }
        }
        DemoRoute.GameList -> {
            IosGameListScreenHost(
                repository = gameRepository,
                services = supabaseServices,
                settingsRepository = settingsRepository,
                controller = controller,
                session = gameListSession,
                onBack = { navigate(DemoRoute.Home, NavigationEvent.Back) },
                onGameClick = { game -> navigate(DemoRoute.Report(game.id)) },
                onAddGame = {
                    analytics.track(AnalyticsEvent.ActionPerformed("open_kifu_source", currentScreenName, "list_cta"))
                    showKifSourceDialog = true
                },
            )
        }
        DemoRoute.GameRestore -> {
            val services = supabaseServices
            if (services == null) {
                // 設定なしでこのルートには到達しない（引き継ぎコード自体がSupabase設定必須）が、
                // 念のため戻す。
                navigate(DemoRoute.Home, NavigationEvent.Back)
            } else {
                IosGameRestoreScreenHost(
                    services = services,
                    controller = controller,
                    onFinish = {
                        navigate(DemoRoute.Home, NavigationEvent.Back)
                        controller.reloadHome()
                    },
                )
            }
        }
    }
}
}

/**
 * 棋譜一覧画面。androidApp の MainUiState.GameList と同じ配線:
 * 未アップロード件数はログイン中のみ表示し、一括アップロード導線を持つ。
 */
@Composable
private fun IosGameListScreenHost(
    repository: GameRepository,
    services: SupabaseServices?,
    settingsRepository: SettingsRepository,
    controller: IosMainController,
    session: dev.miyado.shogisupplement.ui.gamelist.GameListSession,
    onBack: () -> Unit,
    onGameClick: (GameRecord) -> Unit,
    onAddGame: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var dataRevision by remember { mutableStateOf(0L) }
    val isLoggedIn = services?.authRepository?.currentUser?.value != null
    var pendingUploadCount by remember {
        mutableStateOf(if (isLoggedIn) repository.gameListQueries!!.pendingUploadCount() else 0)
    }
    var isUploading by remember { mutableStateOf(false) }
    var uploadResult by remember { mutableStateOf<String?>(null) }
    var savedFilters by remember { mutableStateOf(settingsRepository.getSavedGameFilters()) }

    val labelOwner = services?.authRepository?.currentUser?.collectAsState()?.value?.id
    LaunchedEffect(labelOwner) {
        if (labelOwner != null && services != null) {
            try {
                dev.miyado.shogisupplement.repertoire.RepertoireSync(DatabaseFactory.repertoireRepository(), services.repertoireRemote) {
                    services.authRepository.currentUser.value?.id
                }.synchronize()
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { }
        }
        dataRevision++
    }
    GameListScreen(
        games = emptyList(),
        queries = repository.gameListQueries,
        session = session,
        labelOwner = labelOwner,
        dataRevision = dataRevision,
        onAddGame = onAddGame,
        pendingUploadCount = pendingUploadCount,
        isUploading = isUploading,
        uploadResult = uploadResult,
        savedFilters = savedFilters,
        onSaveFilter = { filter ->
            settingsRepository.saveGameFilter(filter)
            savedFilters = settingsRepository.getSavedGameFilters()
        },
        onDeleteSavedFilter = { name ->
            settingsRepository.deleteGameFilter(name)
            savedFilters = settingsRepository.getSavedGameFilters()
        },
        onBack = null,
        onGameClick = onGameClick,
        onDeleteGame = { game, deleteServer, onResult ->
            scope.launch {
                val outcome = controller.deleteGame(game, deleteServer)
                if (outcome == DeleteGameOutcome.Success) {
                    // ホーム側の再読込完了を待ってからonResultを返す（連続削除時、投げっぱなしだと
                    // 完了順序が保証されず、削除済みの棋譜がホームに残って見えることがある）。
                    dataRevision++
                    pendingUploadCount = if (isLoggedIn) repository.gameListQueries!!.pendingUploadCount() else 0
                    controller.reloadHomeAndWait()
                }
                onResult(outcome)
            }
        },
        onUpload = {
            val orchestrator = services?.uploadOrchestrator
            if (orchestrator != null && !isUploading) {
                isUploading = true
                uploadResult = null
                scope.launch {
                    val result = orchestrator.uploadAll()
                    dataRevision++
                    pendingUploadCount = repository.gameListQueries!!.pendingUploadCount()
                    isUploading = false
                    uploadResult = result.resultMessage()
                }
            }
        },
    )
}

/**
 * 「棋譜を追加する」タップ直後の取込元選択ダイアログ。
 * Android の KifImportFlow.kt（ModalBottomSheet）の iOS 簡易版。シートではなく
 * シンプルな2択ダイアログにしている。
 */
@Composable
private fun KifSourceDialog(
    onPickFile: () -> Unit,
    onPickClipboard: () -> Unit,
    onPickManual: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.kif_source_title)) },
        text = {
            Column {
                KifSourceOptionRow(stringResource(Res.string.kif_source_file), onPickFile)
                KifSourceOptionRow(stringResource(Res.string.kif_source_clipboard), onPickClipboard)
                KifSourceOptionRow(stringResource(Res.string.kif_source_manual), onPickManual)
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.cancel))
            }
        },
    )
}

@Composable
private fun KifSourceOptionRow(label: String, onClick: () -> Unit) {
    Text(
        text = label,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
    )
}

/** アカウント名一致時だけ、次回から先後確認を省略できる。 */
@Composable
private fun UserSideSimpleDialog(
    senteName: String?,
    goteName: String?,
    suggestedSide: String?,
    showSkipOption: Boolean,
    onConfirm: (userSide: String, skipNext: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var userSide by remember { mutableStateOf(suggestedSide) }
    var skipNext by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.side_dialog_title)) },
        text = {
            Column {
                if (senteName != null || goteName != null) {
                    Text(
                        UiStrings.playersLine(senteName, goteName),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                UserSideOptionRow(
                    selected = userSide == "sente",
                    label = UiStrings.sideSente(senteName),
                    onClick = { userSide = "sente" },
                )
                UserSideOptionRow(
                    selected = userSide == "gote",
                    label = UiStrings.sideGote(goteName),
                    onClick = { userSide = "gote" },
                )
                if (showSkipOption) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { skipNext = !skipNext },
                    ) {
                        Checkbox(checked = skipNext, onCheckedChange = { skipNext = it })
                        Text(
                            stringResource(Res.string.skip_side_confirm_checkbox),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { userSide?.let { onConfirm(it, skipNext) } },
                enabled = userSide != null,
            ) {
                Text(stringResource(Res.string.start_analysis))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.cancel))
            }
        },
    )
}

@Composable
private fun UserSideOptionRow(selected: Boolean, label: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label)
    }
}

@Composable
private fun IosReportScreenHost(
    services: SupabaseServices?,
    gameId: Long,
    controller: IosMainController,
    onBack: () -> Unit,
    justCompleted: Boolean = false,
    initialPlyIndex: Int = 0,
    onShare: () -> Unit = {},
    onShareGameUrl: (String) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var report by remember(gameId) { mutableStateOf<ReportScreenState?>(null) }
    var loaded by remember(gameId) { mutableStateOf(false) }

    LaunchedEffect(gameId) {
        report = controller.loadReport(gameId).toScreenState()
        loaded = true
    }

    val current = report
    val g = current?.game
    if (!loaded || current == null || g == null) {
        // 削除直後の一覧再訪等でgameIdがDBに存在しない場合、g==nullのまま固定されスピナーが
        // 永久に残るためここで離脱する。
        if (loaded && g == null) {
            LaunchedEffect(gameId) { onBack() }
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val evalDisplay by controller.evalDisplay.collectAsState()
    val pvExtState by controller.pvExtState.collectAsState()
    val studyState by controller.studyState.collectAsState()
    val repertoireRepo = remember { DatabaseFactory.repertoireRepository() }
    val repertoireOwner = services?.authRepository?.currentUser?.collectAsState()?.value?.id
    val repertoireSync = remember(services) {
        services?.let { svc ->
            dev.miyado.shogisupplement.repertoire.RepertoireSync(repertoireRepo, svc.repertoireRemote) {
                svc.authRepository.currentUser.value?.id
            }
        }
    }

    ReportScreen(
        game = g,
        reports = current.reports,
        flip = current.flip,
        strengthDisplayText = current.strengthDisplayText,
        evalDisplay = evalDisplay,
        positionEvals = current.positionEvals,
        matchRateDisplayText = current.matchRateDisplayText,
        blunderRateDisplayText = current.blunderRateDisplayText,
        analysisPending = g.analysisStatus == GameAnalysisStatus.PENDING,
        onAnalyze = { controller.analyzeStoredGame(g) },
        onReanalyze = { controller.analyzeStoredGame(g, forceReanalysis = true) },
        hasUnsavedStudy = controller::hasUnsavedStudy,
        onDeleteGame = { deleteServer, onResult ->
            scope.launch {
                val outcome = controller.deleteGame(g, deleteServer)
                onResult(outcome)
                if (outcome == DeleteGameOutcome.Success) {
                    controller.reloadHome()
                    onBack()
                }
            }
        },
        onUpdatePlayers = { senteName, goteName ->
            scope.launch {
                controller.updateGamePlayers(g.id, senteName, goteName)
                // 反映時点の状態から作る。合成時の値を握ると、別の更新と重なって巻き戻る。
                report = report?.let { it.copy(game = it.game.copy(senteName = senteName, goteName = goteName)) }
                controller.reloadHome()
            }
        },
        justCompleted = justCompleted,
        initialPlyIndex = initialPlyIndex,
        onBack = onBack,
        pvExtState = pvExtState,
        // iOSは読み筋延長のUI導線を非表示にする（決定済み・機能自体は消さない。Androidは不変）。
        pvExtensionEnabled = false,
        onExtendBestPv = { blunderId, sfenAtEnd, currentPv ->
            controller.extendBestPv(blunderId, sfenAtEnd, currentPv) { id, newPv ->
                report = report?.let {
                    it.copy(reports = it.reports.map { r -> if (r.id == id) r.copy(bestPv = newPv) else r })
                }
            }
        },
        studyState = studyState,
        onStartStudy = { baseSfen, sFlip, originIsBestPv, originPlyIndex, originSelectedIdx, originAbsolutePly, origin, tappedSquare, tappedHandPieceType ->
            controller.startStudy(
                baseSfen, sFlip, originIsBestPv, originPlyIndex,
                originSelectedIdx, originAbsolutePly, origin, tappedSquare, tappedHandPieceType,
            )
        },
        onStudySquareTapped = { sq -> controller.onStudySquareTapped(sq) },
        onStudyHandPieceTapped = { pt -> controller.onStudyHandPieceTapped(pt) },
        onStudyPromoteDecision = { promote -> controller.onStudyPromoteDecision(promote) },
        onStudyStepBack = { controller.studyStepBack() },
        onStudyResetToStart = { controller.studyResetToStart() },
        onStudyEnd = { controller.endStudy() },
        onSaveStudy = controller::saveStudy,
        onDeleteStudyBranch = controller::deleteStudyBranch,
        studyAnalysisAvailability = controller::studyAnalysisAvailability,
        onStudyChipTapped = { depth -> controller.onStudyChipTapped(depth) },
        onStudyBranchChipTapped = { depth -> controller.onStudyBranchChipTapped(depth) },
        onStudyBranchPopupDismiss = { controller.onStudyBranchPopupDismiss() },
        onStudyBranchOptionSelected = { depth, moveUsi -> controller.onStudyBranchOptionSelected(depth, moveUsi) },
        onStudyAutoAnalyze = { controller.onStudyAutoAnalyze() },
        onStudyPanelVisibilityChanged = controller::onStudyPanelVisibilityChanged,
        onStudyAnalyze = { controller.onStudyAnalyze() },
        onStudyCandidateSelected = { moveUsi -> controller.onStudyCandidateSelected(moveUsi) },
        // KIFコピー（トップバー⧉アイコン）。iOSはクリップボードへ直接書き込む
        // （Android版 ReportHost.kt の ClipboardManager 相当・snackbar表示は ReportScreen 側）。
        onCopyKif = { kifText -> UIPasteboard.generalPasteboard.string = controller.savedKifForExport(g.id) ?: kifText },
        onShare = onShare,
        gameShareService = controller.gameShareService,
        onShareGameUrl = onShareGameUrl,
        repertoireRepository = repertoireRepo,
        repertoireOwner = repertoireOwner,
        repertoireSync = repertoireSync,
    )
}

/**
 * ドリル画面。androidApp の DrillScreenHost.DrillScreen と同じ構成で、
 * KMP版 DrillViewModel（:ui commonMain・実DB・実エンジン）を駆動する。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IosDrillScreen(
    mode: DrillMode = DrillMode.NORMAL,
    onBack: () -> Unit,
    authRepository: AuthRepository? = null,
    analysisBaseUrl: String? = null,
    services: SupabaseServices? = null,
) {
    val vm = remember(authRepository, analysisBaseUrl, services, mode) {
        DrillDemoFactory.create(
            mode = mode,
            authRepository = authRepository,
            analysisBaseUrl = analysisBaseUrl,
            drillAttemptSync = services?.uploadOrchestrator,
        )
    }
    val state by vm.state.collectAsState()
    val evalDisplay by vm.evalDisplay.collectAsState()
    val pvExtState by vm.pvExtState.collectAsState()
    val studyState by vm.studyState.collectAsState()
    // 画面を離れるときは検討を畳む（ViewModelは画面より長く生きる）。
    val leave = { vm.endStudy(); onBack() }

    DisposableEffect(vm) {
        vm.setTimerPaused(
            UIApplication.sharedApplication.applicationState !=
                platform.UIKit.UIApplicationState.UIApplicationStateActive,
        )
        val center = platform.Foundation.NSNotificationCenter.defaultCenter
        val resignObserver = center.addObserverForName(
            name = platform.UIKit.UIApplicationWillResignActiveNotification,
            `object` = null,
            queue = null,
        ) { _ -> vm.setTimerPaused(true) }
        val activeObserver = center.addObserverForName(
            name = platform.UIKit.UIApplicationDidBecomeActiveNotification,
            `object` = null,
            queue = null,
        ) { _ -> vm.setTimerPaused(false) }
        onDispose {
            center.removeObserver(resignObserver)
            center.removeObserver(activeObserver)
            vm.setTimerPaused(true)
            dev.miyado.shogisupplement.engine.WasmStudyBridge.releaseHandler?.invoke()
        }
    }

    Scaffold(contentWindowInsets = thinTopBarScaffoldInsets()) { padding ->
        val bottomContentPadding = padding.calculateBottomPadding()
        Column(modifier = Modifier.fillMaxSize().scaffoldTopAndSides(padding)) {
            ShogiThinTopBar(title = stringResource(if (mode == DrillMode.MATE) Res.string.drill_mate_title else Res.string.drill_title), onBack = leave)
            when (val s = state) {
                is DrillUiState.Loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                is DrillUiState.NoCandidates -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(stringResource(if (mode == DrillMode.MATE) Res.string.drill_mate_empty_title else Res.string.drill_empty_title), style = MaterialTheme.typography.titleMedium)
                    }
                }
                is DrillUiState.Question -> {
                    DrillQuestionContent(
                        state = s,
                        onSquareTapped = vm::onSquareTapped,
                        onHandPieceTapped = vm::onHandPieceTapped,
                        onPromoteDecision = vm::onPromoteDecision,
                        onSurrender = vm::onSurrender,
                        onUndoMove = vm::undoLastMove,
                        onResetMoves = vm::resetMoves,
                        onSubmitAnswer = vm::submitAnswer,
                        bottomContentPadding = bottomContentPadding,
                    )
                }
                is DrillUiState.Result -> {
                    DrillResultContent(
                        result = s.drillResult,
                        blunder = s.blunder,
                        sfenBefore = s.sfenBefore,
                        flip = s.flip,
                        readPv = s.readPv,
                        evalDisplay = evalDisplay,
                        pvExtState = pvExtState,
                        onExtendBestPv = vm::extendBestPv,
                        onExtendUserLine = vm::extendUserLine,
                        userLineExtension = s.userLineExtension,
                        studyState = studyState,
                        study = vm.studyController,
                        onNext = vm::loadNextQuestion,
                        onBack = leave,
                        bottomContentPadding = bottomContentPadding,
                        elapsedMs = s.elapsedMs,
                    )
                }
            }
        }
    }
}

/** オプションの遷移コールバックがnullなら対応する設定行を表示しない。 */
@Composable
private fun IosSettingsScreenHost(
    controller: IosMainController,
    onBack: () -> Unit,
    onOpenLicenses: () -> Unit,
    onOpenAccount: (() -> Unit)?,
    onOpenTransferCode: (() -> Unit)? = null,
    onOpenDebug: (() -> Unit)? = null,
    /** 引き継ぎコード入力ダイアログの配線用。null（Supabase未設定ビルド）なら行ごと非表示。 */
    services: SupabaseServices? = null,
    analysisBaseUrl: String? = null,
    /** 引き継ぎコード復元成功後の遷移先（棋譜ダウンロード復元画面）。 */
    onRestoreSuccess: () -> Unit = {},
) {
    val themeMode by controller.themeMode.collectAsState()
    val boardStyle by controller.boardStyle.collectAsState()
    val evalDisplay by controller.evalDisplay.collectAsState()
    val skipSideConfirm by controller.skipSideConfirm.collectAsState()
    val analyticsEnabled by controller.analyticsEnabled.collectAsState()
    var showTransferCodeInput by remember { mutableStateOf(false) }
    val versionName = remember {
        (NSBundle.mainBundle.infoDictionary?.get("CFBundleShortVersionString") as? String) ?: "-"
    }

    if (showTransferCodeInput && services != null && analysisBaseUrl != null) {
        IosTransferCodeInputHost(
            services = services,
            settingsRepository = controller.settings,
            analysisBaseUrl = analysisBaseUrl,
            onDismiss = { showTransferCodeInput = false },
            onRestoreSuccess = {
                showTransferCodeInput = false
                onRestoreSuccess()
            },
        )
    }

    val accountDeclined = controller.isAccountDeclined()

    SettingsScreen(
        versionName = versionName,
        themeMode = themeMode,
        boardStyle = boardStyle,
        evalDisplay = evalDisplay,
        onBack = onBack,
        onOpenAccount = onOpenAccount,
        onOpenTransferCode = onOpenTransferCode,
        onOpenTransferCodeInput = if (services != null && analysisBaseUrl != null) {
            { showTransferCodeInput = true }
        } else {
            null
        },
        onCreateAccount = if (accountDeclined) onOpenAccount else null,
        onThemeChange = { mode -> controller.saveThemeMode(mode) },
        onBoardStyleChange = { style -> controller.saveBoardStyle(style) },
        onEvalDisplayChange = { mode -> controller.saveEvalDisplay(mode) },
        skipSideConfirm = skipSideConfirm,
        onSkipSideConfirmChange = { skip -> controller.saveSkipSideConfirm(skip) },
        analyticsEnabled = analyticsEnabled,
        onAnalyticsEnabledChange = { enabled -> controller.saveAnalyticsEnabled(enabled) },
        onOpenHelp = { openUrl(IOS_HELP_URL) },
        onOpenFeedback = { openUrl(IOS_FEEDBACK_URL) },
        onOpenStoreReview = { openUrl(IOS_STORE_REVIEW_URL) },
        onOpenTerms = { openUrl(IOS_TERMS_URL) },
        onOpenReleaseNotes = { openUrl(IOS_RELEASE_NOTES_URL) },
        onOpenLicenses = onOpenLicenses,
        onOpenDebug = onOpenDebug,
    )
}

/** 保存・クリア後は永続値から再計算し、楽観的な状態を表示しない。 */
@Composable
private fun IosDebugScreenHost(
    onBack: () -> Unit,
    gameRepository: GameRepository,
    services: SupabaseServices?,
) {
    var effectiveInfo by remember { mutableStateOf(WasmSiteOverrideStore.effectiveInfo()) }
    val savedInitial = remember { WasmSiteOverrideStore.savedValue() ?: "" }

    DebugScreen(
        onBack = onBack,
        backendHostInitial = DebugBackendStore.savedHost(),
        backendIsLan = DebugBackendStore.active != null,
        onSaveBackend = { host ->
            if (host == null) { DebugBackendStore.clear(); true } else DebugBackendStore.save(host)
        },
        siteBaseUrlInputInitial = savedInitial,
        effectiveSiteBaseUrl = effectiveInfo.url,
        effectiveSiteBaseUrlSource = when (effectiveInfo.source) {
            WasmSiteOverrideStore.Source.ENVIRONMENT -> stringResource(Res.string.debug_wasm_site_source_env)
            WasmSiteOverrideStore.Source.SAVED -> stringResource(Res.string.debug_wasm_site_source_saved)
            WasmSiteOverrideStore.Source.PRODUCTION -> stringResource(Res.string.debug_wasm_site_source_production)
        },
        onSave = { input ->
            val ok = WasmSiteOverrideStore.save(input)
            if (ok) effectiveInfo = WasmSiteOverrideStore.effectiveInfo()
            ok
        },
        onClear = {
            WasmSiteOverrideStore.clear()
            effectiveInfo = WasmSiteOverrideStore.effectiveInfo()
        },
        // 解析エンジンのキャッシュは消さない: 初期状態の確認を繰り返すたびに
        // 数十MBの再取得を強いるため。
        onWipeLocalData = {
            services?.authRepository?.signOut()
            services?.transferSecretStore?.clear()
            gameRepository.deleteAllLocalData()
        },
    )
}

@Composable
private fun IosAccountScreenHost(
    services: SupabaseServices,
    gameRepository: GameRepository,
    settingsRepository: SettingsRepository,
    onBack: () -> Unit,
) {
    val vm = remember {
        AccountViewModel(
            authRepository = services.authRepository,
            gameRepository = gameRepository,
            settingsRepository = settingsRepository,
            uploadOrchestrator = services.uploadOrchestrator,
        )
    }
    val state by vm.uiState.collectAsState()
    AccountScreen(
        state = state,
        onBack = onBack,
        onSignInAnonymously = vm::signInAnonymously,
        onSetAutoUpload = vm::setAutoUpload,
        onManualUpload = vm::manualUpload,
        onDeleteAccount = vm::deleteAccount,
        onOpenTerms = { openUrl(IOS_TERMS_URL) },
    )
}

/** コードは画面ごとに非同期導出するが、KeychainにSがあれば再生成しない。 */
@Composable
private fun IosTransferCodeScreenHost(
    services: SupabaseServices,
    onBack: () -> Unit,
) {
    var code by remember { mutableStateOf<String?>(null) }
    var regenerateError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(services) {
        code = services.getOrCreateTransferCode()
    }
    TransferCodeScreen(
        code = code,
        onBack = onBack,
        onCopy = { text -> UIPasteboard.generalPasteboard.string = text },
        onRegenerate = {
            scope.launch {
                // 表示を先に消す: 差し替え中に古いコードを書き写させない。
                code = null
                regenerateError = null
                val result = services.transferSecretRegistrar.rotate()
                if (result.isFailure) {
                    regenerateError = getString(Res.string.transfer_code_regenerate_failed)
                }
                code = services.getOrCreateTransferCode()
            }
        },
        regenerateError = regenerateError,
    )
}

/** 成功見出しの重複を避けるため、復元成功時は確認を挟まず復元画面へ遷移する。 */
@OptIn(ExperimentalNativeApi::class)
@Composable
private fun IosTransferCodeInputHost(
    services: SupabaseServices,
    settingsRepository: SettingsRepository,
    analysisBaseUrl: String,
    onDismiss: () -> Unit,
    onRestoreSuccess: () -> Unit,
) {
    val vm = remember(services, analysisBaseUrl) {
        TransferCodeInputViewModel(
            authRepository = services.authRepository,
            transferRestoreService = RemoteTransferRestoreService(
                baseUrl = analysisBaseUrl,
                authRepository = services.authRepository,
                transferSecretStore = services.transferSecretStore,
                settingsRepository = settingsRepository,
                platform = resolvePolicyPlatform("ios", Platform.isDebugBinary),
                appCheckTokenProvider = { if (DebugBackendStore.active == null) AppCheckTokenBridge.getToken() else null },
            ),
        )
    }
    val state by vm.uiState.collectAsState()

    LaunchedEffect(state) {
        if (state is TransferCodeInputUiState.Success) {
            onRestoreSuccess()
        }
    }

    TransferCodeInputDialog(
        state = state,
        onSubmit = vm::submit,
        onConfirm = vm::confirmRestore,
        onCancelConfirmation = vm::cancelConfirmation,
        onDismiss = {
            vm.dismissError()
            onDismiss()
        },
    )
}

@Composable
private fun IosGameRestoreScreenHost(
    services: SupabaseServices,
    controller: IosMainController,
    onFinish: () -> Unit,
) {
    val vm = remember(services) {
        GameRestoreViewModel(
            gameDownloadService = services.gameDownloadService,
            importGame = controller::importDownloadedGame,
        )
    }
    val state by vm.uiState.collectAsState()
    GameRestoreScreen(
        state = state,
        onStart = vm::startDownload,
        onRetry = vm::retry,
        onAnalyze = {
            controller.analyzePendingGames()
            onFinish()
        },
        onFinish = onFinish,
    )
}

// androidApp の LegalLinks（androidApp モジュール内・:ui からは参照不可）と同じ URL 値。
// LegalLinks.kt 自体は編集禁止対象ではないが、:ui iosMain から androidApp モジュールへは
// 依存できないため、値のみをここに複製する。
private const val IOS_TERMS_URL = "https://shogi-supplement.miyado.dev/terms.html"
private const val IOS_FEEDBACK_URL = "https://x.com/shogisupplement"
private const val IOS_HELP_URL = "https://shogi-supplement.miyado.dev/help.html"
private const val IOS_HELP_STRENGTH_URL = "$IOS_HELP_URL#strength"
private const val IOS_RELEASE_NOTES_URL = "https://shogi-supplement.miyado.dev/release-notes.html"
// LicenseInfoScreen の表示テキスト（stringResource(Res.string.license_source_url)）と同じ値。
// 実際に開くURLはプラットフォーム側のこの定数を使う（TERMS/FEEDBACKと同じ複製パターン）。
private const val IOS_SOURCE_REPO_URL = "https://github.com/hmiyado/shogi-supplement"

private fun openUrl(url: String) {
    val nsUrl = NSURL.URLWithString(url) ?: return
    UIApplication.sharedApplication.openURL(nsUrl, options = emptyMap<Any?, Any>(), completionHandler = null)
}

@OptIn(ExperimentalForeignApi::class)
private fun shareCurrentScreen(title: String, url: String? = null) {
    val scene = UIApplication.sharedApplication.connectedScenes
        .asSequence()
        .filterIsInstance<UIWindowScene>()
        .firstOrNull() ?: return
    val window = scene.windows.asSequence()
        .filterIsInstance<UIWindow>()
        .firstOrNull { it.isKeyWindow() } ?: return
    val view = window.rootViewController?.view ?: return
    val size = view.bounds.useContents { CGSizeMake(size.width, size.height) }
    UIGraphicsBeginImageContextWithOptions(size, true, 0.0)
    view.drawViewHierarchyInRect(view.bounds, afterScreenUpdates = true)
    val image = UIGraphicsGetImageFromCurrentImageContext()
    UIGraphicsEndImageContext()
    if (image == null) return
    val presenter = window.rootViewController ?: return
    val activity = UIActivityViewController(
        activityItems = listOfNotNull(ScreenshotActivityItemSource(image, title), url?.let { NSURL.URLWithString(it) }),
        applicationActivities = null,
    )
    // iPadではポップオーバーになり、表示位置がないとUIKitが例外で落とす。
    activity.popoverPresentationController?.apply {
        sourceView = view
        sourceRect = size.useContents { CGRectMake(width / 2, height / 2, 0.0, 0.0) }
        permittedArrowDirections = 0uL
    }
    presenter.presentViewController(activity, animated = true, completion = null)
}

private class ScreenshotActivityItemSource(
    private val image: UIImage,
    private val shareTitle: String,
) : NSObject(), UIActivityItemSourceProtocol {
    override fun activityViewControllerPlaceholderItem(activityViewController: UIActivityViewController): Any = image

    @ObjCSignatureOverride
    override fun activityViewController(
        activityViewController: UIActivityViewController,
        itemForActivityType: UIActivityType?,
    ): Any = image

    @ObjCSignatureOverride
    override fun activityViewController(
        activityViewController: UIActivityViewController,
        subjectForActivityType: UIActivityType?,
    ): String = shareTitle

    @Suppress("RETURN_TYPE_MISMATCH_ON_OVERRIDE")
    override fun activityViewControllerLinkMetadata(
        activityViewController: UIActivityViewController,
    ): LPLinkMetadata? = LPLinkMetadata().apply {
        title = shareTitle
    }
}

/** iOSではContextがないため同梱resourceを同期読込し、失敗時は画面を壊さずnullにする。 */
private fun loadBundledLibraries(): Libs? = runCatching {
    val json = runBlocking { Res.readBytes("files/aboutlibraries.json") }.decodeToString()
    Libs.Builder().withJson(json).build()
}.getOrNull()

@Composable
private fun ImportErrorDialog(title: String, message: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
        },
    )
}
