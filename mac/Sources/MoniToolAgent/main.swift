import AppKit
import ServiceManagement

enum App {
    static let version = (Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String) ?? "dev"
    static let releases = URL(string: "https://github.com/ZoneOfControl/MoniTool/releases/latest")!
}

/// Menu-bar app: an icon by the clock, the pairing code, connected phones and a few switches. No Dock icon.
final class AppDelegate: NSObject, NSApplicationDelegate, NSMenuDelegate {
    private var item: NSStatusItem!
    private var cfg: Config!
    private var server: Server!
    private var deck: Deck!
    private var sampler: Sampler!
    private let menu = NSMenu()

    func applicationDidFinishLaunching(_ n: Notification) {
        if moveToApplicationsIfWanted() { return }
        cfg = Config.load()
        Log.write("start \(App.version)")
        deck = Deck(cfg: cfg)
        sampler = Sampler(cfg: cfg, visuals: Visuals())
        server = Server(cfg: cfg, sampler: sampler, deck: deck)
        server.clientsChanged = { [weak self] in self?.updateIcon() }
        server.paired = { [weak self] dev in self?.notify(L.paired(dev)) }
        server.start()

        item = NSStatusBar.system.statusItem(withLength: NSStatusItem.variableLength)
        menu.delegate = self
        item.menu = menu
        updateIcon()

        let firstRun = !UserDefaults.standard.bool(forKey: "setupDone")
        if firstRun {
            UserDefaults.standard.set(true, forKey: "setupDone")
            if #available(macOS 13.0, *) { try? SMAppService.mainApp.register() }
            showPairing()
            if !Input.trusted(prompt: false) { askAccessibility() }
        }
    }

    private func updateIcon() {
        guard let b = item?.button else { return }
        let connected = !(server?.connectedDevices.isEmpty ?? true)
        let img = NSImage(systemSymbolName: connected ? "gauge.with.dots.needle.67percent" : "gauge.with.dots.needle.33percent",
                          accessibilityDescription: "MoniTool")
        img?.isTemplate = true
        b.image = img
        if img == nil { b.title = "MT" }
    }

    /* ---------------------------------------------------------------- menu */

    func menuNeedsUpdate(_ m: NSMenu) {
        m.removeAllItems()
        m.addItem(withTitle: "MoniTool \(App.version)", action: nil, keyEquivalent: "").isEnabled = false
        m.addItem(.separator())
        m.addItem(action(L.connectPhone, #selector(showPairing)))
        let code = m.addItem(withTitle: L.code(spaced(cfg.pairCode)), action: nil, keyEquivalent: "")
        code.isEnabled = false
        let devs = server.connectedDevices
        if devs.isEmpty {
            m.addItem(withTitle: L.noPhones, action: nil, keyEquivalent: "").isEnabled = false
        } else {
            for d in devs { m.addItem(withTitle: L.connected(d), action: nil, keyEquivalent: "").isEnabled = false }
        }
        m.addItem(.separator())
        let allow = action(L.allowControl, #selector(toggleControl))
        allow.state = cfg.allowControl ? .on : .off
        m.addItem(allow)
        if !Input.trusted(prompt: false) { m.addItem(action(L.grantAccess, #selector(openAccessibility))) }
        if #available(macOS 13.0, *) {
            let login = action(L.openAtLogin, #selector(toggleLogin))
            login.state = SMAppService.mainApp.status == .enabled ? .on : .off
            m.addItem(login)
        }
        m.addItem(action(L.forgetAll, #selector(forgetAll)))
        m.addItem(.separator())
        m.addItem(action(L.downloads, #selector(openReleases)))
        m.addItem(action(L.quit, #selector(quit)))
    }

    private func action(_ title: String, _ sel: Selector) -> NSMenuItem {
        let i = NSMenuItem(title: title, action: sel, keyEquivalent: "")
        i.target = self
        return i
    }

    private func spaced(_ c: String) -> String { c.count == 6 ? "\(c.prefix(3)) \(c.suffix(3))" : c }

    @objc private func showPairing() {
        NSApp.activate(ignoringOtherApps: true)
        let a = NSAlert()
        a.messageText = L.connectPhone.replacingOccurrences(of: "…", with: "")
        a.informativeText = L.pairText
        let code = NSTextField(labelWithString: spaced(cfg.pairCode))
        code.font = .monospacedDigitSystemFont(ofSize: 40, weight: .semibold)
        code.alignment = .center
        code.frame = NSRect(x: 0, y: 0, width: 260, height: 56)
        a.accessoryView = code
        a.addButton(withTitle: L.ok)
        a.runModal()
    }

    private func askAccessibility() {
        NSApp.activate(ignoringOtherApps: true)
        let a = NSAlert()
        a.messageText = L.accessTitle
        a.informativeText = L.accessText
        a.addButton(withTitle: L.openSettings)
        a.addButton(withTitle: L.notNow)
        if a.runModal() == .alertFirstButtonReturn {
            Input.trusted(prompt: true)
            openAccessibility()
        }
    }

    @objc private func openAccessibility() {
        Input.trusted(prompt: true)
        NSWorkspace.shared.open(URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_Accessibility")!)
    }

    @objc private func toggleControl() { cfg.setAllowControl(!cfg.allowControl) }

    @objc private func toggleLogin() {
        guard #available(macOS 13.0, *) else { return }
        let s = SMAppService.mainApp
        do { if s.status == .enabled { try s.unregister() } else { try s.register() } }
        catch { Log.write("login item: \(error)") }
    }

    @objc private func forgetAll() { cfg.forgetAll() }
    @objc private func openReleases() { NSWorkspace.shared.open(App.releases) }
    @objc private func quit() { NSApp.terminate(nil) }

    private func notify(_ text: String) {
        // a short confirmation in the menu bar itself: no notification permission needed
        guard let b = item?.button else { return }
        b.title = " ✓"
        DispatchQueue.main.asyncAfter(deadline: .now() + 4) { b.title = "" }
        Log.write(text)
    }

    /* ---------------------------------------------------------------- first run */

    /// Started from Downloads (or any other folder): offer to move into /Applications and restart from there.
    private func moveToApplicationsIfWanted() -> Bool {
        let here = Bundle.main.bundleURL
        guard here.pathExtension == "app", !here.path.hasPrefix("/Applications/"),
              !UserDefaults.standard.bool(forKey: "moveAsked") else { return false }
        UserDefaults.standard.set(true, forKey: "moveAsked")
        NSApp.activate(ignoringOtherApps: true)
        let a = NSAlert()
        a.messageText = L.moveTitle
        a.informativeText = L.moveText
        a.addButton(withTitle: L.move)
        a.addButton(withTitle: L.notNow)
        guard a.runModal() == .alertFirstButtonReturn else { return false }
        let dest = URL(fileURLWithPath: "/Applications/MoniTool.app")
        do {
            if FileManager.default.fileExists(atPath: dest.path) { try FileManager.default.removeItem(at: dest) }
            try FileManager.default.copyItem(at: here, to: dest)
        } catch {
            Log.write("move to Applications: \(error)")
            return false
        }
        UserDefaults.standard.set(false, forKey: "setupDone") // run the first-run steps from the new place
        let cfg = NSWorkspace.OpenConfiguration()
        cfg.createsNewApplicationInstance = true
        NSWorkspace.shared.openApplication(at: dest, configuration: cfg) { _, _ in
            DispatchQueue.main.async {
                try? FileManager.default.trashItem(at: here, resultingItemURL: nil)
                NSApp.terminate(nil)
            }
        }
        return true
    }
}

let app = NSApplication.shared
let delegate = AppDelegate()
app.delegate = delegate
app.setActivationPolicy(.accessory)
app.run()
