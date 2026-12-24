import CryptoKit
import SharedUi
import Foundation

/// WASM解析のバイナリ・ページ一式（ホストページ・ブリッジ/Worker JS・エンジンwasm・評価関数）を
/// 本番Pagesからダウンロードし、Application Support配下へバージョン別ディレクトリで
/// 保存するキャッシュ。
///
/// 版管理・完全性判定の判断ロジック（何を取得すべきか・揃っているか）は
/// `KentoAssetCachePolicy`（Kotlin）に置き、ここではネットワーク取得・ファイル配置の
/// 実行だけを行う（判断をJVMテスト可能な層へ寄せるため）。
///
/// 取得は常時実行する（Wi-Fi等の条件を付けない。1回あたり約65MB・初回のみ）。
/// 進捗UIは持たず、準備状態は [state]（`.notReady`/`.downloading`/`.ready`）で公開する。
///
/// 完全性は配信側のマニフェスト（docs/generate-kento-manifest.sh）のSHA-256と照合する。
/// 保存済み資産はファイル属性または期待ハッシュが変わると再照合する。
///
/// Why not マニフェストが取れないときに未準備へ倒す: アプリの更新が配信側より先に
/// 届くとマニフェストがまだ無い。その間はサイズ照合と存在確認だけで動かし、
/// 配信が追いついたら自動でハッシュ照合に切り替わる。
/// 保存済みマニフェスト自体が壊れた場合は検証不能として取得し直す。
final class KentoAssetCache {
    static let shared = KentoAssetCache()

    enum State: Equatable {
        case notReady
        case downloading
        /// [rootURL] は `docs/kento/` 相当のローカルディレクトリ（WKURLSchemeHandlerのroot）。
        case ready(rootURL: URL, version: String)
    }

    private let lock = NSLock()
    private var _state: State = .notReady
    private var startedRefresh = false

    /// 現在の状態（どのスレッドからでも読める。書き込みは [lock] 経由のみ）。
    var state: State {
        lock.lock()
        defer { lock.unlock() }
        return _state
    }

    private init() {}

    /// 2回目以降の呼び出しは無視する（多重ダウンロード防止）。
    func start() {
        lock.lock()
        if startedRefresh {
            lock.unlock()
            return
        }
        startedRefresh = true
        lock.unlock()

        Task.detached(priority: .background) { [weak self] in
            await self?.refresh()
        }
    }

    private func setState(_ s: State) {
        lock.lock()
        _state = s
        lock.unlock()
    }

    private func refresh() async {
        setState(.downloading)

        let remoteVersion: String
        do {
            remoteVersion = try await Self.fetchText(Self.kentoAssetsBaseURL.appendingPathComponent("VERSION"))
        } catch {
            // バージョン確認自体が失敗（オフライン等）: 既にローカルへ完全に保存済みの版が
            // あればそれをそのまま使う（オフライン検討はこの経路で機能する。ローカルWASMバイナリが
            // 無ければサーバーへ委ねるほかない）。
            if let existing = Self.findAnyComplete() {
                setState(.ready(rootURL: existing.rootURL, version: existing.version))
            } else {
                setState(.notReady)
            }
            return
        }

        let manifest = await Self.fetchManifest()
        let local = Self.localState(forVersion: remoteVersion, manifest: manifest)
        let decision = KentoAssetCachePolicy.shared.decide(remoteVersion: remoteVersion, local: local)

        if let useLocal = decision as? KentoAssetCachePolicy.DecisionUseLocal {
            setState(.ready(rootURL: Self.finalDir(version: useLocal.version), version: useLocal.version))
            return
        }
        guard let fetch = decision as? KentoAssetCachePolicy.DecisionFetch else {
            setState(.notReady)
            return
        }

        do {
            let rootURL = try await downloadVersion(fetch.version, manifest: manifest)
            Self.deleteOtherVersions(keeping: fetch.version)
            setState(.ready(rootURL: rootURL, version: fetch.version))
        } catch {
            // 失敗時はWASMバイナリ未準備のまま（次回起動時に再試行する）。
            setState(.notReady)
        }
    }

    /// [version] の全ファイルを一時ディレクトリへ揃え、全ファイルの完全性を確認できたら
    /// 最終ディレクトリへ原子的に移動する（中断ダウンロードが「完全」な最終ディレクトリとして
    /// 残らないようにするため）。既存の最終ディレクトリに期待ハッシュと一致するファイルが
    /// あれば再ダウンロードせず再利用する（JSのみ更新時に64MBのnn.binを取り直さないため）。
    private func downloadVersion(_ version: String, manifest: KentoAssetManifest.Parsed?) async throws -> URL {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("kento-assets-download-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: tempDir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let existingDir = Self.finalDir(version: version)
        var completeFlags: [Bool] = []

        for name in Self.kentoFiles {
            let relativePath = "kento/\(name)"
            let ok = try await Self.fetchOrReuseFile(
                from: Self.kentoBaseURL.appendingPathComponent(name),
                relativePath: relativePath,
                existingDir: existingDir,
                tempDir: tempDir,
                expectedHash: manifest?.expected(path: relativePath)
            )
            completeFlags.append(ok)
        }

        // kento-assets/VERSION（マーカー。webapp-bridge.js の resolveAssetDirUrl が
        // ベースURL直下のこのファイルを読んでバージョン付きサブディレクトリを解決する）。
        let versionPath = "kento-assets/VERSION"
        let versionMarkerOk = try await Self.fetchOrReuseFile(
            from: Self.kentoAssetsBaseURL.appendingPathComponent("VERSION"),
            relativePath: versionPath,
            existingDir: existingDir,
            tempDir: tempDir,
            expectedHash: manifest?.expected(path: versionPath)
        )
        completeFlags.append(versionMarkerOk)

        for name in Self.engineFiles {
            let relativePath = "kento-assets/\(version)/\(name)"
            let ok = try await Self.fetchOrReuseFile(
                from: Self.kentoAssetsBaseURL.appendingPathComponent(version).appendingPathComponent(name),
                relativePath: relativePath,
                existingDir: existingDir,
                tempDir: tempDir,
                expectedHash: manifest?.expected(path: relativePath)
            )
            completeFlags.append(ok)
        }

        let boxedFlags = completeFlags.map { KotlinBoolean(bool: $0) }
        guard KentoAssetCachePolicy.shared.isVersionComplete(perFileComplete: boxedFlags) else {
            throw KentoAssetCacheError.incompleteDownload
        }

        // 保存済み資産をオフラインでも照合できるよう、取得に使ったマニフェストを一緒に置く。
        if let manifestJson = Self.lastManifestJson {
            try? manifestJson.write(
                to: tempDir.appendingPathComponent(Self.manifestFileName),
                atomically: true,
                encoding: .utf8
            )
        }

        let finalDir = Self.finalDir(version: version)
        try? FileManager.default.removeItem(at: finalDir)
        try FileManager.default.createDirectory(
            at: finalDir.deletingLastPathComponent(), withIntermediateDirectories: true
        )
        try FileManager.default.moveItem(at: tempDir, to: finalDir)
        return finalDir
    }

    /// 既存ファイルが期待ハッシュと一致すればコピーで再利用し、それ以外はストリーミング取得する。
    private static func fetchOrReuseFile(
        from url: URL,
        relativePath: String,
        existingDir: URL,
        tempDir: URL,
        expectedHash: String?
    ) async throws -> Bool {
        let destination = tempDir.appendingPathComponent(relativePath)
        let existingFile = existingDir.appendingPathComponent(relativePath)
        if let expectedHash,
           FileManager.default.fileExists(atPath: existingFile.path),
           let actual = Self.sha256Hex(fileAt: existingFile),
           KentoAssetManifest.shared.matches(expected: expectedHash, actual: actual) {
            do {
                try FileManager.default.createDirectory(
                    at: destination.deletingLastPathComponent(), withIntermediateDirectories: true
                )
                try FileManager.default.copyItem(at: existingFile, to: destination)
                return true
            } catch {
                // コピー失敗時は通常のダウンロードへフォールバックする。
                try? FileManager.default.removeItem(at: destination)
            }
        }
        return try await Self.downloadFile(from: url, to: destination, expectedHash: expectedHash)
    }

    /// 1ファイルをディスクへ直接ストリーミング取得し、サイズとハッシュを検証してから [destination] へ移す。
    /// Why not URLSession.data(from:): 評価関数nn.bin（約64MB）を丸ごとメモリへ載せると低メモリ端末で逼迫するため。
    /// HTTPステータスも明示確認する（404ページ自身のContent-Lengthと実バイト数が一致する誤判定を防ぐ）。
    private static func downloadFile(from url: URL, to destination: URL, expectedHash: String?) async throws -> Bool {
        let (tempFileURL, response) = try await URLSession.shared.download(from: url)
        defer { try? FileManager.default.removeItem(at: tempFileURL) }

        guard let http = response as? HTTPURLResponse, (200...299).contains(http.statusCode) else {
            throw KentoAssetCacheError.httpError(url: url)
        }
        let declaredLength = http.expectedContentLength
        let declared: Int64? = declaredLength >= 0 ? declaredLength : nil
        let attrs = try FileManager.default.attributesOfItem(atPath: tempFileURL.path)
        let actualBytes = (attrs[.size] as? NSNumber)?.int64Value ?? 0

        let sizeOk = KentoAssetCachePolicy.shared.isFileComplete(
            declaredContentLength: declared.map { KotlinLong(longLong: $0) },
            actualBytes: actualBytes
        )
        guard sizeOk else { return false }

        if let expectedHash {
            guard let actualHash = Self.sha256Hex(fileAt: tempFileURL),
                  KentoAssetManifest.shared.matches(expected: expectedHash, actual: actualHash) else {
                return false
            }
        }

        try FileManager.default.createDirectory(
            at: destination.deletingLastPathComponent(), withIntermediateDirectories: true
        )
        try FileManager.default.moveItem(at: tempFileURL, to: destination)
        return true
    }

    /// 大きなファイル（評価関数nn.binは数十MB）を一度に読み込まずに済ませる。
    private static func sha256Hex(fileAt url: URL) -> String? {
        guard let handle = try? FileHandle(forReadingFrom: url) else { return nil }
        defer { try? handle.close() }
        var hasher = SHA256()
        while true {
            // Why autoreleasepool: NSFileHandle由来のDataが64MB分滞留するのを防ぐため。
            let hasMore: Bool = autoreleasepool {
                guard let chunk = try? handle.read(upToCount: 1 << 20), !chunk.isEmpty else {
                    return false
                }
                hasher.update(data: chunk)
                return true
            }
            if !hasMore { break }
        }
        return hasher.finalize().map { String(format: "%02x", $0) }.joined()
    }

    /// 取得できたマニフェストのJSON本文（保存済み資産と一緒に置くため保持する）。
    private static var lastManifestJson: String?
    private static let manifestFileName = "MANIFEST.json"

    /// 配信側のマニフェスト。取得できない・壊れている場合はnil（照合なしで動く）。
    private static func fetchManifest() async -> KentoAssetManifest.Parsed? {
        guard let json = try? await fetchText(kentoAssetsBaseURL.appendingPathComponent(manifestFileName)) else {
            lastManifestJson = nil
            return nil
        }
        lastManifestJson = json
        return KentoAssetManifest.shared.parse(json: json)
    }

    /// 保存済み資産と一緒に置いたマニフェスト（オフラインでの照合に使う）。
    private static func storedManifest(version: String) -> KentoAssetManifest.Parsed? {
        let url = finalDir(version: version).appendingPathComponent(manifestFileName)
        guard let json = try? String(contentsOf: url, encoding: .utf8) else { return nil }
        return KentoAssetManifest.shared.parse(json: json)
    }

    private static func fetchText(_ url: URL) async throws -> String {
        let (data, response) = try await URLSession.shared.data(from: url)
        guard let http = response as? HTTPURLResponse, (200...299).contains(http.statusCode) else {
            throw KentoAssetCacheError.httpError(url: url)
        }
        guard let text = String(data: data, encoding: .utf8)?.trimmingCharacters(in: .whitespacesAndNewlines),
              !text.isEmpty else {
            throw KentoAssetCacheError.emptyVersion
        }
        return text
    }

    // MARK: - ローカルファイルシステム

    private static var rootDir: URL {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("KentoAssets", isDirectory: true)
    }

    private static func finalDir(version: String) -> URL {
        rootDir.appendingPathComponent(version, isDirectory: true)
    }

    /// [version] のローカル保存状態。マニフェストがあれば保存済みファイルのSHA-256を
    /// 照合する（中身が壊れた資産をreadyと誤判定しないため）。マニフェストが無い場合は
    /// 存在確認だけに落とす。
    private static func localState(
        forVersion version: String,
        manifest: KentoAssetManifest.Parsed?
    ) -> KentoAssetCachePolicy.LocalState {
        let dir = finalDir(version: version)
        guard FileManager.default.fileExists(atPath: dir.path) else {
            return KentoAssetCachePolicy.LocalState(version: nil, isComplete: false)
        }
        var verification = KentoVerification(directory: dir)
        let complete = expectedRelativePaths(version: version).allSatisfy { relativePath in
            let fileURL = dir.appendingPathComponent(relativePath)
            guard FileManager.default.fileExists(atPath: fileURL.path) else { return false }
            guard let expected = manifest?.expected(path: relativePath) else { return manifest == nil }
            return verification.verify(fileURL, relativePath: relativePath, expected: expected) {
                guard let actual = sha256Hex(fileAt: fileURL) else { return false }
                return KentoAssetManifest.shared.matches(expected: expected, actual: actual)
            }
        }
        if complete { verification.save() }
        return KentoAssetCachePolicy.LocalState(version: complete ? version : nil, isComplete: complete)
    }

    /// バージョン確認自体ができない（オフライン等）ときのための、既存の完全な版の探索。
    /// 通常は高々1バージョンしか残らない（[deleteOtherVersions] が旧版を消すため）。
    private static func findAnyComplete() -> (rootURL: URL, version: String)? {
        guard let entries = try? FileManager.default.contentsOfDirectory(atPath: rootDir.path) else { return nil }
        for version in entries {
            let state = localState(forVersion: version, manifest: storedManifest(version: version))
            if state.isComplete {
                return (finalDir(version: version), version)
            }
        }
        return nil
    }

    private static func deleteOtherVersions(keeping version: String) {
        guard let entries = try? FileManager.default.contentsOfDirectory(atPath: rootDir.path) else { return }
        for entry in entries where entry != version {
            try? FileManager.default.removeItem(at: rootDir.appendingPathComponent(entry, isDirectory: true))
        }
    }

    private static func expectedRelativePaths(version: String) -> [String] {
        kentoFiles.map { "kento/\($0)" }
            + ["kento-assets/VERSION"]
            + engineFiles.map { "kento-assets/\(version)/\($0)" }
    }

    // MARK: - 配信元・対象ファイル一覧

    /// 配信元サイトのルートURL。DEBUGビルドに限り環境変数・デバッグ画面の保存値で
    /// 差し替え可能（未公開のWASMバイナリをローカル配信で検証するためのフック）。
    /// 優先順位: 環境変数 > 保存値 > 本番。識別子と既定値は `KentoSiteOverride` が単一の源。
    ///
    /// Why not この分岐をDEBUG外にも残す: `#if DEBUG` の外側に置くとRelease配布物にも
    /// UserDefaultsの読み取りコード自体は含まれてしまい、意図せず保存値を拾うリスクを
    /// 完全には排除できない。ここではRelease版バイナリにこの読み取りコードそのものを
    /// 含めない（コンパイル時に除去する）ことで「保存値を一切読まない」を担保する。
    private static var siteBaseURL: URL {
        #if DEBUG
        if let override = ProcessInfo.processInfo.environment[KentoSiteOverride.shared.environmentKey],
           let url = URL(string: override) {
            return url
        }
        if let saved = UserDefaults.standard.string(forKey: KentoSiteOverride.shared.defaultsKey),
           let url = URL(string: saved) {
            return url
        }
        #endif
        return URL(string: KentoSiteOverride.shared.productionUrl)!
    }

    private static var kentoBaseURL: URL {
        siteBaseURL.appendingPathComponent("kento", isDirectory: true)
    }
    private static var kentoAssetsBaseURL: URL {
        siteBaseURL.appendingPathComponent("kento-assets", isDirectory: true)
    }

    /// docs/kento/ 直下のホストページ・ブリッジ/Worker JS（バージョン概念なし。
    /// エンジンVERSIONの切替と同じタイミングでまとめて再取得する簡略化）。
    private static let kentoFiles = [
        "wasm-analysis-host.html", "wasm-analysis-host.js", "webapp-bridge.js", "analysis-worker.js",
        "study-worker.js", "wasm-asset-cache.js",
    ]

    /// docs/kento-assets/<VERSION>/ 配下のエンジンWASMバイナリ（docs/copy-kento-assets.sh参照）。
    private static let engineFiles = [
        "yaneuraou-simd.js", "yaneuraou-simd.wasm",
        "yaneuraou-nosimd.js", "yaneuraou-nosimd.wasm",
        "nn.bin",
    ]
}

enum KentoAssetCacheError: Error {
    case incompleteDownload
    case emptyVersion
    case httpError(url: URL)
}
