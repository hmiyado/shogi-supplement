#if !DEBUG || !ENGINELESS || !targetEnvironment(simulator)
#error("Kurogane study experiment requires a Debug-Engineless simulator build")
#endif
import Foundation
import KuroganeShogiC
import SharedUi

enum KuroganeStudyHost {
    private final class Output {
        var lines: [String] = []
    }

    static func install() {
        KuroganeStudy.shared.search = { position in
            autoreleasepool { search(position) }
        }
    }

    private static func search(_ position: String) -> String {
        guard !Thread.isMainThread,
              let path = Bundle.main.path(forResource: "micro", ofType: nil),
              let engine = kurogane_create(128) else { return "" }
        let sink = Output()
        let context = Unmanaged.passRetained(sink)
        defer {
            kurogane_set_output_callback(engine, nil, nil)
            kurogane_destroy(engine)
            context.release()
        }
        kurogane_set_output_callback(engine, { line, data in
            guard let line, let data else { return }
            let output = Unmanaged<Output>.fromOpaque(data).takeUnretainedValue()
            output.lines.append(String(cString: line))
        }, context.toOpaque())
        func send(_ command: String) -> Bool {
            command.withCString { kurogane_command(engine, $0) != 0 }
        }
        guard send("usi"), sink.lines.last == "usiok" else { return "" }
        for option in ["EvalType value tsuyoura_micro", "EvalDir value \(path)", "FV_SCALE value 24",
                       "Threads value 1", "OwnBook value false", "MultiPV value 3", "VerifyMate value true"] {
            guard send("setoption name \(option)") else { return "" }
        }
        guard send("isready"), sink.lines.last == "readyok",
              sink.lines.contains("info string active evaluator Tsuyoura-ou 11 micro"),
              sink.lines.contains("info string loaded Tsuyoura-ou 11 micro from \(path)"),
              sink.lines.contains("info string FV_SCALE 24") else { return "" }
        sink.lines.removeAll()
        guard send("usinewgame"), send(position), send("go nodes 400000"),
              sink.lines.last?.hasPrefix("bestmove ") == true else { return "" }
        NSLog("KuroganeStudy completed 400000 nodes MultiPV 3")
        return sink.lines.joined(separator: "\n")
    }
}
