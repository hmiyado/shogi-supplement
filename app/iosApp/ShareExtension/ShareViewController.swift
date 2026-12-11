import UIKit
import UniformTypeIdentifiers

/// 他アプリの共有シートからテキストまたは KIF/テキストファイルを受け取り、
/// App Group コンテナ経由で本体アプリの棋譜取込フローへ渡す Share Extension。
final class ShareViewController: UIViewController {

    private var hasStarted = false

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        guard !hasStarted else { return }
        hasStarted = true
        Task { [weak self] in
            await self?.processSharedItems()
        }
    }

    @MainActor
    private func processSharedItems() async {
        let payload = await extractPayload()
        SharedKifTransfer.writePayload(payload)
        openHostAppAndComplete()
    }

    private func extractPayload() async -> SharedKifTransfer.Payload {
        let items = (extensionContext?.inputItems as? [NSExtensionItem]) ?? []
        let attachments = items.flatMap { $0.attachments ?? [] }

        var candidates: [SharedKifTransfer.Payload] = []

        for provider in attachments {
            if provider.hasItemConformingToTypeIdentifier(UTType.fileURL.identifier),
               let filePayload = await loadFilePayload(from: provider) {
                candidates.append(filePayload)
                continue
            }
            if provider.hasItemConformingToTypeIdentifier(UTType.plainText.identifier),
               let textPayload = await loadTextPayload(from: provider, typeId: UTType.plainText.identifier) {
                candidates.append(textPayload)
                continue
            }
            if provider.hasItemConformingToTypeIdentifier(UTType.text.identifier),
               let textPayload = await loadTextPayload(from: provider, typeId: UTType.text.identifier) {
                candidates.append(textPayload)
                continue
            }
            if provider.hasItemConformingToTypeIdentifier(UTType.data.identifier),
               let dataPayload = await loadDataPayload(from: provider) {
                candidates.append(dataPayload)
            }
        }

        // 複数添付（タイトル文字列＋KIF本文、画像＋KIF等）から棋譜らしい候補を優先する。
        if let kifCandidate = candidates.first(where: { Self.looksLikeKif($0.text) }) {
            return kifCandidate
        }
        if let firstNonEmpty = candidates.first(where: { !($0.text?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true) }) {
            return firstNonEmpty
        }
        return candidates.first ?? SharedKifTransfer.Payload(fileName: nil, text: nil)
    }

    private func loadFilePayload(from provider: NSItemProvider) async -> SharedKifTransfer.Payload? {
        let item: NSSecureCoding? = await withCheckedContinuation { continuation in
            provider.loadItem(forTypeIdentifier: UTType.fileURL.identifier, options: nil) { loaded, _ in
                continuation.resume(returning: loaded)
            }
        }
        let url: URL?
        if let directUrl = item as? URL {
            url = directUrl
        } else if let data = item as? Data {
            url = URL(dataRepresentation: data, relativeTo: nil)
        } else {
            url = nil
        }
        guard let fileUrl = url else { return nil }
        return readFileUrl(fileUrl)
    }

    private func loadTextPayload(from provider: NSItemProvider, typeId: String) async -> SharedKifTransfer.Payload? {
        let item: NSSecureCoding? = await withCheckedContinuation { continuation in
            provider.loadItem(forTypeIdentifier: typeId, options: nil) { loaded, _ in
                continuation.resume(returning: loaded)
            }
        }
        if let text = item as? String {
            return SharedKifTransfer.Payload(fileName: nil, text: text)
        }
        if let attr = item as? NSAttributedString {
            return SharedKifTransfer.Payload(fileName: nil, text: attr.string)
        }
        if let url = item as? URL {
            return url.isFileURL
                ? readFileUrl(url)
                : SharedKifTransfer.Payload(fileName: nil, text: url.absoluteString)
        }
        if let data = item as? Data {
            return SharedKifTransfer.Payload(fileName: nil, text: SharedKifTransfer.decodeKifText(data: data))
        }
        return nil
    }

    private func loadDataPayload(from provider: NSItemProvider) async -> SharedKifTransfer.Payload? {
        let data: Data? = await withCheckedContinuation { continuation in
            provider.loadDataRepresentation(forTypeIdentifier: UTType.data.identifier) { loaded, _ in
                continuation.resume(returning: loaded)
            }
        }
        guard let bytes = data, let text = SharedKifTransfer.decodeKifText(data: bytes) else {
            return nil
        }
        return SharedKifTransfer.Payload(fileName: nil, text: text)
    }

    private func readFileUrl(_ fileUrl: URL) -> SharedKifTransfer.Payload? {
        // 画像など明らかな非テキストファイルはスキップし、他の添付（KIF本文等）を優先できるようにする。
        let ext = fileUrl.pathExtension.lowercased()
        let ignoredExtensions: Set<String> = ["png", "jpg", "jpeg", "gif", "webp", "heic", "pdf", "mp4", "mov"]
        if ignoredExtensions.contains(ext) {
            return nil
        }
        let didStart = fileUrl.startAccessingSecurityScopedResource()
        defer {
            if didStart { fileUrl.stopAccessingSecurityScopedResource() }
        }
        let fileName = fileUrl.lastPathComponent
        guard let data = try? Data(contentsOf: fileUrl) else {
            return SharedKifTransfer.Payload(fileName: fileName, text: nil)
        }
        let decoded = SharedKifTransfer.decodeKifText(data: data)
        return SharedKifTransfer.Payload(fileName: fileName, text: decoded)
    }

    private static func looksLikeKif(_ text: String?) -> Bool {
        guard let text, !text.isEmpty else { return false }
        return text.contains("手数") ||
            text.contains("先手：") ||
            text.contains("後手：") ||
            text.contains("手合割：") ||
            text.contains("KIF")
    }

    /// Share Extension では UIApplication.shared が禁止されているため、
    /// レスポンダーチェーンから UIApplication を辿って本体アプリの URL スキームを開く。
    @MainActor
    private func openHostAppAndComplete() {
        let url = SharedKifTransfer.shareImportURL
        var responder: UIResponder? = self
        while let current = responder {
            if let application = current as? UIApplication {
                application.open(url, options: [:]) { [weak self] _ in
                    self?.extensionContext?.completeRequest(returningItems: nil)
                }
                return
            }
            responder = current.next
        }
        extensionContext?.completeRequest(returningItems: nil)
    }
}
