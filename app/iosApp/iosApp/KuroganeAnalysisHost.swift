#if ENGINELESS && canImport(KuroganeShogiC)
import Foundation
import KuroganeShogiC
import SharedUi

final class KuroganeAnalysisHost: KuroganeSession {
    private var engine: OpaquePointer?
    private var lines: [String] = []

    static func open() -> KuroganeAnalysisHost? {
        guard !Thread.isMainThread,
              let path = Bundle.main.path(forResource: "micro", ofType: nil),
              let handle = kurogane_create(128) else { return nil }
        let session = KuroganeAnalysisHost()
        session.engine = handle
        kurogane_set_output_callback(handle, { line, context in
            guard let line, let context else { return }
            let host = Unmanaged<KuroganeAnalysisHost>.fromOpaque(context).takeUnretainedValue()
            host.lines.append(String(cString: line))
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

    func close() {
        guard let engine else { return }
        kurogane_set_output_callback(engine, nil, nil)
        kurogane_destroy(engine)
        self.engine = nil
    }

    deinit { close() }
}
#endif
