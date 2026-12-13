import AppKit
import ApplicationServices
import CoreGraphics

/// Mouse, keyboard and media keys through CGEvent. macOS asks once for Accessibility permission
/// (System Settings → Privacy & Security → Accessibility); until it is given, events are silently dropped.
enum Input {
    private static let src = CGEventSource(stateID: .hidSystemState)
    private static var down: Set<UInt32> = [] // pressed buttons (CGMouseButton raw values)
    private static var lastClick: (button: UInt32, at: TimeInterval, count: Int64) = (99, 0, 0)
    private static var asked = false

    /// True when macOS lets us post events; the first time it is not, the system prompt is shown.
    @discardableResult
    static func trusted(prompt: Bool = true) -> Bool {
        if AXIsProcessTrusted() { return true }
        if prompt && !asked {
            asked = true
            let opts = [kAXTrustedCheckOptionPrompt.takeUnretainedValue() as String: true] as CFDictionary
            _ = AXIsProcessTrustedWithOptions(opts)
        }
        return false
    }

    private static func location() -> CGPoint { CGEvent(source: nil)?.location ?? .zero }

    /// The point moved by (dx, dy), kept on a display.
    private static func clamp(_ p: CGPoint, from: CGPoint) -> CGPoint {
        var count: UInt32 = 0
        CGGetActiveDisplayList(0, nil, &count)
        var ids = [CGDirectDisplayID](repeating: 0, count: Int(count))
        CGGetActiveDisplayList(count, &ids, &count)
        let rects = ids.map { CGDisplayBounds($0) }
        if rects.contains(where: { $0.contains(p) }) { return p }
        let r = rects.first(where: { $0.contains(from) }) ?? rects.first ?? CGRect(x: 0, y: 0, width: 1920, height: 1080)
        return CGPoint(x: min(max(p.x, r.minX), r.maxX - 1), y: min(max(p.y, r.minY), r.maxY - 1))
    }

    private static func button(_ b: String) -> (CGMouseButton, CGEventType, CGEventType, CGEventType) {
        switch b {
        case "right": return (.right, .rightMouseDown, .rightMouseUp, .rightMouseDragged)
        case "middle": return (.center, .otherMouseDown, .otherMouseUp, .otherMouseDragged)
        default: return (.left, .leftMouseDown, .leftMouseUp, .leftMouseDragged)
        }
    }

    static func move(_ dx: Double, _ dy: Double) {
        guard dx != 0 || dy != 0 else { return }
        let from = location()
        let p = clamp(CGPoint(x: from.x + max(-500, min(500, dx)), y: from.y + max(-500, min(500, dy))), from: from)
        // while a button is held (drag & drop) macOS wants "dragged" events, not "moved"
        let held = down.first.map { CGMouseButton(rawValue: $0) ?? .left }
        let type: CGEventType
        switch held {
        case .some(.left): type = .leftMouseDragged
        case .some(.right): type = .rightMouseDragged
        case .some: type = .otherMouseDragged
        case .none: type = .mouseMoved
        }
        CGEvent(mouseEventSource: src, mouseType: type, mouseCursorPosition: p, mouseButton: held ?? .left)?.post(tap: .cghidEventTap)
    }

    static func click(_ b: String) {
        let (btn, dn, up, _) = button(b)
        // two taps in a row are a double click: macOS needs the click count, it does not work it out itself
        let now = ProcessInfo.processInfo.systemUptime
        let n: Int64 = lastClick.button == btn.rawValue && now - lastClick.at < NSEvent.doubleClickInterval ? min(lastClick.count + 1, 3) : 1
        lastClick = (btn.rawValue, now, n)
        let p = location()
        for t in [dn, up] {
            let e = CGEvent(mouseEventSource: src, mouseType: t, mouseCursorPosition: p, mouseButton: btn)
            e?.setIntegerValueField(.mouseEventClickState, value: n)
            e?.post(tap: .cghidEventTap)
        }
    }

    static func button(_ b: String, isDown: Bool) {
        let (btn, dn, up, _) = button(b)
        if isDown { down.insert(btn.rawValue) } else { down.remove(btn.rawValue) }
        CGEvent(mouseEventSource: src, mouseType: isDown ? dn : up, mouseCursorPosition: location(), mouseButton: btn)?.post(tap: .cghidEventTap)
    }

    /// Positive dy scrolls up, like the Windows wheel; the phone sends ±20 per step.
    static func scroll(_ dy: Double, _ dx: Double) {
        CGEvent(scrollWheelEvent2Source: src, units: .pixel, wheelCount: 2,
                wheel1: Int32(max(-2000, min(2000, dy))), wheel2: Int32(max(-2000, min(2000, dx))), wheel3: 0)?
            .post(tap: .cghidEventTap)
    }

    /* ---------------------------------------------------------------- keyboard */

    private static let codes: [String: CGKeyCode] = [
        "a": 0, "s": 1, "d": 2, "f": 3, "h": 4, "g": 5, "z": 6, "x": 7, "c": 8, "v": 9, "b": 11, "q": 12, "w": 13, "e": 14,
        "r": 15, "y": 16, "t": 17, "1": 18, "2": 19, "3": 20, "4": 21, "6": 22, "5": 23, "9": 25, "7": 26, "8": 28, "0": 29,
        "o": 31, "u": 32, "i": 34, "p": 35, "l": 37, "j": 38, "k": 40, "n": 45, "m": 46,
        "enter": 0x24, "tab": 0x30, "space": 0x31, "backspace": 0x33, "esc": 0x35, "delete": 0x75,
        "home": 0x73, "end": 0x77, "pageup": 0x74, "pagedown": 0x79,
        "left": 0x7B, "right": 0x7C, "down": 0x7D, "up": 0x7E,
        "f1": 0x7A, "f2": 0x78, "f3": 0x63, "f4": 0x76, "f5": 0x60, "f6": 0x61, "f7": 0x62, "f8": 0x64,
        "f9": 0x65, "f10": 0x6D, "f11": 0x67, "f12": 0x6F,
    ]

    private static let modifiers: [String: (CGKeyCode, CGEventFlags)] = [
        "cmd": (0x37, .maskCommand), "shift": (0x38, .maskShift), "alt": (0x3A, .maskAlternate), "ctrl": (0x3B, .maskControl),
    ]

    /// The phone speaks Windows ("win+d", "alt+tab", "ctrl+c"): the same intent on a Mac.
    private static let windowsToMac: [String: String] = [
        "win+d": "f11",                // show desktop
        "alt+tab": "cmd+tab",
        "alt+f4": "cmd+w",             // close the window
        "win+shift+s": "cmd+shift+5",  // screenshot tool
        "ctrl+c": "cmd+c", "ctrl+v": "cmd+v", "ctrl+x": "cmd+x", "ctrl+z": "cmd+z", "ctrl+a": "cmd+a",
        "ctrl+s": "cmd+s", "ctrl+f": "cmd+f", "ctrl+t": "cmd+t", "ctrl+w": "cmd+w", "ctrl+y": "cmd+shift+z",
        "f11": "ctrl+cmd+f",           // full screen
    ]

    /// "ctrl+shift+esc" (Task Manager) opens Activity Monitor; anything else is pressed as a combination.
    static func keys(_ combo: String) {
        let c = combo.lowercased().replacingOccurrences(of: " ", with: "")
        if c == "ctrl+shift+esc" {
            DispatchQueue.main.async {
                NSWorkspace.shared.openApplication(at: URL(fileURLWithPath: "/System/Applications/Utilities/Activity Monitor.app"),
                                                   configuration: NSWorkspace.OpenConfiguration())
            }
            return
        }
        let parts = (windowsToMac[c] ?? c).split(separator: "+").map { String($0) }.prefix(5)
        var mods: [(CGKeyCode, CGEventFlags)] = []
        var key: CGKeyCode?
        for p in parts {
            let name = p == "win" ? "cmd" : p
            if let m = modifiers[name] { mods.append(m) } else { key = codes[name] }
        }
        guard let k = key else { return }
        var flags = CGEventFlags()
        for m in mods {
            flags.insert(m.1)
            let e = CGEvent(keyboardEventSource: src, virtualKey: m.0, keyDown: true)
            e?.flags = flags
            e?.post(tap: .cghidEventTap)
        }
        for isDown in [true, false] {
            let e = CGEvent(keyboardEventSource: src, virtualKey: k, keyDown: isDown)
            e?.flags = flags
            e?.post(tap: .cghidEventTap)
        }
        for m in mods.reversed() {
            flags.remove(m.1)
            let e = CGEvent(keyboardEventSource: src, virtualKey: m.0, keyDown: false)
            e?.flags = flags
            e?.post(tap: .cghidEventTap)
        }
    }

    /// Types [s] as Unicode, independent of the keyboard layout.
    static func text(_ s: String) {
        let units = Array(s.utf16)
        var i = 0
        while i < units.count {
            let chunk = Array(units[i..<min(i + 20, units.count)])
            for isDown in [true, false] {
                let e = CGEvent(keyboardEventSource: src, virtualKey: 0, keyDown: isDown)
                chunk.withUnsafeBufferPointer { e?.keyboardSetUnicodeString(stringLength: chunk.count, unicodeString: $0.baseAddress) }
                e?.post(tap: .cghidEventTap)
            }
            i += 20
            usleep(2000)
        }
    }

    /* ---------------------------------------------------------------- media keys */

    /// NX_KEYTYPE_PLAY / NEXT / PREVIOUS: whatever app plays (Music, Spotify, a browser) reacts.
    static func media(_ k: String) {
        let key: Int
        switch k {
        case "next": key = 17
        case "prev": key = 18
        default: key = 16
        }
        for isDown in [true, false] {
            let flags = NSEvent.ModifierFlags(rawValue: isDown ? 0xA00 : 0xB00)
            let data1 = (key << 16) | ((isDown ? 0xA : 0xB) << 8)
            let ev = NSEvent.otherEvent(with: .systemDefined, location: .zero, modifierFlags: flags, timestamp: 0,
                                        windowNumber: 0, context: nil, subtype: 8, data1: data1, data2: -1)
            ev?.cgEvent?.post(tap: .cghidEventTap)
        }
    }
}
