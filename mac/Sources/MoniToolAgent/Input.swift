import AppKit
import ApplicationServices
import Foundation

/// Pointer, keyboard and media keys through CGEvent. macOS delivers these only when the user has allowed
/// MoniTool Agent in System Settings → Privacy & Security → Accessibility; until then they are dropped.
/// Called only on Deck's command queue.
enum Input {
    private static let src = CGEventSource(stateID: .hidSystemState)
    private static var down: Set<String> = []
    private static var lastClick: (time: TimeInterval, button: String, pos: CGPoint, count: Int64) = (0, "", .zero, 0)
    private static var scrollAcc = (x: 0.0, y: 0.0)
    private static var askedThisRun = false

    /// Asks for the Accessibility permission once per run when a command needs it.
    private static func ensureTrusted() -> Bool {
        if AXIsProcessTrusted() { return true }
        if !askedThisRun {
            askedThisRun = true
            DispatchQueue.main.async { Accessibility.prompt() }
        }
        return false
    }

    private static var location: CGPoint { CGEvent(source: nil)?.location ?? .zero }

    /// Keeps the pointer on a display; CGEvent coordinates are global, top-left origin.
    private static func clamp(_ p: CGPoint, from old: CGPoint) -> CGPoint {
        var ids = [CGDirectDisplayID](repeating: 0, count: 16)
        var n: UInt32 = 0
        CGGetActiveDisplayList(16, &ids, &n)
        let rects = ids.prefix(Int(n)).map { CGDisplayBounds($0) }
        if rects.contains(where: { $0.contains(p) }) { return p }
        guard let r = rects.first(where: { $0.contains(old) }) ?? rects.first else { return p }
        return CGPoint(x: min(max(p.x, r.minX), r.maxX - 1), y: min(max(p.y, r.minY), r.maxY - 1))
    }

    private static func mouseType(_ b: String, down isDown: Bool) -> (CGEventType, CGMouseButton) {
        switch b {
        case "right": return (isDown ? .rightMouseDown : .rightMouseUp, .right)
        case "middle": return (isDown ? .otherMouseDown : .otherMouseUp, .center)
        default: return (isDown ? .leftMouseDown : .leftMouseUp, .left)
        }
    }

    static func move(dx: Double, dy: Double) {
        guard dx != 0 || dy != 0, ensureTrusted() else { return }
        let dx = min(500, max(-500, dx)), dy = min(500, max(-500, dy))
        let old = location
        let p = clamp(CGPoint(x: old.x + dx, y: old.y + dy), from: old)
        let (type, btn): (CGEventType, CGMouseButton) =
            down.contains("left") ? (.leftMouseDragged, .left)
            : down.contains("right") ? (.rightMouseDragged, .right)
            : down.contains("middle") ? (.otherMouseDragged, .center)
            : (.mouseMoved, .left)
        guard let e = CGEvent(mouseEventSource: src, mouseType: type, mouseCursorPosition: p, mouseButton: btn) else { return }
        e.setIntegerValueField(.mouseEventDeltaX, value: Int64(dx.rounded()))
        e.setIntegerValueField(.mouseEventDeltaY, value: Int64(dy.rounded()))
        e.post(tap: .cghidEventTap)
    }

    static func click(_ b: String) {
        guard ensureTrusted() else { return }
        let p = location
        let now = ProcessInfo.processInfo.systemUptime
        // a second tap soon after at the same spot is a double click
        var count: Int64 = 1
        if lastClick.button == b, now - lastClick.time < NSEvent.doubleClickInterval,
           abs(lastClick.pos.x - p.x) < 5, abs(lastClick.pos.y - p.y) < 5 {
            count = min(lastClick.count + 1, 3)
        }
        lastClick = (now, b, p, count)
        for isDown in [true, false] {
            let (type, btn) = mouseType(b, down: isDown)
            guard let e = CGEvent(mouseEventSource: src, mouseType: type, mouseCursorPosition: p, mouseButton: btn) else { continue }
            e.setIntegerValueField(.mouseEventClickState, value: count)
            e.post(tap: .cghidEventTap)
        }
    }

    static func button(_ b: String, down isDown: Bool) {
        guard ensureTrusted() else { return }
        let (type, btn) = mouseType(b, down: isDown)
        if isDown { down.insert(b) } else { down.remove(b) }
        guard let e = CGEvent(mouseEventSource: src, mouseType: type, mouseCursorPosition: location, mouseButton: btn) else { return }
        e.setIntegerValueField(.mouseEventClickState, value: 1)
        e.post(tap: .cghidEventTap)
    }

    /// Windows wheel units (120 = one notch); positive [dy] scrolls up, positive [dx] right. Sent as smooth pixels.
    static func scroll(dy: Double, dx: Double) {
        guard ensureTrusted() else { return }
        scrollAcc.y += min(1200, max(-1200, dy)) * 0.4
        scrollAcc.x += min(1200, max(-1200, dx)) * 0.4
        let py = Int32(scrollAcc.y.rounded(.towardZero)), px = Int32(scrollAcc.x.rounded(.towardZero))
        guard py != 0 || px != 0 else { return }
        scrollAcc.y -= Double(py)
        scrollAcc.x -= Double(px)
        // CGEvent: positive wheel1 scrolls up, positive wheel2 scrolls left
        CGEvent(scrollWheelEvent2Source: src, units: .pixel, wheelCount: 2, wheel1: py, wheel2: -px, wheel3: 0)?
            .post(tap: .cghidEventTap)
    }

    static func text(_ s: String) {
        guard ensureTrusted() else { return }
        var chunk: [UniChar] = []
        func flush() {
            guard !chunk.isEmpty else { return }
            for isDown in [true, false] {
                guard let e = CGEvent(keyboardEventSource: src, virtualKey: 0, keyDown: isDown) else { continue }
                e.keyboardSetUnicodeString(stringLength: chunk.count, unicodeString: chunk)
                e.post(tap: .cghidEventTap)
            }
            chunk = []
        }
        for ch in s.replacingOccurrences(of: "\r\n", with: "\n") {
            if ch == "\n" || ch == "\t" {
                flush()
                tap(ch == "\n" ? 36 : 48, flags: [])
                continue
            }
            // one character per event: apps that read keyDown one at a time still get all of it
            chunk = Array(String(ch).utf16)
            flush()
        }
    }

    /* ---------------------------------------------------------------- key combinations */

    /// The phone sends Windows combinations; these are the Mac way to do the same thing.
    private static let windowsToMac: [String: String] = [
        "win+d": "f11",                 // Show Desktop
        "alt+tab": "cmd+tab",
        "alt+f4": "cmd+w",
        "win+shift+s": "cmd+shift+5",   // screenshot toolbar
        "prtsc": "cmd+shift+3",
        "f11": "macctrl+cmd+f",         // full screen
        "win": "cmd+space",             // Start menu → Spotlight
        "win+r": "cmd+space",
        "win+l": "macctrl+cmd+q",       // lock
        "win+e": "cmd+alt+space",       // Explorer → Finder search window
        "ctrl+alt+del": "cmd+alt+esc",
    ]

    static func keys(_ combo: String) {
        let c = combo.lowercased().replacingOccurrences(of: " ", with: "")
        if c == "ctrl+shift+esc" { // Task Manager → Activity Monitor
            let url = URL(fileURLWithPath: "/System/Applications/Utilities/Activity Monitor.app")
            NSWorkspace.shared.openApplication(at: url, configuration: NSWorkspace.OpenConfiguration())
            return
        }
        switch c {
        case "mediaplay", "medianext", "mediaprev": media(String(c.dropFirst(5))); return
        case "volup": systemKey(0); return
        case "voldown": systemKey(1); return
        case "volmute": systemKey(7); return
        default: break
        }
        guard ensureTrusted() else { return }
        let parts = (windowsToMac[c] ?? c).split(separator: "+").map(String.init)
        guard !parts.isEmpty, parts.count <= 5 else { return }
        var flags: CGEventFlags = []
        var mods: [CGKeyCode] = []
        var main: [CGKeyCode] = []
        for p in parts {
            switch p {
            case "ctrl", "cmd", "command", "win": flags.insert(.maskCommand); mods.append(55)
            case "shift": flags.insert(.maskShift); mods.append(56)
            case "alt", "opt", "option": flags.insert(.maskAlternate); mods.append(58)
            case "macctrl", "control": flags.insert(.maskControl); mods.append(59)
            default:
                guard let k = keyCode(p) else { return }
                main.append(k)
            }
        }
        // modifiers go down first and up last, so app switchers and shortcuts see them held
        var held: CGEventFlags = []
        for m in mods {
            held.insert(flag(for: m))
            post(m, down: true, flags: held)
        }
        for k in main {
            post(k, down: true, flags: flags)
            post(k, down: false, flags: flags)
        }
        for m in mods.reversed() {
            held.remove(flag(for: m))
            post(m, down: false, flags: held)
        }
    }

    private static func flag(for mod: CGKeyCode) -> CGEventFlags {
        switch mod {
        case 55: return .maskCommand
        case 56: return .maskShift
        case 58: return .maskAlternate
        default: return .maskControl
        }
    }

    private static func post(_ key: CGKeyCode, down: Bool, flags: CGEventFlags) {
        guard let e = CGEvent(keyboardEventSource: src, virtualKey: key, keyDown: down) else { return }
        e.flags = flags
        e.post(tap: .cghidEventTap)
    }

    private static func tap(_ key: CGKeyCode, flags: CGEventFlags) {
        post(key, down: true, flags: flags)
        post(key, down: false, flags: flags)
    }

    /// ANSI virtual key codes (Carbon kVK_*).
    private static func keyCode(_ k: String) -> CGKeyCode? {
        let letters: [Character: CGKeyCode] = [
            "a": 0, "s": 1, "d": 2, "f": 3, "h": 4, "g": 5, "z": 6, "x": 7, "c": 8, "v": 9, "b": 11, "q": 12,
            "w": 13, "e": 14, "r": 15, "y": 16, "t": 17, "1": 18, "2": 19, "3": 20, "4": 21, "6": 22, "5": 23,
            "9": 25, "7": 26, "8": 28, "0": 29, "o": 31, "u": 32, "i": 34, "p": 35, "l": 37, "j": 38, "k": 40,
            "n": 45, "m": 46,
        ]
        if k.count == 1, let c = k.first, let code = letters[c] { return code }
        let fkeys: [CGKeyCode] = [122, 120, 99, 118, 96, 97, 98, 100, 101, 109, 103, 111]
        if k.hasPrefix("f"), let n = Int(k.dropFirst()), (1...12).contains(n) { return fkeys[n - 1] }
        switch k {
        case "enter", "return": return 36
        case "tab": return 48
        case "space": return 49
        case "backspace": return 51
        case "esc", "escape": return 53
        case "del", "delete": return 117
        case "ins", "help": return 114
        case "home": return 115
        case "end": return 119
        case "pgup": return 116
        case "pgdn": return 121
        case "left": return 123
        case "right": return 124
        case "down": return 125
        case "up": return 126
        default: return nil
        }
    }

    /* ---------------------------------------------------------------- media keys */

    static func media(_ k: String) {
        switch k {
        case "next": systemKey(17)
        case "prev": systemKey(18)
        default: systemKey(16)
        }
    }

    /// NX_KEYTYPE_* special keys (play 16, next 17, previous 18, volume 0/1, mute 7), as the keyboard sends them.
    private static func systemKey(_ code: Int) {
        guard ensureTrusted() else { return }
        for isDown in [true, false] {
            let data1 = (code << 16) | ((isDown ? 0xA : 0xB) << 8)
            let e = NSEvent.otherEvent(with: .systemDefined, location: .zero,
                                       modifierFlags: NSEvent.ModifierFlags(rawValue: isDown ? 0xA00 : 0xB00),
                                       timestamp: 0, windowNumber: 0, context: nil, subtype: 8, data1: data1, data2: -1)
            e?.cgEvent?.post(tap: .cghidEventTap)
        }
    }
}

enum Accessibility {
    static var trusted: Bool { AXIsProcessTrusted() }

    /// Shows the system dialog that leads to Privacy & Security → Accessibility.
    static func prompt() {
        let key = kAXTrustedCheckOptionPrompt.takeUnretainedValue() as String
        _ = AXIsProcessTrustedWithOptions([key: true] as CFDictionary)
    }

    static func openSettings() {
        if let url = URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_Accessibility") {
            NSWorkspace.shared.open(url)
        }
    }
}
