import Foundation
import Security

struct PairedDevice: Codable {
    var token: String
    var device: String
    var added: Date
    var lastSeen: Date
}

/// Persistent agent settings in ~/Library/Application Support/MoniTool/config.json.
final class Config {
    var id: String
    var name: String
    var port: Int
    var pingTarget: String
    var pairCode: String
    /// Paired phones may control this Mac (media, volume, mouse, keyboard, Dock apps, power).
    var allowControl: Bool
    var devices: [PairedDevice]

    private let lock = NSLock()

    static let dir: URL = {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        return base.appendingPathComponent("MoniTool", isDirectory: true)
    }()
    private static let file = dir.appendingPathComponent("config.json")

    /// What is written to disk; every field optional so older files still load.
    private struct Stored: Codable {
        var id: String?
        var name: String?
        var port: Int?
        var pingTarget: String?
        var pairCode: String?
        var allowControl: Bool?
        var devices: [PairedDevice]?
    }

    private init(_ s: Stored) {
        id = s.id ?? UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased()
        name = s.name ?? (Host.current().localizedName ?? "Mac")
        port = s.port ?? 47800
        pingTarget = s.pingTarget ?? "1.1.1.1"
        pairCode = s.pairCode ?? Config.newCode()
        allowControl = s.allowControl ?? true
        devices = s.devices ?? []
    }

    static func load() -> Config {
        let dec = JSONDecoder()
        dec.dateDecodingStrategy = .iso8601
        if let data = try? Data(contentsOf: file), let s = try? dec.decode(Stored.self, from: data) {
            return Config(s)
        }
        let c = Config(Stored())
        c.save()
        return c
    }

    func save() {
        lock.lock(); defer { lock.unlock() }
        let enc = JSONEncoder()
        enc.outputFormatting = [.prettyPrinted, .sortedKeys]
        enc.dateEncodingStrategy = .iso8601
        let s = Stored(id: id, name: name, port: port, pingTarget: pingTarget, pairCode: pairCode,
                       allowControl: allowControl, devices: devices)
        guard let data = try? enc.encode(s) else { return }
        try? FileManager.default.createDirectory(at: Config.dir, withIntermediateDirectories: true)
        try? data.write(to: Config.file, options: .atomic)
    }

    static func newCode() -> String { String(format: "%06d", Int.random(in: 0..<1_000_000)) }

    func findToken(_ token: String) -> PairedDevice? {
        guard !token.isEmpty else { return nil }
        lock.lock(); defer { lock.unlock() }
        return devices.first { constantTimeEqual($0.token, token) }
    }

    func touch(_ token: String) {
        lock.lock()
        if let i = devices.firstIndex(where: { $0.token == token }) { devices[i].lastSeen = Date() }
        lock.unlock()
    }

    func addDevice(_ device: String) -> PairedDevice {
        var bytes = [UInt8](repeating: 0, count: 32)
        _ = SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes)
        let name = device.trimmingCharacters(in: .whitespaces)
        let d = PairedDevice(
            token: bytes.map { String(format: "%02x", $0) }.joined(),
            device: name.isEmpty ? L.phone : String(name.prefix(60)),
            added: Date(), lastSeen: Date())
        lock.lock()
        devices.append(d)
        pairCode = Config.newCode() // one code = one phone
        lock.unlock()
        save()
        return d
    }

    func forgetAll() {
        lock.lock()
        devices.removeAll()
        pairCode = Config.newCode()
        lock.unlock()
        save()
    }

    func setAllowControl(_ v: Bool) {
        allowControl = v
        save()
    }
}

private func constantTimeEqual(_ a: String, _ b: String) -> Bool {
    let x = Array(a.utf8), y = Array(b.utf8)
    guard x.count == y.count else { return false }
    var diff: UInt8 = 0
    for i in 0..<x.count { diff |= x[i] ^ y[i] }
    return diff == 0
}

/// ~/Library/Application Support/MoniTool/agent.log, kept under 1 MB.
enum Log {
    private static let queue = DispatchQueue(label: "log")
    private static let file = Config.dir.appendingPathComponent("agent.log")

    static func write(_ msg: String) {
        let line = "\(ISO8601DateFormatter().string(from: Date())) \(msg)\n"
        queue.async {
            try? FileManager.default.createDirectory(at: Config.dir, withIntermediateDirectories: true)
            if let size = (try? FileManager.default.attributesOfItem(atPath: file.path))?[.size] as? Int, size > 1_000_000 {
                try? FileManager.default.removeItem(at: file)
            }
            if let h = try? FileHandle(forWritingTo: file) {
                h.seekToEndOfFile()
                h.write(Data(line.utf8))
                try? h.close()
            } else {
                try? Data(line.utf8).write(to: file)
            }
        }
    }
}
