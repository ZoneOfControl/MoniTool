import AppKit
import CryptoKit
import Foundation

/// Images served at GET /img/{id}: wallpaper, front app icon, Dock app icons. Keeps the 40 newest.
enum ImageStore {
    private static let lock = NSLock()
    private static var images: [String: (data: Data, type: String)] = [:]
    private static var order: [String] = []

    static func put(_ id: String, _ data: Data, _ type: String) {
        lock.lock(); defer { lock.unlock() }
        if images[id] == nil { order.append(id) }
        images[id] = (data, type)
        while order.count > 40 { images[order.removeFirst()] = nil }
    }

    static func has(_ id: String) -> Bool { lock.lock(); defer { lock.unlock() }; return images[id] != nil }

    static func get(_ id: String) -> (data: Data, type: String)? { lock.lock(); defer { lock.unlock() }; return images[id] }

    static func hash(_ s: String) -> String {
        Insecure.SHA1.hash(data: Data(s.utf8)).prefix(8).map { String(format: "%02x", $0) }.joined()
    }

    /// Draws [image] into at most [maxSide] px and encodes it as JPEG, or PNG when [png] (keeps transparency).
    static func encode(_ image: NSImage, maxSide: CGFloat, png: Bool = false) -> Data? {
        var size = image.size
        if let rep = image.representations.max(by: { $0.pixelsWide < $1.pixelsWide }), rep.pixelsWide > 0 {
            size = NSSize(width: rep.pixelsWide, height: rep.pixelsHigh)
        }
        guard size.width > 0, size.height > 0 else { return nil }
        let scale = min(1, maxSide / max(size.width, size.height))
        let w = max(1, Int(size.width * scale)), h = max(1, Int(size.height * scale))
        guard let rep = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: w, pixelsHigh: h, bitsPerSample: 8,
                                         samplesPerPixel: 4, hasAlpha: true, isPlanar: false,
                                         colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0) else { return nil }
        rep.size = NSSize(width: w, height: h)
        NSGraphicsContext.saveGraphicsState()
        NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep: rep)
        NSGraphicsContext.current?.imageInterpolation = .high
        if !png {
            NSColor.black.setFill()
            NSRect(x: 0, y: 0, width: w, height: h).fill()
        }
        image.draw(in: NSRect(x: 0, y: 0, width: w, height: h), from: .zero, operation: .sourceOver, fraction: 1)
        NSGraphicsContext.restoreGraphicsState()
        return png ? rep.representation(using: .png, properties: [:])
            : rep.representation(using: .jpeg, properties: [.compressionFactor: 0.85])
    }

    /// App icon (from a bundle or any file) as a PNG id, rendered once.
    static func iconId(forPath path: String, prefix: String, side: CGFloat = 128) -> String? {
        let id = prefix + hash(path.lowercased())
        if has(id) { return id }
        let img = NSWorkspace.shared.icon(forFile: path)
        img.size = NSSize(width: side, height: side)
        guard let png = encode(img, maxSide: side, png: true) else { return nil }
        put(id, png, "image/png")
        return id
    }
}
