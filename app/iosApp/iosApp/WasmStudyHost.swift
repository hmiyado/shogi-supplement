import Sentry
import SharedUi
import UIKit
import WebKit

/// 検討モード・読み筋延長・ドリル二次判定向け、対話的単発局面解析の常駐WKWebViewホスト。
///
/// バッチ解析用の `WasmAnalysisHost`（1回の解析実行につきWKWebViewを1本生成し使い捨てる）とは
/// 別クラスにする: 対話的解析は反復のたびにWKWebView生成・ページ読み込みのコストを払わないことが
/// 目的そのもの（通常端末では保持し、低メモリ端末では画面離脱やメモリ警告時に解放する）。境界・`SharedUi`
/// （`WasmStudyBridge`）経由で橋渡しする。
///
/// エンジンWASMバイナリ・ホストページはローカルキャッシュ（`KentoAssetCache`）から
/// `WKURLSchemeHandler` で配信する（ネットワーク不要・オフライン検討が成立する）。
/// WASMバイナリ・ページのいずれかが準備できていなければ [analyzeHandler] はその場で false を返す
/// （fail-fast。数十秒待たせない）。ページの生成・読み込みは [warmUp] が
/// [localReadyProvider] 経由の見込み判定のたびに裏で先回りするため、実運用では
/// この fail-fast はほぼ露出しない。
final class WasmStudyHost: NSObject {
    static let shared = WasmStudyHost()

    private var webView: WKWebView?
    private var loadedRootURL: URL?
    private let pageReadyLock = NSLock()
    private var _isPageReady = false
    private var _isWorkerReady = false
    private var busyRequestId: String?

    var isWebViewActive: Bool {
        webView != nil
    }

    /// ページの読み込み完了状態（[KentoAssetCache.state] と同じくどのスレッドからでも
    /// 読める。書き込みは常にメインスレッドから）。
    private var isPageReady: Bool {
        get {
            pageReadyLock.lock()
            defer { pageReadyLock.unlock() }
            return _isPageReady
        }
        set {
            pageReadyLock.lock()
            _isPageReady = newValue
            pageReadyLock.unlock()
        }
    }

    private var isWorkerReady: Bool {
        get {
            pageReadyLock.lock()
            defer { pageReadyLock.unlock() }
            return _isWorkerReady
        }
        set {
            pageReadyLock.lock()
            _isWorkerReady = newValue
            pageReadyLock.unlock()
        }
    }

    private override init() {
        super.init()
        WasmStudyBridge.shared.analyzeHandler = { [weak self] requestId, baseSfenArg, movesJson, multiPv, purpose in
            self?.beginAnalyze(
                requestId: requestId,
                baseSfenArg: baseSfenArg,
                movesJson: movesJson,
                // Kotlinのクロージャ引数のIntはボックス化されてKotlinIntで渡ってくる。
                multiPv: multiPv.int32Value,
                purpose: purpose
            )
                ?? KotlinBoolean(bool: false)
        }
        // 検討モードの自動発火（StudyController.maybeAutoAnalyze）向け見込み判定。
        // WASMバイナリready かつ ページreadyの両方が揃って初めて true（[analyzeHandler] の受理条件と
        // 同じ）。WASMバイナリreadyだがページ未ready（セッション最初の解析前・WebContentプロセス死後の
        // 再生成前）は [warmUp] を蹴ってWebView生成・ページ読み込みを裏で始めてから false を返す
        // ——別途の明示的な起動経路は持たず、false を返している間は繰り返し評価され続ける
        // という前提のもとでこの評価自体をウォームアップの起点にする。KentoAssetCache.state は
        // どのスレッドからでも読める（NSLock保護）ため、メインスレッド外（ioDispatcher）
        // からの呼び出しでも安全。
        WasmStudyBridge.shared.localReadyProvider = { [weak self] in
            guard case .ready = KentoAssetCache.shared.state else {
                return KotlinBoolean(bool: false)
            }
            guard let self, self.isPageReady else {
                self?.warmUp()
                return KotlinBoolean(bool: false)
            }
            return KotlinBoolean(bool: true)
        }
        WasmStudyBridge.shared.workerReadyProvider = { [weak self] in
            guard let self, case .ready = KentoAssetCache.shared.state else {
                return KotlinBoolean(bool: false)
            }
            if !self.isPageReady {
                self.warmUp()
            }
            return KotlinBoolean(bool: self.isWorkerReady)
        }
        WasmStudyBridge.shared.releaseHandler = { [weak self] in
            let physicalMemoryBytes = Int64(clamping: ProcessInfo.processInfo.physicalMemory)
            guard WasmMemoryPolicy.shared.shouldReleaseStudyHostOnQuit(physicalMemoryBytes: physicalMemoryBytes) else {
                return
            }
            self?.releaseIfIdle()
        }
    }

    /// 待機中のWebViewを破棄してメモリを解放する（解析実行中は中断しない）。
    func releaseIfIdle() {
        let release = { [weak self] in
            guard let self, self.busyRequestId == nil, self.webView != nil else { return }
            self.teardownWebView()
        }
        if Thread.isMainThread {
            release()
        } else {
            DispatchQueue.main.async(execute: release)
        }
    }

    /// WASMバイナリが準備済みならWebViewを（無ければ）生成しページ読み込みを開始する。解析は発火しない。
    /// [ensureWebView] 自体が冪等（同じrootURLで既に生成済みなら何もしない）なため、
    /// [localReadyProvider] のポーリングのたびに呼んでも安全。
    private func warmUp() {
        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            guard case .ready(let rootURL, _) = KentoAssetCache.shared.state else { return }
            _ = self.ensureWebView(rootURL: rootURL)
        }
    }

    /// 受理判定〜JS呼び出しの発火までを1つの `DispatchQueue.main.sync` の中で行う。
    /// [WasmStudyEngine] は別スレッド（ioDispatcher）から呼ぶため、判定と発火の間に
    /// 別リクエストが割り込んで [busyRequestId] を二重に埋めることを防ぐ
    /// （メインスレッドで直列化する。同期実行にする狙いは、呼び出し元へ受理可否を
    /// その場で返せるようにするため——非同期にすると受理可否の通知に別経路が要る）。
    private func beginAnalyze(
        requestId: String, baseSfenArg: String, movesJson: String, multiPv: Int32, purpose: String?
    ) -> KotlinBoolean {
        var accepted = false
        DispatchQueue.main.sync {
            guard busyRequestId == nil else { return }
            guard case .ready(let rootURL, _) = KentoAssetCache.shared.state else { return }
            guard let webView = ensureWebView(rootURL: rootURL), isPageReady else { return }

            busyRequestId = requestId
            accepted = true
            webView.callAsyncJavaScript(
                "window.__analyzePosition(requestId, baseSfenArg, movesJson, multiPv, purpose);",
                arguments: [
                    "requestId": requestId,
                    "baseSfenArg": baseSfenArg,
                    "movesJson": movesJson,
                    "multiPv": Int(multiPv),
                    "purpose": purpose as Any? ?? NSNull(),
                ],
                in: nil,
                in: .page
            ) { [weak self] result in
                if case .failure(let error) = result {
                    self?.finish(requestId: requestId) {
                        WasmStudyBridge.shared.onError(
                            requestId: requestId, message: "対話的解析の呼び出しに失敗: \(error.localizedDescription)"
                        )
                    }
                }
            }
        }
        return KotlinBoolean(bool: accepted)
    }

    /// 常駐WebViewを（無ければ）生成する。[rootURL] が前回と異なる場合
    /// （WASMバイナリのバージョン更新でキャッシュが差し替わった場合）は作り直す。
    private func ensureWebView(rootURL: URL) -> WKWebView? {
        if let webView, loadedRootURL == rootURL {
            return webView
        }
        teardownWebView()

        let controller = WKUserContentController()
        controller.add(self, name: Self.messageHandlerName)
        let config = WKWebViewConfiguration()
        config.userContentController = controller
        config.setURLSchemeHandler(KentoLocalSchemeHandler(rootURL: rootURL), forURLScheme: Self.scheme)

        let newWebView = WKWebView(frame: CGRect(x: 0, y: 0, width: 1, height: 1), configuration: config)
        newWebView.navigationDelegate = self
        newWebView.alpha = 0.01
        webView = newWebView
        loadedRootURL = rootURL
        isPageReady = false

        if let window = Self.keyWindow() {
            window.addSubview(newWebView)
        }

        var comps = URLComponents()
        comps.scheme = Self.scheme
        comps.host = "local"
        comps.path = "/kento/wasm-analysis-host.html"
        newWebView.load(URLRequest(url: comps.url!))
        return newWebView
    }

    private func handleStudyReady() {
        isPageReady = true
        // evaluateJavaScript(_:)は固定のJS式のみでKotlin側のようなarguments辞書を取れないため、
        // assetBaseUrl（JSON配列等を含まない単純な絶対URL文字列）を直接埋め込む。
        let assetBaseUrl = "\(Self.scheme)://local/kento-assets"
        webView?.evaluateJavaScript("window.__initStudy(\"\(assetBaseUrl)\");")
    }

    private func handleResult(_ dict: [String: Any]) {
        guard let requestId = dict["requestId"] as? String, let result = dict["result"] else { return }
        guard JSONSerialization.isValidJSONObject(result),
              let data = try? JSONSerialization.data(withJSONObject: result),
              let json = String(data: data, encoding: .utf8) else { return }
        finish(requestId: requestId) {
            WasmStudyBridge.shared.onResult(requestId: requestId, resultJson: json)
        }
    }

    private func handleError(_ dict: [String: Any]) {
        guard let requestId = dict["requestId"] as? String else { return }
        let message = dict["message"] as? String ?? "unknown wasm study error"
        finish(requestId: requestId) {
            WasmStudyBridge.shared.onError(requestId: requestId, message: message)
        }
    }

    /// [requestId] がビジー状態と一致する場合のみクリアし、[onFinished] を実行する
    /// （一致しなければ既に別経路で終了済み——例えばWebContentプロセス死での一括破棄——なので無視）。
    private func finish(requestId: String, onFinished: () -> Void) {
        guard requestId == busyRequestId else { return }
        busyRequestId = nil
        onFinished()
    }

    private func teardownWebView() {
        webView?.configuration.userContentController.removeScriptMessageHandler(forName: Self.messageHandlerName)
        webView?.stopLoading()
        webView?.removeFromSuperview()
        webView = nil
        loadedRootURL = nil
        isPageReady = false
        isWorkerReady = false
        if let requestId = busyRequestId {
            finish(requestId: requestId) {
                WasmStudyBridge.shared.onError(requestId: requestId, message: "常駐WKWebViewホストが破棄されました")
            }
        }
    }

    private static let scheme = "kentolocal"
    private static let messageHandlerName = "wasmStudy"

    private static func keyWindow() -> UIWindow? {
        UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .flatMap { $0.windows }
            .first(where: { $0.isKeyWindow })
    }
}

// MARK: - WKScriptMessageHandler

extension WasmStudyHost: WKScriptMessageHandler {
    func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
        guard message.webView === webView else { return }
        guard let dict = message.body as? [String: Any], let type = dict["type"] as? String else { return }
        switch type {
        case "study-ready":
            handleStudyReady()
        case "study-worker-availability":
            isWorkerReady = dict["available"] as? Bool ?? false
        case "study-result":
            handleResult(dict)
        case "study-error", "study-page-error", "study-init-error":
            handleError(dict)
        default:
            break // 前方互換: 未知のtypeは無視する。
        }
    }
}

// MARK: - WKNavigationDelegate

extension WasmStudyHost: WKNavigationDelegate {
    func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
        guard webView === self.webView else { return }
        teardownWebView()
    }

    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
        guard webView === self.webView else { return }
        teardownWebView()
    }

    /// メモリ圧でWebContentプロセスが落ちたら常駐ホストを破棄し、次回利用時に再生成する。
    func webViewWebContentProcessDidTerminate(_ webView: WKWebView) {
        guard webView === self.webView else { return }
        let crumb = Breadcrumb(level: .warning, category: "webkit")
        crumb.message = "WasmStudyHost webViewWebContentProcessDidTerminate"
        SentrySDK.addBreadcrumb(crumb)
        teardownWebView()
    }
}

/// WASMバイナリのローカルキャッシュ（`KentoAssetCache`）配下のディレクトリを `kentolocal://local/...` で
/// 配信する（WKWebViewはシステムのHTTP(S)キャッシュ・CORSと無関係にディスク上のファイルを
/// そのまま返せる）。
private final class KentoLocalSchemeHandler: NSObject, WKURLSchemeHandler {
    private let rootURL: URL

    init(rootURL: URL) {
        self.rootURL = rootURL
    }

    func webView(_ webView: WKWebView, start urlSchemeTask: WKURLSchemeTask) {
        guard let requestURL = urlSchemeTask.request.url else {
            urlSchemeTask.didFailWithError(URLError(.badURL))
            return
        }
        let fileURL = rootURL.appendingPathComponent(requestURL.path)

        guard let data = try? Data(contentsOf: fileURL, options: .mappedIfSafe) else {
            urlSchemeTask.didFailWithError(URLError(.fileDoesNotExist))
            return
        }

        // fetch()のresp.okはHTTPレスポンスのstatusCodeで判定される
        // （素のURLResponseだとstatusCodeが常に0扱いになりresp.okがfalseになる）。
        let response = HTTPURLResponse(
            url: requestURL,
            statusCode: 200,
            httpVersion: "HTTP/1.1",
            headerFields: [
                "Content-Type": Self.mimeType(for: fileURL.pathExtension),
                "Content-Length": String(data.count),
            ]
        )!
        urlSchemeTask.didReceive(response)
        urlSchemeTask.didReceive(data)
        urlSchemeTask.didFinish()
    }

    func webView(_ webView: WKWebView, stop urlSchemeTask: WKURLSchemeTask) {
        // 読み込みは同期的にdidFinishまで完了させているため、中断すべき非同期処理はない。
    }

    private static func mimeType(for ext: String) -> String {
        switch ext.lowercased() {
        case "html": return "text/html"
        case "js": return "application/javascript"
        case "wasm": return "application/wasm"
        case "bin": return "application/octet-stream"
        default: return "application/octet-stream"
        }
    }
}
