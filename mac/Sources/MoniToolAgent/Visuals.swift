import AppKit
import CryptoKit

/// Images the phone downloads from /img/{id}: wallpaper, app icons, album art. Ids are content hashes,
/// so the phone caches them forever; only the last 40 are kept here.
final class ImageStore {
    static let shared = ImageStore()
    private var images: [String: (data: Data, type: String)] = [:]
    private var order: [String] = []
    private let lock = NSLock()

    func put(_ id: String, _ data: Data, _ type: String) {
        lock.lock(); defer { lock.unlock() }
        if images[id] == nil { order.append(id) }
        images[id] = (data, type)
        while order.count > 40 { images[order.removeFirst()] = nil }
    }

    func has(_ id: String) -> Bool { lock.lock(); defer { lock.unlock() }; return images[id] != nil }
    func get(_ id: String) -> (data: Data, type: String)? { lock.lock(); defer { lock.unlock() }; return images[id] }

    static func hash(_ s: String) -> String {
        Insecure.SHA1.hash(data: Data(s.utf8)).prefix(8).map { String(format: "%02x", $0) }.joined()
    }

    /// Fits [img] into maxSide px; JPEG, or PNG when [png] (icons with transparency).
    static func encode(_ img: NSImage, maxSide: CGFloat, png: Bool = false) -> Data? {
        var rect = CGRect(origin: .zero, size: img.size)
        guard let cg = img.cgImage(forProposedRect: &rect, context: nil, hints: nil) else { return nil }
        let w0 = CGFloat(cg.width), h0 = CGFloat(cg.height)
        let scale = min(1, maxSide / max(w0, h0))
        let w = max(1, Int(w0 * scale)), h = max(1, Int(h0 * scale))
        guard let ctx = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0,
                                  space: CGColorSpaceCreateDeviceRGB(),
                                  bitmapInfo: png ? CGImageAlphaInfo.premultipliedLast.rawValue : CGImageAlphaInfo.noneSkipLast.rawValue)
        else { return nil }
        ctx.interpolationQuality = .high
        ctx.draw(cg, in: CGRect(x: 0, y: 0, width: w, height: h))
        guard let out = ctx.makeImage() else { return nil }
        let rep = NSBitmapImageRep(cgImage: out)
        return png ? rep.representation(using: .png, properties: [:])
                   : rep.representation(using: .jpeg, properties: [.compressionFactor: 0.85])
    }
}

/// The desktop wallpaper and the app in front, refreshed every 2 s on the main thread (AppKit wants it there).
final class Visuals {
    private let lock = NSLock()
    private var wall: String?
    private var fg: [String: Any]?
    private var wallKey = ""

    init() {
        DispatchQueue.main.async { self.refresh() }
        Timer.scheduledTimer(withTimeInterval: 2, repeats: true) { [weak self] _ in self?.refresh() }
    }

    func current() -> (String?, [String: Any]?) {
        lock.lock(); defer { lock.unlock() }
        return (wall, fg)
    }

    private func refresh() {
        let w = readWallpaper()
        let f = readForeground()
        lock.lock(); wall = w; fg = f; lock.unlock()
    }

    private func readWallpaper() -> String? {
        guard let screen = NSScreen.main, let url = NSWorkspace.shared.desktopImageURL(for: screen) else { return wall }
        let mod = (try? url.resourceValues(forKeys: [.contentModificationDateKey]).contentModificationDate)?.timeIntervalSince1970 ?? 0
        let key = "\(url.path)|\(mod)"
        if key == wallKey, let w = wall, ImageStore.shared.has(w) { return w }
        wallKey = key
        let id = "w-" + ImageStore.hash(key)
        if ImageStore.shared.has(id) { return id }
        // a folder (dynamic / shuffled wallpapers) has no single picture
        guard let img = NSImage(contentsOf: url), let data = ImageStore.encode(img, maxSide: 1600) else { return nil }
        ImageStore.shared.put(id, data, "image/jpeg")
        return id
    }

    /// The app in front: its icon, whether its window covers the screen, and "game" for Steam games.
    private func readForeground() -> [String: Any]? {
        guard let app = NSWorkspace.shared.frontmostApplication, app.processIdentifier != getpid() else { return fg }
        let name = app.localizedName ?? app.bundleURL?.deletingPathExtension().lastPathComponent ?? "?"
        if app.bundleIdentifier == "com.apple.finder" { return nil } // the desktop
        let path = app.bundleURL?.path ?? app.executableURL?.path ?? ""
        let isGame = path.contains("/steamapps/common/") || app.activationPolicy == .regular && Visuals.isGameCategory(app)
        let id = "i-" + ImageStore.hash(path.isEmpty ? name : path)
        if !ImageStore.shared.has(id), let icon = app.icon?.copy() as? NSImage {
            icon.size = NSSize(width: 256, height: 256)
            if let png = ImageStore.encode(icon, maxSide: 256, png: true) { ImageStore.shared.put(id, png, "image/png") }
        }
        let full = Visuals.coversScreen(app.processIdentifier)
        var f: [String: Any] = ["kind": isGame ? "game" : "app", "name": name, "full": full, "icon": true]
        if ImageStore.shared.has(id) { f["art"] = id }
        return f
    }

    private static var categoryCache: [String: Bool] = [:]

    /// LSApplicationCategoryType "public.app-category.*-games" in the app's Info.plist.
    private static func isGameCategory(_ app: NSRunningApplication) -> Bool {
        guard let url = app.bundleURL else { return false }
        if let c = categoryCache[url.path] { return c }
        let cat = (Bundle(url: url)?.object(forInfoDictionaryKey: "LSApplicationCategoryType") as? String) ?? ""
        let g = cat.hasSuffix("games")
        categoryCache[url.path] = g
        return g
    }

    /// A normal-level window of [pid] at least as large as the screen it is on (full screen or maximized game).
    private static func coversScreen(_ pid: pid_t) -> Bool {
        guard let list = CGWindowListCopyWindowInfo([.optionOnScreenOnly, .excludeDesktopElements], kCGNullWindowID) as? [[String: Any]]
        else { return false }
        let screens = NSScreen.screens.map { $0.frame.size }
        for w in list {
            guard (w[kCGWindowOwnerPID as String] as? Int32) == pid, (w[kCGWindowLayer as String] as? Int) == 0,
                  let b = w[kCGWindowBounds as String] as? [String: CGFloat], let ww = b["Width"], let hh = b["Height"] else { continue }
            if screens.contains(where: { ww >= $0.width && hh >= $0.height }) { return true }
        }
        return false
    }
}
