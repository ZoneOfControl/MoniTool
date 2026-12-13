import AppKit
import CoreAudio
import AudioToolbox

/// The phone's remote deck: what plays and how loud (pushed as {"t":"deck"}), the Dock apps it may start,
/// and the commands it sends. The phone never sends a path: it launches only apps kept in this Mac's Dock, by id.
final class Deck {
    private let cfg: Config
    private let lock = NSLock()
    private var version = 0
    private var data = Data("{}".utf8)
    private var last = ""
    private var active = false
    private var media: [String: Any]?
    private var mediaArtKey = ""
    private var mediaArt: String?
    private var pins: [(id: String, name: String, icon: String?, url: URL)] = []
    private var pinsKey = ""
    private let input = DispatchQueue(label: "input")

    init(cfg: Config) {
        self.cfg = cfg
        let t = Thread { [weak self] in
            var tick = 0
            while let self = self {
                if tick % 7 == 0 { self.readPins() }
                self.build()
                tick += 1
                Thread.sleep(forTimeInterval: 0.7)
            }
        }
        t.name = "deck"
        t.start()
        // Music / Spotify are asked through AppleScript, which wants the main thread
        Timer.scheduledTimer(withTimeInterval: 1.5, repeats: true) { [weak self] _ in
            guard let self = self, self.isActive else { return }
            let m = self.readMedia()
            self.lock.lock(); self.media = m; self.lock.unlock()
        }
    }

    private var isActive: Bool { lock.lock(); defer { lock.unlock() }; return active }

    /// Only while a phone shows the remote are the players asked what they play.
    func setActive(_ on: Bool) {
        lock.lock(); active = on; if !on { media = nil }; lock.unlock()
    }

    func latest() -> (Int, Data) {
        lock.lock(); defer { lock.unlock() }
        return (version, data)
    }

    private func build() {
        let (vol, mute) = Audio.get()
        lock.lock()
        var o: [String: Any] = ["t": "deck", "allow": cfg.allowControl, "mute": mute,
                                "pins": pins.map { p -> [String: Any] in
                                    var d: [String: Any] = ["id": p.id, "name": p.name]
                                    if let i = p.icon { d["icon"] = i }
                                    return d
                                }]
        if let v = vol { o["vol"] = (Double(v) * 1000).rounded() / 1000 }
        if let m = media { o["media"] = m }
        lock.unlock()
        guard let d = try? JSONSerialization.data(withJSONObject: o, options: [.sortedKeys]) else { return }
        let s = String(decoding: d, as: UTF8.self)
        lock.lock()
        if s != last { last = s; data = d; version += 1 }
        lock.unlock()
    }

    /* ================================================================ now playing */

    private static let players = [("com.spotify.client", "Spotify"), ("com.apple.Music", "Music")]

    /// What Spotify or Music plays. Since macOS 15.4 apps cannot read the system-wide "Now Playing",
    /// so browsers and other players are not shown; their play / next / previous still work through the media keys.
    private func readMedia() -> [String: Any]? {
        let running = Set(NSWorkspace.shared.runningApplications.compactMap { $0.bundleIdentifier })
        var best: [String: Any]?
        for (bundle, app) in Deck.players where running.contains(bundle) {
            guard let m = query(app) else { continue }
            if m["playing"] as? Bool == true { return m }
            if best == nil { best = m }
        }
        return best
    }

    private func query(_ app: String) -> [String: Any]? {
        let art = app == "Spotify" ? " & \"\\n\" & (artwork url of t)" : ""
        let dur = app == "Spotify" ? "((duration of t) / 1000)" : "(duration of t)"
        let src = """
        tell application "\(app)"
            if player state is stopped then return ""
            set t to current track
            return (name of t) & "\\n" & (artist of t) & "\\n" & (player state as string) & "\\n" & (player position as string) & "\\n" & (\(dur) as string)\(art)
        end tell
        """
        var err: NSDictionary?
        guard let out = NSAppleScript(source: src)?.executeAndReturnError(&err).stringValue, !out.isEmpty else { return nil }
        let f = out.components(separatedBy: "\n")
        guard f.count >= 5, !f[0].isEmpty else { return nil }
        func num(_ s: String) -> Double? { Double(s.replacingOccurrences(of: ",", with: ".")) }
        var m: [String: Any] = ["title": f[0], "artist": f[1], "app": app, "playing": f[2] == "playing"]
        if let p = num(f[3]) { m["pos"] = p.rounded() }
        if let d = num(f[4]), d > 0 { m["dur"] = d.rounded() }
        let key = "\(f[0])|\(f[1])|\(app)"
        if key != mediaArtKey {
            mediaArtKey = key
            mediaArt = nil
            if app == "Spotify", f.count >= 6, let url = URL(string: f[5]) { fetchArt(url, key) } else if app == "Music" { musicArt(key) }
        }
        if let a = mediaArt { m["art"] = a }
        return m
    }

    private func fetchArt(_ url: URL, _ key: String) {
        URLSession.shared.dataTask(with: url) { [weak self] data, _, _ in
            guard let self = self, let data = data, let img = NSImage(data: data),
                  let jpg = ImageStore.encode(img, maxSide: 600) else { return }
            let id = "m-" + ImageStore.hash(key)
            ImageStore.shared.put(id, jpg, "image/jpeg")
            DispatchQueue.main.async { if self.mediaArtKey == key { self.mediaArt = id } }
        }.resume()
    }

    private func musicArt(_ key: String) {
        let src = "tell application \"Music\" to return data of artwork 1 of current track"
        var err: NSDictionary?
        guard let d = NSAppleScript(source: src)?.executeAndReturnError(&err).data, let img = NSImage(data: d),
              let jpg = ImageStore.encode(img, maxSide: 600) else { return }
        let id = "m-" + ImageStore.hash(key)
        ImageStore.shared.put(id, jpg, "image/jpeg")
        mediaArt = id
    }

    /* ================================================================ Dock apps */

    private static let dockPlist = FileManager.default.homeDirectoryForCurrentUser
        .appendingPathComponent("Library/Preferences/com.apple.dock.plist")

    private func readPins() {
        let mod = (try? Deck.dockPlist.resourceValues(forKeys: [.contentModificationDateKey]).contentModificationDate)?.timeIntervalSince1970 ?? 0
        let key = "\(mod)"
        if key == pinsKey {
            // ImageStore keeps only the last 40 images: put evicted icons back
            lock.lock(); let current = pins; lock.unlock()
            for p in current where p.icon != nil && !ImageStore.shared.has(p.icon!) { _ = icon(p.url, p.icon!) }
            return
        }
        pinsKey = key
        guard let dict = NSDictionary(contentsOf: Deck.dockPlist), let apps = dict["persistent-apps"] as? [[String: Any]] else { return }
        var list: [(String, String, String?, URL)] = []
        for a in apps.prefix(16) {
            guard let tile = a["tile-data"] as? [String: Any], let file = tile["file-data"] as? [String: Any],
                  let s = file["_CFURLString"] as? String else { continue }
            let url = s.hasPrefix("file://") ? URL(string: s) : URL(fileURLWithPath: s)
            guard let u = url else { continue }
            let name = (tile["file-label"] as? String) ?? u.deletingPathExtension().lastPathComponent
            let id = ImageStore.hash(u.path.lowercased())
            let iconId = "p-" + id
            list.append((id, name, icon(u, iconId) ? iconId : nil, u))
        }
        lock.lock(); pins = list; lock.unlock()
    }

    private func icon(_ url: URL, _ id: String) -> Bool {
        if ImageStore.shared.has(id) { return true }
        guard let img = NSWorkspace.shared.icon(forFile: url.path).copy() as? NSImage else { return false }
        img.size = NSSize(width: 128, height: 128)
        guard let png = ImageStore.encode(img, maxSide: 128, png: true) else { return false }
        ImageStore.shared.put(id, png, "image/png")
        return true
    }

    /* ================================================================ commands */

    func run(_ m: [String: Any]) {
        func s(_ k: String) -> String { m[k] as? String ?? "" }
        func d(_ k: String) -> Double { (m[k] as? Double) ?? (m[k] as? Int).map(Double.init) ?? 0 }
        let a = s("a")
        switch a {
        case "vol":
            Audio.set(Float(max(0, min(1, d("v")))))
            build()
        case "mute":
            Audio.toggleMute()
            build()
        case "launch":
            lock.lock(); let p = pins.first { $0.id == s("id") }; lock.unlock()
            if let p = p {
                DispatchQueue.main.async {
                    NSWorkspace.shared.openApplication(at: p.url, configuration: NSWorkspace.OpenConfiguration())
                }
            }
        case "power":
            power(s("k"))
        default:
            // everything else types or points on this Mac and needs the Accessibility permission
            input.async {
                guard Input.trusted() else { return }
                switch a {
                case "media": Input.media(s("k"))
                case "move": Input.move(d("dx"), d("dy"))
                case "click": Input.click(s("b"))
                case "btn": Input.button(s("b"), isDown: (m["down"] as? Bool) ?? false)
                case "scroll": Input.scroll(d("dy"), d("dx"))
                case "keys": Input.keys(s("k"))
                case "text": let t = s("s"); if t.count <= 2000 { Input.text(t) }
                default: break
                }
            }
        }
    }

    private func power(_ k: String) {
        switch k {
        case "lock":
            input.async { if Input.trusted() { Input.keys("ctrl+cmd+q") } }
        case "screen":
            shell("/usr/bin/pmset", ["displaysleepnow"])
        case "sleep":
            shell("/usr/bin/pmset", ["sleepnow"])
        case "restart", "shutdown":
            // System Events asks apps to quit nicely, like the Apple menu does; macOS asks once for permission
            let verb = k == "restart" ? "restart" : "shut down"
            DispatchQueue.main.async {
                var err: NSDictionary?
                NSAppleScript(source: "tell application \"System Events\" to \(verb)")?.executeAndReturnError(&err)
                if let e = err { Log.write("power \(k): \(e)") }
            }
        default:
            break
        }
    }

    private func shell(_ path: String, _ args: [String]) {
        let p = Process()
        p.executableURL = URL(fileURLWithPath: path)
        p.arguments = args
        try? p.run()
    }
}

/* ======================================================================= volume */

/// Volume and mute of the default output device. Some outputs (HDMI, some USB DACs) have no volume of their own.
enum Audio {
    private static func device() -> AudioDeviceID? {
        var id = AudioDeviceID(0)
        var size = UInt32(MemoryLayout<AudioDeviceID>.size)
        var addr = AudioObjectPropertyAddress(mSelector: kAudioHardwarePropertyDefaultOutputDevice,
                                              mScope: kAudioObjectPropertyScopeGlobal, mElement: kAudioObjectPropertyElementMain)
        guard AudioObjectGetPropertyData(AudioObjectID(kAudioObjectSystemObject), &addr, 0, nil, &size, &id) == noErr, id != 0 else { return nil }
        return id
    }

    private static var volumeAddr = AudioObjectPropertyAddress(
        mSelector: kAudioHardwareServiceDeviceProperty_VirtualMainVolume,
        mScope: kAudioDevicePropertyScopeOutput, mElement: kAudioObjectPropertyElementMain)
    private static var muteAddr = AudioObjectPropertyAddress(
        mSelector: kAudioDevicePropertyMute, mScope: kAudioDevicePropertyScopeOutput, mElement: kAudioObjectPropertyElementMain)

    static func get() -> (Float?, Bool) {
        guard let dev = device() else { return (nil, false) }
        var vol = Float32(0)
        var size = UInt32(MemoryLayout<Float32>.size)
        let v: Float? = AudioObjectHasProperty(dev, &volumeAddr) &&
            AudioObjectGetPropertyData(dev, &volumeAddr, 0, nil, &size, &vol) == noErr ? vol : nil
        var mute = UInt32(0)
        size = UInt32(MemoryLayout<UInt32>.size)
        let m = AudioObjectHasProperty(dev, &muteAddr) && AudioObjectGetPropertyData(dev, &muteAddr, 0, nil, &size, &mute) == noErr && mute != 0
        return (v, m)
    }

    static func set(_ v: Float) {
        guard let dev = device() else { return }
        var vol = Float32(v)
        AudioObjectSetPropertyData(dev, &volumeAddr, 0, nil, UInt32(MemoryLayout<Float32>.size), &vol)
        if v > 0 { setMute(dev, false) }
    }

    static func toggleMute() {
        guard let dev = device() else { return }
        setMute(dev, !get().1)
    }

    private static func setMute(_ dev: AudioDeviceID, _ on: Bool) {
        var m = UInt32(on ? 1 : 0)
        AudioObjectSetPropertyData(dev, &muteAddr, 0, nil, UInt32(MemoryLayout<UInt32>.size), &m)
    }
}
