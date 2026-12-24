import Foundation
import KuroganeShogiC

enum KuroganeStudyProbe {
    enum Failure: Error {
        case initialization, command, incomplete
    }

    struct Result: Sendable {
        let bestMove: String
        let variations: [String]
        let elapsedSeconds: Double
    }

    private final class Output {
        var lines: [String] = []
    }

    static func run(evaluationDirectory: URL) async throws -> Result {
        try await Task.detached(priority: .utility) {
            let path = evaluationDirectory.path
            guard evaluationDirectory.isFileURL, !path.contains(where: { $0.isNewline }),
                  let handle = kurogane_create(128) else { throw Failure.initialization }
            let output = Output()
            let reference = Unmanaged.passRetained(output)
            defer {
                kurogane_set_output_callback(handle, nil, nil)
                kurogane_destroy(handle)
                reference.release()
            }
            kurogane_set_output_callback(handle, { line, context in
                guard let line, let context else { return }
                let sink = Unmanaged<Output>.fromOpaque(context).takeUnretainedValue()
                sink.lines.append(String(cString: line))
            }, reference.toOpaque())
            func send(_ text: String) throws {
                guard text.withCString({ kurogane_command(handle, $0) }) != 0 else {
                    throw Failure.command
                }
            }
            try send("usi")
            guard output.lines.contains("usiok") else { throw Failure.initialization }
            for option in ["EvalType value tsuyoura_micro", "EvalDir value \(path)",
                           "FV_SCALE value 24", "Threads value 1", "USI_Hash value 128",
                           "OwnBook value false", "MultiPV value 3"] {
                try send("setoption name \(option)")
            }
            try send("isready")
            guard output.lines.contains("info string active evaluator Tsuyoura-ou 11 micro"),
                  output.lines.contains("info string loaded Tsuyoura-ou 11 micro from \(path)"),
                  output.lines.contains("info string FV_SCALE 24"),
                  output.lines.last == "readyok" else { throw Failure.initialization }
            output.lines.removeAll()
            try send("usinewgame")
            try send("position startpos moves 7g7f 3c3d")
            let start = ProcessInfo.processInfo.systemUptime
            try send("go nodes 400000")
            let elapsed = ProcessInfo.processInfo.systemUptime - start
            guard let last = output.lines.last, last.hasPrefix("bestmove "),
                  let move = last.split(separator: " ").dropFirst().first,
                  move != "resign", move != "win", move != "none" else { throw Failure.incomplete }
            var byDepth: [Int: [Int: String]] = [:]
            for line in output.lines where line.hasPrefix("info ") {
                let fields = line.split(separator: " ")
                func number(_ key: Substring) -> Int? {
                    guard let index = fields.firstIndex(of: key), index + 1 < fields.count else { return nil }
                    return Int(fields[index + 1])
                }
                guard let depth = number("depth"), let rank = number("multipv"),
                      let pv = fields.firstIndex(of: "pv"), pv + 1 < fields.count,
                      fields.contains("score"), !fields.contains("upperbound"),
                      !fields.contains("lowerbound") else { continue }
                byDepth[depth, default: [:]][rank] = fields[(pv + 1)...].joined(separator: " ")
            }
            for depth in byDepth.keys.sorted(by: >) {
                let lines = (1...3).compactMap { byDepth[depth]?[$0] }
                let heads = lines.compactMap { $0.split(separator: " ").first }
                if heads.first == move && Set(heads).count == 3 {
                    return Result(bestMove: String(move), variations: lines, elapsedSeconds: elapsed)
                }
            }
            throw Failure.incomplete
        }.value
    }
}

@main
struct ProbeMain {
    static func main() async {
        guard CommandLine.arguments.count == 2 else { exit(2) }
        let directory = URL(fileURLWithPath: CommandLine.arguments[1], isDirectory: true)
        do {
            let result = try await KuroganeStudyProbe.run(evaluationDirectory: directory)
            print(result.bestMove, result.elapsedSeconds)
            for pv in result.variations { print(pv) }
        } catch {
            print("Probe failed: \(error)")
            exit(1)
        }
    }
}
