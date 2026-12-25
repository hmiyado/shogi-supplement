#if ENGINELESS && canImport(KuroganeShogiC)
import Foundation
import KuroganeShogiC
import SharedUi

final class KuroganeAnalysisHost: KuroganeSession {
    private var engine: OpaquePointer?
    private var lines: [String] = []
    private var onLine: ((String) -> KotlinBoolean)?
    /// 探索スレッドでの解放と、別スレッドからの stop を重ねない。
    private let engineLock = NSLock()

    static func open() -> KuroganeAnalysisHost? {
        guard !Thread.isMainThread,
              let path = Bundle.main.path(forResource: "micro", ofType: nil),
              let handle = kurogane_create(128) else { return nil }
        let session = KuroganeAnalysisHost()
        session.engine = handle
        kurogane_set_output_callback(handle, { line, context in
            guard let line, let context else { return }
            let host = Unmanaged<KuroganeAnalysisHost>.fromOpaque(context).takeUnretainedValue()
            host.receive(String(cString: line))
        }, Unmanaged.passUnretained(session).toOpaque())
        guard session.send("usi"), session.lines.last == "usiok" else { return nil }
        for option in ["EvalType value tsuyoura_micro", "EvalDir value \(path)", "FV_SCALE value 24",
                       "Threads value 1", "OwnBook value false", "MultiPV value 2", "VerifyMate value true"] {
            guard session.send("setoption name \(option)") else { return nil }
        }
        guard session.lines.contains("info string active evaluator Tsuyoura-ou 11 micro"),
              session.lines.contains("info string loaded Tsuyoura-ou 11 micro from \(path)"),
              session.lines.contains("info string FV_SCALE 24") else { return nil }
        return session
    }

    private func receive(_ line: String) {
        guard let onLine else {
            lines.append(line)
            return
        }
        // 探索が始まる前の stop は探索の開始処理に消されるため、出力のたびに確かめる。
        autoreleasepool {
            if !onLine(line).boolValue { kurogane_stop(engine) }
        }
    }

    private func send(_ command: String) -> Bool {
        guard let engine else { return false }
        return command.withCString { kurogane_command(engine, $0) != 0 }
    }

    func search(position: String, reset: Bool) -> String {
        autoreleasepool {
            lines.removeAll()
            if reset {
                guard send("isready"), lines.last == "readyok", send("usinewgame") else { return "" }
            }
            guard send(position), send("go nodes 200000") else { return "" }
            return lines.joined(separator: "\n")
        }
    }

    func study(position: String, nodes: Int64, multiPv: Int32, onLine: @escaping (String) -> KotlinBoolean) {
        autoreleasepool {
            guard send("setoption name MultiPV value \(multiPv)"), send(position) else { return }
            self.onLine = onLine
            defer { self.onLine = nil }
            _ = send("go nodes \(nodes)")
        }
    }

    func stop() {
        engineLock.lock()
        defer { engineLock.unlock() }
        if let engine { kurogane_stop(engine) }
    }

    func close() {
        engineLock.lock()
        defer { engineLock.unlock() }
        guard let engine else { return }
        kurogane_set_output_callback(engine, nil, nil)
        kurogane_destroy(engine)
        self.engine = nil
    }

    deinit { close() }
}
#endif
