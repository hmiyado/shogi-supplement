import Foundation

struct KentoVerification {
    private struct Stamp: Codable, Equatable {
        let hash: String
        let inode: UInt64
        let size: Int64
        let modified: Int
        let modifiedNanos: Int
        let changed: Int
        let changedNanos: Int

        init?(_ file: URL, hash: String) {
            var info = stat()
            guard lstat(file.path, &info) == 0, info.st_mode & S_IFMT == S_IFREG else { return nil }
            self.hash = hash
            inode = info.st_ino
            size = info.st_size
            modified = info.st_mtimespec.tv_sec
            modifiedNanos = info.st_mtimespec.tv_nsec
            changed = info.st_ctimespec.tv_sec
            changedNanos = info.st_ctimespec.tv_nsec
        }
    }

    private let index: URL
    private var records: [String: Stamp]
    private var dirty = false

    init(directory: URL) {
        index = directory.appendingPathComponent(".verified.plist")
        records = (try? PropertyListDecoder().decode([String: Stamp].self, from: Data(contentsOf: index))) ?? [:]
    }

    mutating func verify(_ file: URL, relativePath: String, expected: String, check: () -> Bool) -> Bool {
        guard let stamp = Stamp(file, hash: expected) else { return false }
        if records[relativePath] == stamp { return true }
        guard check(), Stamp(file, hash: expected) == stamp else { return false }
        records[relativePath] = stamp
        dirty = true
        return true
    }

    func save() {
        guard dirty else { return }
        try? PropertyListEncoder().encode(records).write(to: index, options: .atomic)
    }
}
