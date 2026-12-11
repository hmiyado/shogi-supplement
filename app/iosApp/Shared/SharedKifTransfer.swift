import Foundation

/// Share Extension と本体アプリの間で共有棋譜を受け渡す App Group コンテナ I/O。
/// Debug と Release を端末上で同居させるため、App Group と URL スキームを構成で分離する。
enum SharedKifTransfer {

    struct Payload: Codable {
        let fileName: String?
        let text: String?
    }

    static var appGroupId: String {
        #if DEBUG
        return "group.dev.miyado.shogisupplement.ios.debug"
        #else
        return "group.dev.miyado.shogisupplement.ios"
        #endif
    }

    static var urlScheme: String {
        #if DEBUG
        return "shogisup-debug"
        #else
        return "shogisup"
        #endif
    }

    static var shareImportURL: URL {
        URL(string: "\(urlScheme)://share-import")!
    }

    private static let payloadFileName = "pending_shared_kif.json"

    private static func payloadFileURL() -> URL? {
        FileManager.default
            .containerURL(forSecurityApplicationGroupIdentifier: appGroupId)?
            .appendingPathComponent(payloadFileName)
    }

    @discardableResult
    static func writePayload(_ payload: Payload) -> Bool {
        guard let url = payloadFileURL(),
              let data = try? JSONEncoder().encode(payload) else {
            return false
        }
        do {
            try data.write(to: url, options: .atomic)
            return true
        } catch {
            return false
        }
    }

    static func consumePayload() -> Payload? {
        guard let url = payloadFileURL(),
              FileManager.default.fileExists(atPath: url.path) else {
            return nil
        }
        defer { try? FileManager.default.removeItem(at: url) }
        guard let data = try? Data(contentsOf: url) else {
            return nil
        }
        return try? JSONDecoder().decode(Payload.self, from: data)
    }

    /// UTF-8 優先、失敗時は Shift_JIS へフォールバックする（KIF は Shift_JIS 収録のものが多い）。
    static func decodeKifText(data: Data) -> String? {
        if let utf8Text = String(data: data, encoding: .utf8) {
            return utf8Text
        }
        let shiftJisEncoding = String.Encoding(
            rawValue: CFStringConvertEncodingToNSStringEncoding(
                CFStringEncoding(CFStringEncodings.shiftJIS.rawValue),
            ),
        )
        return String(data: data, encoding: shiftJisEncoding)
    }
}
