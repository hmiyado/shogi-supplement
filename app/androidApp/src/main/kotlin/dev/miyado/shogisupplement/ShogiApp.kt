package dev.miyado.shogisupplement

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import dev.miyado.shogisupplement.auth.AuthRepository
import dev.miyado.shogisupplement.auth.SupabaseAuthRepository
import dev.miyado.shogisupplement.crypto.AndroidTransferSecretStore
import dev.miyado.shogisupplement.crypto.TransferSecretStore
import dev.miyado.shogisupplement.db.AppDatabase
import dev.miyado.shogisupplement.gameshare.GameShareService
import dev.miyado.shogisupplement.gameshare.RemoteGameShareService
import dev.miyado.shogisupplement.policy.AppPolicyRepository
import dev.miyado.shogisupplement.policy.ForceUpdateJudge
import dev.miyado.shogisupplement.policy.ForceUpdatePolicyChecker
import dev.miyado.shogisupplement.policy.SupabasePolicyRepository
import dev.miyado.shogisupplement.policy.currentBuildNumber
import dev.miyado.shogisupplement.policy.resolvePolicyPlatform
import dev.miyado.shogisupplement.supabase.sendAppVersion
import dev.miyado.shogisupplement.upload.SupabaseUploadRepository
import dev.miyado.shogisupplement.upload.UploadOrchestrator
import dev.miyado.shogisupplement.upload.UploadRepository
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import dev.miyado.shogisupplement.announcement.AnnouncementApi
import dev.miyado.shogisupplement.announcement.Announcements
import io.ktor.client.HttpClient
import io.sentry.android.core.SentryAndroid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class ShogiApp : Application() {

    /** Auth + Postgrest を持つ共有 Supabase クライアント。 */
    val supabaseClient: SupabaseClient by lazy {
        createSupabaseClient(
            supabaseUrl = BuildConfig.SUPABASE_URL,
            supabaseKey = BuildConfig.SUPABASE_KEY,
        ) {
            install(Auth)
            install(Postgrest)
            sendAppVersion(policyPlatform)
        }
    }

    /** Debugはdev行を読み、本番行を変更せずに判定を確認する。匿名アカウントの刻印にも使う。 */
    private val policyPlatform: String = resolvePolicyPlatform("android", BuildConfig.DEBUG)

    /** 認証リポジトリのシングルトン。 */
    val authRepository: AuthRepository by lazy {
        SupabaseAuthRepository(supabaseClient, signupPlatform = policyPlatform)
    }

    /**
     * private_enc暗号化用のK_enc導出元（端末シークレットSの永続化。Android=Keystoreで
     * 包んだSharedPreferences。crypto/TransferSecretStore.android.kt参照）。
     */
    private val transferSecretStore: TransferSecretStore by lazy {
        AndroidTransferSecretStore(this)
    }

    val repertoireRemote by lazy {
        dev.miyado.shogisupplement.repertoire.SupabaseRepertoireRemote(supabaseClient, transferSecretStore)
    }

    /** アップロードリポジトリのシングルトン。 */
    val uploadRepository: UploadRepository by lazy {
        SupabaseUploadRepository(supabaseClient, transferSecretStore)
    }

    /** アップロードオーケストレーターのシングルトン。 */
    val uploadOrchestrator: UploadOrchestrator by lazy {
        UploadOrchestrator(
            authRepository = authRepository,
            uploadRepository = uploadRepository,
            dbRepository = AppDatabase.gameRepository(this),
            drillRepository = AppDatabase.drillRepository(this),
            settingsRepository = AppDatabase.settingsRepository(this),
        )
    }

    /**
     * 3つの公開識別子が揃ったときだけApp Checkトークンを返す。
     * 未設定でも匿名の共有閲覧は動くが、App Check必須の所有者操作は401で失敗する。
     */
    private val gameShareAppCheckTokenProvider: (suspend () -> String?)? by lazy {
        AndroidAppCheckSettings.from(
            applicationId = BuildConfig.FIREBASE_ANDROID_APPLICATION_ID,
            apiKey = BuildConfig.FIREBASE_ANDROID_API_KEY,
            projectId = BuildConfig.FIREBASE_ANDROID_PROJECT_ID,
        )?.let { settings -> AndroidAppCheckTokenProvider(this, settings)::token }
    }

    val announcements by lazy {
        val prefs = getSharedPreferences("announcements", MODE_PRIVATE)
        val api = AnnouncementApi(BuildConfig.ANALYSIS_BASE_URL, "android", HttpClient())
        Announcements(
            fetch = api::fetch,
            readDismissed = { prefs.getStringSet("dismissed", emptySet()).orEmpty() },
            saveDismissed = { prefs.edit().putStringSet("dismissed", it).apply() },
        )
    }

    val gameShareService: GameShareService? by lazy {
        BuildConfig.ANALYSIS_BASE_URL.takeIf { it.isNotBlank() }?.let { baseUrl ->
            RemoteGameShareService(
                baseUrl = baseUrl,
                authRepository = authRepository,
                platform = "android",
                httpClient = HttpClient(),
                appCheckTokenProvider = gameShareAppCheckTokenProvider,
            )
        }
    }

    /** 強制アップデートポリシー（`app_policy`）のanon SELECT。 */
    private val appPolicyRepository: AppPolicyRepository by lazy {
        SupabasePolicyRepository(supabaseClient)
    }

    /** 起動時と復帰時の強制アップデート判定を調停する。 */
    private val forceUpdatePolicyChecker: ForceUpdatePolicyChecker by lazy {
        ForceUpdatePolicyChecker(
            policyRepository = appPolicyRepository,
            settingsRepository = AppDatabase.settingsRepository(this),
            platform = policyPlatform,
            currentBuild = ::currentBuildNumber,
        )
    }

    /** Applicationの生存期間で強制アップデート状態を保持するスコープ。 */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _forceUpdateDecision = MutableStateFlow<ForceUpdateJudge.Decision?>(null)

    /** null = 未チェック。[ForceUpdateHost] はnullの間は通常どおりの画面を出す。 */
    val forceUpdateDecision: StateFlow<ForceUpdateJudge.Decision?> = _forceUpdateDecision.asStateFlow()

    /** [MainActivity.onResume] から呼ぶ（起動直後の初回resumeも含めて「起動時＋フォアグラウンド復帰時」を満たす）。 */
    fun checkForceUpdate() {
        if (BuildConfig.ANALYSIS_BASE_URL.isNotBlank()) {
            appScope.launch(Dispatchers.Main) { announcements.refresh() }
        }
        appScope.launch { _forceUpdateDecision.value = forceUpdatePolicyChecker.check() }
    }

    override fun onCreate() {
        super.onCreate()
        initSentry()
        createNotificationChannels()
    }

    private fun initSentry() {
        // Robolectricのクラッシュを本番レポートへ送らない。
        if (Build.FINGERPRINT == "robolectric") return
        // DSN未設定時はクラッシュレポートを無効化する。
        if (BuildConfig.SENTRY_DSN.isBlank()) return
        SentryAndroid.init(this) { options ->
            options.dsn = BuildConfig.SENTRY_DSN
            options.environment = if (BuildConfig.DEBUG) "debug" else "release"
            options.release = BuildConfig.VERSION_NAME
            options.isSendDefaultPii = false
        }
    }

    private fun createNotificationChannels() {
        val channel = NotificationChannel(
            CHANNEL_ANALYSIS,
            "解析進捗",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "KIF解析の進捗を表示します"
        }
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ANALYSIS = "analysis_progress"
    }
}
