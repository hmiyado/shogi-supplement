import Foundation
import SharedUi

/// App Group コンテナに届いた共有棋譜を取り出し、Kotlin 側ブリッジへ渡す。
enum SharedKifInbox {
    static func consumeIfPresent() {
        guard let payload = SharedKifTransfer.consumePayload() else { return }
        IosShareImportBridge.shared.deliverSharedKif(
            fileName: payload.fileName,
            text: payload.text,
        )
    }
}
