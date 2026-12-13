import AppKit
import CMacSys
import Foundation

/// The phone's remote deck: volume and the Dock's apps (pushed as {"t":"deck"}), and the commands the phone may send.
/// The phone never sends a program path: it launches only apps kept in this Mac's Dock, by id.
final class Deck {
    struct Pin { let id: String; let name: String; let icon: String?; let url: URL }

    private let cfg: Config
    private let lock = NSLock()
    private var _latest = Data("{}".utf8)
    private var _version: Int64 = 0
    private var pins: [Pin] = []
    private var pinsKey = ""
    private let stateQueue = DispatchQueue(label: "monitool.deck")
    /// Commands run in order on their own queue, so a slow one (pmset) never holds up the network.
    private let cmdQueue = DispatchQueue(label: "monitool.cmd", qos: .userInteractive)

    init(cfg: Config) {
        self.cfg = cfg
        stateQueue.async { self.loop() }
    }

    func latest() -> (Int64, Data) { lock.lock(); defer { lock.unlock() }; return (_version, _latest) }

    /* ================================================================ state */

    private var lastJson = ""
    private var lastPinsCheck: TimeInterval = 0

    private func loop() {
        refresh()
        stateQueue.asyncAfter(deadline: .now() + 0.5) { self.loop() }
    }

    private func refresh() {
        let now = ProcessInfo.processInfo.systemUptime
        if now - lastPinsCheck > 5 { lastPinsCheck = now; readPins() }
        var vol: Float = -1
        var mute: Int32 = 0
        let ok = mt_volume_get(&vol, &mute) == 0
        var o: [String: Any] = [
            "t": "deck",
            "allow": cfg.allowControl,
            "mute": ok && mute != 0,
            "pins": pins.map { p -> [String: Any] in
                var d: [String: Any] = ["id": p.id, "name": p.name]
                d["icon"] = p.icon
                return d
            },
        ]
        if ok { o["vol"] = (Double(vol) * 1000).rounded() / 1000 }
        guard let data = try? JSONSerialization.data(withJSONObject: o, options: [.sortedKeys]) else { return }
        let json = String(decoding: data, as: UTF8.self)
        if json != lastJson {
            lastJson = json
            lock.lock(); _latest = data; _version += 1; lock.unlock()
        }
    }

    /// Apps kept in the Dock (com.apple.dock persistent-apps), in Dock order.
    private func readPins() {
        CFPreferencesAppSynchronize("com.apple.dock" as CFString)
        let apps = CFPreferencesCopyAppValue("persistent-apps" as CFString, "com.apple.dock" as CFString) as? [[String: Any]] ?? []
        var found: [(String, URL)] = []
        for a in apps {
            guard let td = a["tile-data"] as? [String: Any],
                  let fd = td["file-data"] as? [String: Any],
                  let s = fd["_CFURLString"] as? String else { continue }
            let url = s.hasPrefix("file://") ? URL(string: s) : URL(fileURLWithPath: s)
            guard let url, FileManager.default.fileExists(atPath: url.path) else { continue }
            let label = td["file-label"] as? String ?? url.deletingPathExtension().lastPathComponent
            found.append((label, url))
        }
        let key = found.map { $0.1.path }.joined(separator: "|")
        let evicted = pins.contains { $0.icon != nil && !ImageStore.has($0.icon!) }
        guard key != pinsKey || evicted else { return }
        pinsKey = key
        // icons are drawn with AppKit: on the main thread (it never waits on this queue)
        pins = DispatchQueue.main.sync {
            found.prefix(16).map { label, url in
                Pin(id: ImageStore.hash(url.path.lowercased()), name: label,
                    icon: ImageStore.iconId(forPath: url.path, prefix: "p-"), url: url)
            }
        }
    }

    /* ================================================================ commands */

    /// Runs one {"t":"cmd"} from a paired phone; ignored when control is off on this Mac.
    func run(_ m: [String: Any], from device: String) {
        guard cfg.allowControl else { return }
        func s(_ k: String) -> String { m[k] as? String ?? "" }
        func d(_ k: String) -> Double { (m[k] as? NSNumber)?.doubleValue ?? 0 }
        let a = s("a")
        cmdQueue.async { [self] in
            switch a {
            case "media": Input.media(s("k"))
            case "vol":
                mt_volume_set(Float(min(1, max(0, d("v")))))
                stateQueue.async { self.refresh() }
            case "mute":
                var v: Float = 0, mute: Int32 = 0
                if mt_volume_get(&v, &mute) == 0 { mt_mute_set(mute != 0 ? 0 : 1) }
                stateQueue.async { self.refresh() }
            case "move": Input.move(dx: d("dx"), dy: d("dy"))
            case "click": Input.click(s("b"))
            case "btn": Input.button(s("b"), down: m["down"] as? Bool ?? false)
            case "scroll": Input.scroll(dy: d("dy"), dx: d("dx"))
            case "keys": Input.keys(s("k"))
            case "text":
                let t = s("s")
                if t.count <= 2000 { Input.text(t) }
            case "launch": launch(s("id"))
            case "power": power(s("k"), device: device)
            default: break
            }
        }
    }

    private func launch(_ id: String) {
        let pin: Pin? = stateQueue.sync { pins.first { $0.id == id } }
        guard let pin else { return }
        Log.write("launch: \(pin.name)")
        NSWorkspace.shared.openApplication(at: pin.url, configuration: NSWorkspace.OpenConfiguration()) { _, err in
            if let err { Log.write("launch \(pin.name): \(err.localizedDescription)") }
        }
    }

    private func power(_ k: String, device: String) {
        Log.write("power \(k) from \(device)")
        switch k {
        case "lock":
            if mt_lock_screen() != 0 { Input.keys("macctrl+cmd+q") }
        case "screen": run("/usr/bin/pmset", ["displaysleepnow"])
        case "sleep": run("/usr/bin/pmset", ["sleepnow"])
        // loginwindow's "really restart / shut down" events: no confirmation dialog, apps are asked to quit
        case "restart": run("/usr/bin/osascript", ["-e", "tell application \"loginwindow\" to «event aevtrrst»"])
        case "shutdown": run("/usr/bin/osascript", ["-e", "tell application \"loginwindow\" to «event aevtrsdn»"])
        default: break
        }
    }

    private func run(_ exe: String, _ args: [String]) {
        let p = Process()
        p.executableURL = URL(fileURLWithPath: exe)
        p.arguments = args
        do { try p.run() } catch { Log.write("\(exe): \(error)") }
    }
}
