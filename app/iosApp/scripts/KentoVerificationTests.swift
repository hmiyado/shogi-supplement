import CryptoKit
import Foundation

@main
struct KentoVerificationTests {
    static func main() throws {
        let manager = FileManager.default
        let dir = manager.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try manager.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? manager.removeItem(at: dir) }
        let file = dir.appendingPathComponent("nn.bin")
        let assets = URL(fileURLWithPath: #filePath).deletingLastPathComponent()
            .appendingPathComponent("../../../docs/kento-assets").standardizedFileURL
        let version = try String(contentsOf: assets.appendingPathComponent("VERSION"), encoding: .utf8)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        try manager.copyItem(at: assets.appendingPathComponent(version + "/nn.bin"), to: file)
        let data = try Data(contentsOf: file)
        let hash = SHA256.hash(data: data)
        var reads = 0
        func verify(_ key: String = "original") -> Bool {
            var cache = KentoVerification(directory: dir)
            let result = cache.verify(file, relativePath: "nn.bin", expected: key) {
                reads += 1
                return key == "original" && (try? SHA256.hash(data: Data(contentsOf: file))) == hash
            }
            if result { cache.save() }
            return result
        }
        precondition(verify() && reads == 1)
        precondition(verify() && reads == 1)
        precondition(!verify("different") && reads == 2)
        try Data("broken".utf8).write(to: dir.appendingPathComponent(".verified.plist"))
        precondition(verify() && reads == 3)
        let date = try manager.attributesOfItem(atPath: file.path)[.modificationDate] as! Date
        let handle = try FileHandle(forWritingTo: file)
        try handle.write(contentsOf: Data([data[0] ^ 1]))
        try handle.close()
        try manager.setAttributes([.modificationDate: date], ofItemAtPath: file.path)
        precondition(!verify() && reads == 4)
        try data.write(to: file, options: .atomic)
        precondition(verify() && reads == 5)
        try manager.removeItem(at: file)
        precondition(!verify() && reads == 5)
        print("Passed with \(data.count) bytes")
    }
}
