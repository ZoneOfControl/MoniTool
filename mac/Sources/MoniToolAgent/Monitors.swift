import AppKit
import CMacSys
import Foundation

/// Pings a host once per second with /sbin/ping; average latency of the last 5, jitter and loss over 30.
final class PingMonitor {
    private let host: String
    private let lock = NSLock()
    private var hist: [Double?] = []

    init(host: String) {
        self.host = host
        let t = Thread { [weak self] in self?.loop() }
        t.name = "ping"
        t.qualityOfService = .utility
        t.start()
    }

    private func loop() {
        while true {
            let start = Date()
            let rtt = once()
            lock.lock()
            hist.append(rtt)
            if hist.count > 30 { hist.removeFirst(hist.count - 30) }
            lock.unlock()
            let wait = 1.0 - Date().timeIntervalSince(start)
            if wait > 0 { Thread.sleep(forTimeInterval: wait) }
        }
    }

    private func once() -> Double? {
        let p = Process()
        p.executableURL = URL(fileURLWithPath: "/sbin/ping")
        p.arguments = ["-n", "-q", "-c", "1", "-W", "1000", host]
        let out = Pipe()
        p.standardOutput = out
        p.standardError = FileHandle.nullDevice
        do { try p.run() } catch { return nil }
        let data = out.fileHandleForReading.readDataToEndOfFile()
        p.waitUntilExit()
        guard p.terminationStatus == 0 else { return nil }
        // "round-trip min/avg/max/stddev = 12.345/12.345/12.345/0.000 ms"
        let s = String(decoding: data, as: UTF8.self)
        guard let eq = s.range(of: "= ", options: .backwards) else { return nil }
        let first = s[eq.upperBound...].split(separator: "/").first.map(String.init) ?? ""
        return Double(first)
    }

    func stats() -> (ping: Double?, jitter: Double?, loss: Double?) {
        lock.lock(); let h = hist; lock.unlock()
        if h.isEmpty { return (nil, nil, nil) }
        let ok = h.compactMap { $0 }
        let loss = (1000.0 * Double(h.count - ok.count) / Double(h.count)).rounded() / 10
        if ok.isEmpty { return (nil, nil, loss) }
        let recent = ok.suffix(5)
        let ping = (recent.reduce(0, +) / Double(recent.count) * 10).rounded() / 10
        var jitter: Double?
        if ok.count > 1 {
            let diffs = zip(ok, ok.dropFirst()).map { abs($0 - $1) }
            jitter = (diffs.reduce(0, +) / Double(diffs.count) * 10).rounded() / 10
        }
        return (ping, jitter, loss)
    }
}

/// Top processes by CPU, grouped by name, refreshed every 2 s (only this user's processes have counters).
final class ProcessMonitor {
    struct Info { let name: String; let cpu: Double; let mem: UInt64 }

    private var prev: [Int32: (cpu: UInt64, name: String)] = [:]
    private var prevTime: TimeInterval = 0
    private var nextRefresh: TimeInterval = 0
    private var cached: [Info] = []
    private(set) var count = 0
    private var buf = [mt_proc_t](repeating: mt_proc_t(), count: 4096)
    private let cores = Double(ProcessInfo.processInfo.activeProcessorCount)

    func top(_ n: Int) -> [Info] {
        let now = ProcessInfo.processInfo.systemUptime
        if now >= nextRefresh {
            refresh(now)
            nextRefresh = now + 2
        }
        return Array(cached.prefix(n))
    }

    private func refresh(_ now: TimeInterval) {
        let n = Int(mt_procs(&buf, Int32(buf.count)))
        count = Int(mt_proc_count())
        let dt = prevTime == 0 ? 0 : now - prevTime
        var groups: [String: (cpu: Double, mem: UInt64)] = [:]
        var seen: [Int32: (UInt64, String)] = [:]
        for i in 0..<n {
            var p = buf[i]
            let name = withUnsafePointer(to: &p.name) { $0.withMemoryRebound(to: CChar.self, capacity: 64) { String(cString: $0) } }
            guard p.ok != 0, !name.isEmpty else { continue }
            var cpu = 0.0
            if dt > 0, let old = prev[p.pid], old.name == name, p.cpu_ns >= old.cpu {
                cpu = Double(p.cpu_ns - old.cpu) / 1e9 / dt / cores * 100
            }
            seen[p.pid] = (p.cpu_ns, name)
            let g = groups[name] ?? (0, 0)
            groups[name] = (g.cpu + cpu, g.mem + p.mem)
        }
        prev = seen.mapValues { (cpu: $0.0, name: $0.1) }
        prevTime = now
        cached = groups.map { Info(name: $0.key, cpu: (max(0, $0.value.cpu) * 10).rounded() / 10, mem: $0.value.mem) }
            .sorted { $0.cpu != $1.cpu ? $0.cpu > $1.cpu : $0.mem > $1.mem }
    }
}

/// Wallpaper and the app in front, read on the main thread every 2 s.
final class VisualsWatcher {
    struct Foreground { let kind: String; let name: String; let full: Bool; let art: String? }

    private let lock = NSLock()
    private var _wall: String?
    private var _fg: Foreground?
    private var wallKey = ""
    private var timer: Timer?

    var wallpaperId: String? { lock.lock(); defer { lock.unlock() }; return _wall }
    var current: Foreground? { lock.lock(); defer { lock.unlock() }; return _fg }

    /// Call on the main thread.
    func start() {
        poll()
        timer = Timer.scheduledTimer(withTimeInterval: 2, repeats: true) { [weak self] _ in self?.poll() }
    }

    private func poll() {
        let wall = readWallpaper()
        let fg = readForeground()
        lock.lock()
        if let wall { _wall = wall }
        _fg = fg
        lock.unlock()
    }

    private func readWallpaper() -> String? {
        guard let screen = NSScreen.main, let url = NSWorkspace.shared.desktopImageURL(for: screen) else { return nil }
        let mtime = (try? FileManager.default.attributesOfItem(atPath: url.path)[.modificationDate] as? Date)?.timeIntervalSince1970 ?? 0
        let key = "\(url.path)|\(mtime)"
        if key == wallKey { return _wall }
        wallKey = key
        var isDir: ObjCBool = false
        guard FileManager.default.fileExists(atPath: url.path, isDirectory: &isDir), !isDir.boolValue,
              let img = NSImage(contentsOf: url), let jpg = ImageStore.encode(img, maxSide: 1920) else { return nil }
        let id = "w-" + ImageStore.hash(key)
        ImageStore.put(id, jpg, "image/jpeg")
        return id
    }

    private func readForeground() -> Foreground? {
        guard let app = NSWorkspace.shared.frontmostApplication, app.processIdentifier != getpid() else { return nil }
        let name = app.localizedName ?? app.bundleURL?.deletingPathExtension().lastPathComponent ?? ""
        let path = app.bundleURL?.path ?? app.executableURL?.path ?? ""
        let game = path.contains("/steamapps/common/")
        let icon = path.isEmpty ? nil : ImageStore.iconId(forPath: path, prefix: "i-", side: 256)
        return Foreground(kind: game ? "game" : "app", name: name, full: isFullScreen(pid: app.processIdentifier), art: icon)
    }

    /// A normal-level window of [pid] that covers a whole display.
    private func isFullScreen(pid: pid_t) -> Bool {
        guard let list = CGWindowListCopyWindowInfo([.optionOnScreenOnly, .excludeDesktopElements], kCGNullWindowID) as? [[String: Any]] else { return false }
        var displays = [CGDirectDisplayID](repeating: 0, count: 16)
        var n: UInt32 = 0
        CGGetActiveDisplayList(16, &displays, &n)
        let screens = displays.prefix(Int(n)).map { CGDisplayBounds($0) }
        for w in list {
            guard (w[kCGWindowOwnerPID as String] as? Int32) == pid, (w[kCGWindowLayer as String] as? Int) == 0,
                  let b = w[kCGWindowBounds as String] as? [String: CGFloat] else { continue }
            let r = CGRect(x: b["X"] ?? 0, y: b["Y"] ?? 0, width: b["Width"] ?? 0, height: b["Height"] ?? 0)
            if screens.contains(where: { abs($0.width - r.width) < 2 && abs($0.height - r.height) < 2 && abs($0.minX - r.minX) < 2 && abs($0.minY - r.minY) < 2 }) {
                return true
            }
        }
        return false
    }
}
