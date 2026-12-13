import Foundation
import Security

enum AgentInfo {
    /// From CFBundleShortVersionString (mac/VERSION, written into Info.plist by build.sh).
    static let version: String = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0.0"

    static let supportDir: URL = {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
            ?? URL(fileURLWithPath: NSHomeDirectory() + "/Library/Application Support")
        return base.appendingPathComponent("MoniTool", isDirectory: true)
    }()

    /// "MacBook Air (Oleksandr)" as set in System Settings → General → Sharing.
    static var computerName: String {
        Host.current().localizedName ?? ProcessInfo.processInfo.hostName.replacingOccurrences(of: ".local", with: "")
    }
}

enum Log {
    private static let url: URL = {
        let dir = FileManager.default.urls(for: .libraryDirectory, in: .userDomainMask).first!
            .appendingPathComponent("Logs/MoniTool", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir.appendingPathComponent("agent.log")
    }()
    private static let queue = DispatchQueue(label: "monitool.log")
    private static let fmt: DateFormatter = {
        let f = DateFormatter()
        f.dateFormat = "yyyy-MM-dd HH:mm:ss"
        return f
    }()

    static func write(_ msg: String) {
        let line = "\(fmt.string(from: Date())) \(msg)\n"
        FileHandle.standardError.write(Data(line.utf8))
        queue.async {
            if let size = try? FileManager.default.attributesOfItem(atPath: url.path)[.size] as? Int, size > 1_000_000 {
                try? FileManager.default.removeItem(at: url)
            }
            if let h = try? FileHandle(forWritingTo: url) {
                h.seekToEndOfFile()
                h.write(Data(line.utf8))
                try? h.close()
            } else {
                try? Data(line.utf8).write(to: url)
            }
        }
    }
}

struct PairedDevice: Codable {
    var token: String
    var device: String
    var added: Date
    var lastSeen: Date
}

/// Persistent settings in ~/Library/Application Support/MoniTool/config.json (same meaning as the Windows agent's).
final class Config {
    private struct Stored: Codable {
        var id: String?
        var port: Int?
        var pingTarget: String?
        var pairCode: String?
        var allowControl: Bool?
        var devices: [PairedDevice]?
    }

    private let lock = NSLock()
    private(set) var id: String
    let port: Int
    let pingTarget: String
    private var _pairCode: String
    private var _allowControl: Bool
    private var _devices: [PairedDevice]

    /// The Mac's name as the phone shows it; follows a rename in System Settings.
    let name = AgentInfo.computerName

    private static var fileURL: URL { AgentInfo.supportDir.appendingPathComponent("config.json") }

    private init(_ s: Stored) {
        id = s.id ?? UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased()
        port = s.port ?? 47800
        pingTarget = s.pingTarget ?? "1.1.1.1"
        _pairCode = s.pairCode ?? Config.newCode()
        _allowControl = s.allowControl ?? true
        _devices = s.devices ?? []
    }

    static func load() -> Config {
        let dec = JSONDecoder()
        dec.dateDecodingStrategy = .iso8601
        if let data = try? Data(contentsOf: fileURL), let s = try? dec.decode(Stored.self, from: data) {
            return Config(s)
        }
        let c = Config(Stored())
        c.save()
        return c
    }

    func save() {
        lock.lock()
        let s = Stored(id: id, port: port, pingTarget: pingTarget, pairCode: _pairCode, allowControl: _allowControl, devices: _devices)
        lock.unlock()
        let enc = JSONEncoder()
        enc.outputFormatting = [.prettyPrinted, .sortedKeys]
        enc.dateEncodingStrategy = .iso8601
        do {
            try FileManager.default.createDirectory(at: AgentInfo.supportDir, withIntermediateDirectories: true)
            let data = try enc.encode(s)
            // tokens live here: only this user may read the file
            try data.write(to: Config.fileURL, options: .atomic)
            try FileManager.default.setAttributes([.posixPermissions: 0o600], ofItemAtPath: Config.fileURL.path)
        } catch {
            Log.write("config save: \(error)")
        }
    }

    var pairCode: String { lock.lock(); defer { lock.unlock() }; return _pairCode }
    var devices: [PairedDevice] { lock.lock(); defer { lock.unlock() }; return _devices }

    /// Paired phones may control this Mac (media, volume, pointer, keyboard, Dock apps, power).
    var allowControl: Bool {
        get { lock.lock(); defer { lock.unlock() }; return _allowControl }
        set { lock.lock(); _allowControl = newValue; lock.unlock(); save() }
    }

    static func newCode() -> String { String(format: "%06d", Int(secureRandom(4).reduce(0) { $0 << 8 | UInt32($1) } % 1_000_000)) }

    static func secureRandom(_ n: Int) -> [UInt8] {
        var b = [UInt8](repeating: 0, count: n)
        if SecRandomCopyBytes(kSecRandomDefault, n, &b) != errSecSuccess {
            for i in 0..<n { b[i] = UInt8.random(in: 0...255) }
        }
        return b
    }

    func checkCode(_ code: String) -> Bool {
        lock.lock(); defer { lock.unlock() }
        return Config.constantTimeEquals(code, _pairCode)
    }

    func findToken(_ token: String) -> PairedDevice? {
        guard !token.isEmpty else { return nil }
        lock.lock(); defer { lock.unlock() }
        return _devices.first { Config.constantTimeEquals($0.token, token) }
    }

    func touch(_ token: String) {
        lock.lock()
        if let i = _devices.firstIndex(where: { $0.token == token }) { _devices[i].lastSeen = Date() }
        lock.unlock()
    }

    func addDevice(_ device: String) -> PairedDevice {
        let name = device.trimmingCharacters(in: .whitespacesAndNewlines)
        let d = PairedDevice(
            token: Config.secureRandom(32).map { String(format: "%02x", $0) }.joined(),
            device: name.isEmpty ? "Телефон" : String(name.prefix(60)),
            added: Date(), lastSeen: Date())
        lock.lock()
        _devices.append(d)
        _pairCode = Config.newCode() // one code = one phone
        lock.unlock()
        save()
        return d
    }

    func forgetAll() {
        lock.lock()
        _devices.removeAll()
        _pairCode = Config.newCode()
        lock.unlock()
        save()
    }

    static func constantTimeEquals(_ a: String, _ b: String) -> Bool {
        let x = Array(a.utf8), y = Array(b.utf8)
        var diff = UInt8(x.count == y.count ? 0 : 1)
        for i in 0..<max(x.count, y.count) {
            diff |= (i < x.count ? x[i] : 0) ^ (i < y.count ? y[i] : 0)
        }
        return diff == 0
    }
}
