import SharedUi
import Sentry
import SwiftUI

/// アプリのエントリポイント。本体UIはCompose Multiplatform（MainViewController）が担い、
/// Swift側は起動時初期化（Sentry・ファイルピッカー登録）とタブ切替のみを持つ。
@main
struct iosAppApp: App {
    @Environment(\.scenePhase) private var scenePhase

    // KifFilePickerCoordinator の init で IosFileImportBridge へ
    // ピッカー提示ハンドラを登録する。起動時に一度参照して確実に初期化させる
    // （lazy static のため、参照するまでは init が走らない）。
    init() {
        // Kotlin側ロガーの出力実行はSwiftへ委ねる（Kotlin/Nativeは可変長引数のNSLogを
        // 正しく呼べないため）。他の初期化がエラーログを出す前に最初に登録する。
        IosLogSinkBridgeKt.registerIosLogSinkHandler { line in NSLog("%@", line) }
        #if DEBUG
        let useLocalBackend = UserDefaults.standard.string(forKey: "debug.backend.profile") != nil
        #else
        let useLocalBackend = false
        #endif
        if !useLocalBackend { Self.startSentry() }
        // App Check（匿名アカウント量産への防御）。プロバイダファクトリの設定は
        // FirebaseApp.configure()より前に行う必要があるため、他の初期化より先に呼ぶ
        // （IosFirebaseAppCheck.swift参照。plist未同梱ビルドではno-op）。
        if !useLocalBackend { IosFirebaseAppCheck.configureIfAvailable() }
        _ = KifFilePickerCoordinator.shared
        // WasmAnalysisHost の init で WasmAnalysisBridge へ実処理のクロージャを登録する。
        // 起動時に一度参照して確実に初期化させる（lazy static のため、参照するまではinitが
        // 走らない）。Engineless（ストア版）でも常に登録する（WasmAnalysisHost.swift KDoc参照）。
        _ = WasmAnalysisHost.shared
        // WasmStudyHost の init で WasmStudyBridge へ実処理のクロージャを登録する
        // （対話的解析。WasmAnalysisHostと同じ理由で起動時に一度参照する）。
        _ = WasmStudyHost.shared
        #if ENGINELESS && canImport(KuroganeShogiC)
        KuroganeAnalysisBridge.shared.open = { KuroganeAnalysisHost.open() }
        #endif
        Self.observeMemoryWarnings()
        Self.seedPasteboardForUITestIfNeeded()
        SharedKifInbox.consumeIfPresent()
    }

    /// クラッシュレポート初期化。DSNはビルド時にapp/local.propertiesから生成される
    /// SentryConfig.properties（IosSentryConfig.swift）経由で読み、リポジトリには
    /// 直書きしない（公開するとイベントを外部から投げ込まれるリスクがあるため）。
    /// 未設定ビルドでは初期化自体をスキップする。environmentでdebug/releaseを
    /// 区別し、デフォルトPIIは送信しない（Android側と同じ設定）。
    private static func startSentry() {
        guard let dsn = IosSentryConfig.loadDsn() else { return }
        SentrySDK.start { options in
            options.dsn = dsn
            #if DEBUG
            options.environment = "debug"
            #else
            options.environment = "release"
            #endif
            options.sendDefaultPii = false
            // release名をデフォルト（bundle id由来）に任せない理由: AndroidとiOSは
            // 同一Sentryプロジェクトに送っており、bundle id由来の名前だと両OSの
            // releaseが衝突して集計が混ざる。iOS固有のrelease名を明示して区別する。
            let info = Bundle.main.infoDictionary
            let version = info?["CFBundleShortVersionString"] as? String ?? "0"
            let build = info?["CFBundleVersion"] as? String ?? "0"
            options.releaseName = "dev.miyado.shogisupplement.ios@\(version)+\(build)"
        }
        CrashDiagnosticBridge.shared.handler = { operation, exceptionType, frames in
            SentrySDK.capture(message: "[\(operation)] \(exceptionType)") { scope in
                scope.setLevel(.warning)
                scope.setTag(value: operation, key: "recovery_operation")
                scope.setTag(value: exceptionType, key: "exception_type")
                if !frames.isEmpty {
                    scope.setExtra(value: frames, key: "frames")
                }
            }
        }
        CrashDiagnosticBridge.shared.unhandledExceptionHandler = { exceptionType, frames in
            let physicalMemoryBytes = Int64(clamping: ProcessInfo.processInfo.physicalMemory)
            let lowMemory = WasmMemoryPolicy.shared.isLowMemoryDevice(physicalMemoryBytes: physicalMemoryBytes)
            SentrySDK.capture(message: "[kotlin.unhandled] \(exceptionType)") { scope in
                scope.setLevel(.fatal)
                scope.setTag(value: "kotlin_unhandled", key: "source")
                scope.setTag(value: exceptionType, key: "exception_type")
                scope.setTag(value: lowMemory ? "true" : "false", key: "low_memory_device")
                scope.setExtra(value: physicalMemoryBytes / (1024 * 1024), key: "physical_memory_mb")
                if !frames.isEmpty {
                    scope.setExtra(value: frames, key: "frames")
                }
            }
            // 直後にKotlin/Nativeがプロセスを終了するため、送信キューをフラッシュして欠落を防ぐ。
            SentrySDK.flush(timeout: 2.0)
        }
        CrashDiagnosticBridge.shared.installUnhandledExceptionHook()
    }

    private static var memoryWarningObserver: NSObjectProtocol?
    private static var didCaptureMemoryWarning = false

    private static func observeMemoryWarnings() {
        guard memoryWarningObserver == nil else { return }
        memoryWarningObserver = NotificationCenter.default.addObserver(
            forName: UIApplication.didReceiveMemoryWarningNotification,
            object: nil,
            queue: .main
        ) { _ in
            let physicalMemoryBytes = Int64(clamping: ProcessInfo.processInfo.physicalMemory)
            let physicalMemoryMb = physicalMemoryBytes / (1024 * 1024)
            let lowMemory = WasmMemoryPolicy.shared.isLowMemoryDevice(physicalMemoryBytes: physicalMemoryBytes)
            let studyActive = WasmStudyHost.shared.isWebViewActive
            let batchActive = WasmAnalysisHost.shared.isWebViewActive

            let crumb = Breadcrumb(level: .warning, category: "memory")
            crumb.message = "didReceiveMemoryWarning"
            crumb.data = [
                "physical_memory_mb": physicalMemoryMb,
                "study_webview_active": studyActive,
                "batch_webview_active": batchActive,
            ]
            SentrySDK.addBreadcrumb(crumb)

            // Why not 毎回captureする: 低メモリ端末では1セッション中に多数発火しイベント枠を圧迫するため。
            if !Self.didCaptureMemoryWarning {
                Self.didCaptureMemoryWarning = true
                SentrySDK.capture(message: "iOS didReceiveMemoryWarning") { scope in
                    scope.setLevel(.warning)
                    scope.setTag(value: "memory_warning", key: "source")
                    scope.setTag(value: lowMemory ? "true" : "false", key: "low_memory_device")
                    scope.setExtra(value: physicalMemoryMb, key: "physical_memory_mb")
                    scope.setExtra(value: ProcessInfo.processInfo.processorCount, key: "processor_count")
                    scope.setExtra(value: studyActive, key: "study_webview_active")
                    scope.setExtra(value: batchActive, key: "batch_webview_active")
                }
            }

            WasmStudyHost.shared.releaseIfIdle()
        }
    }

    /// 実機ではXCUITestランナー（バックグラウンドプロセス）からのUIPasteboard書き込みが
    /// PBErrorDomain Code=10/11 で拒否されるため、スモークテストは起動環境・引数で
    /// KIFを渡し、フォアグラウンドのアプリ自身にクリップボードへ書き込ませる。
    private static func seedPasteboardForUITestIfNeeded() {
        #if DEBUG
        guard let b64 = ProcessInfo.processInfo.environment["UITEST_PASTEBOARD_KIF_BASE64"]
                ?? UserDefaults.standard.string(forKey: "UITEST_PASTEBOARD_KIF_BASE64"),
              !b64.isEmpty,
              let data = Data(base64Encoded: b64),
              let text = String(data: data, encoding: .utf8) else {
            return
        }
        UIPasteboard.general.string = text
        // init時点ではまだforeground activeでない可能性があるため、active化後にも書き込む。
        NotificationCenter.default.addObserver(
            forName: UIApplication.didBecomeActiveNotification, object: nil, queue: .main
        ) { _ in
            UIPasteboard.general.string = text
        }
        #endif
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
                .onAppear { KentoStartup.schedule() }
                .onOpenURL { _ in
                    SharedKifInbox.consumeIfPresent()
                }
                .onChange(of: scenePhase) { _, phase in
                    if phase == .active {
                        SharedKifInbox.consumeIfPresent()
                    }
                }
        }
    }
}

@MainActor
private final class KentoStartup {
    private var firstTick = true

    static func schedule() {
        let link = CADisplayLink(target: KentoStartup(), selector: #selector(tick(_:)))
        link.add(to: .main, forMode: .common)
    }

    @objc private func tick(_ link: CADisplayLink) {
        // onAppear と最初のコールバックは初回フレームの描画前にも呼ばれる。
        if firstTick {
            firstTick = false
            return
        }
        link.invalidate()
        KentoAssetCache.shared.start()
    }
}
