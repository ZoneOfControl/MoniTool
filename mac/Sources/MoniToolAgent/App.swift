import AppKit
import Foundation
import ServiceManagement

/// Menu bar app: the MoniTool icon next to the clock, the pairing window and the settings.
final class AppDelegate: NSObject, NSApplicationDelegate, NSMenuDelegate {
    private var cfg: Config!
    private var sampler: Sampler!
    private var deck: Deck!
    private var server: Server!
    private var status: NSStatusItem!
    private var pairing: PairingWindow?

    func applicationDidFinishLaunching(_ note: Notification) {
        if let id = Bundle.main.bundleIdentifier,
           NSRunningApplication.runningApplications(withBundleIdentifier: id).contains(where: { $0 != .current }) {
            alert("MoniTool Agent вже працює", "Його значок — у рядку меню біля годинника.")
            NSApp.terminate(nil)
            return
        }
        cfg = Config.load()
        Log.write("MoniTool Agent \(AgentInfo.version) on \(ProcessInfo.processInfo.operatingSystemVersionString)")
        sampler = Sampler(cfg: cfg)
        sampler.visuals.start()
        deck = Deck(cfg: cfg)
        server = Server(cfg: cfg, sampler: sampler, deck: deck)
        server.onClientsChanged = { [weak self] in self?.pairing?.refresh() }
        server.onPaired = { [weak self] dev in self?.pairing?.paired(dev) }
        server.onFailed = { [weak self] err in
            self?.alert("Не вдалося відкрити порт \(self?.cfg.port ?? 47800)", "Можливо, агент уже запущений. \(err)")
        }
        do { try server.start() } catch {
            alert("Не вдалося запустити сервер", "\(error)")
        }

        status = NSStatusBar.system.statusItem(withLength: NSStatusItem.squareLength)
        if let b = status.button {
            b.image = NSImage(systemSymbolName: "gauge.with.dots.needle.67percent", accessibilityDescription: "MoniTool")
                ?? NSImage(systemSymbolName: "gauge", accessibilityDescription: "MoniTool")
            b.image?.isTemplate = true
            b.toolTip = "MoniTool Agent"
        }
        let menu = NSMenu()
        menu.delegate = self
        status.menu = menu

        if cfg.devices.isEmpty || CommandLine.arguments.contains("--pair") { showPairing() }
    }

    /* ---------------------------------------------------------------- menu */

    func menuNeedsUpdate(_ menu: NSMenu) {
        menu.removeAllItems()
        func info(_ title: String) { let i = NSMenuItem(title: title, action: nil, keyEquivalent: ""); i.isEnabled = false; menu.addItem(i) }
        func item(_ title: String, _ action: Selector, key: String = "", on: Bool? = nil) {
            let i = NSMenuItem(title: title, action: action, keyEquivalent: key)
            i.target = self
            if let on { i.state = on ? .on : .off }
            menu.addItem(i)
        }
        info("MoniTool Agent \(AgentInfo.version)")
        info("Код для телефона: \(PairingWindow.spaced(cfg.pairCode))")
        if let ip = LocalNet.localIPv4().first { info("IP: \(ip)") }
        menu.addItem(.separator())
        let devs = server.connectedDevices
        info(devs.isEmpty ? "Телефон не підключено" : "Підключено: " + devs.joined(separator: ", "))
        item("Підключити телефон…", #selector(showPairing))
        menu.addItem(.separator())
        item("Дозволити керування з телефона", #selector(toggleControl), on: cfg.allowControl)
        if cfg.allowControl && !Accessibility.trusted {
            item("Дозволити тачпад і клавіатуру (Універсальний доступ)…", #selector(openAccessibility))
        }
        if Bundle.main.bundleIdentifier != nil {
            item("Запускати при вході в систему", #selector(toggleLogin), on: SMAppService.mainApp.status == .enabled)
        }
        item("Забути всі телефони…", #selector(forgetAll))
        item("Відкрити журнал", #selector(openLog))
        menu.addItem(.separator())
        item("Вийти", #selector(quit), key: "q")
    }

    @objc func showPairing() {
        if pairing == nil { pairing = PairingWindow(cfg: cfg, server: server) }
        pairing?.show()
    }

    @objc private func toggleControl() { cfg.allowControl.toggle() }

    @objc private func openAccessibility() {
        Accessibility.prompt()
        Accessibility.openSettings()
    }

    @objc private func toggleLogin() {
        do {
            if SMAppService.mainApp.status == .enabled { try SMAppService.mainApp.unregister() }
            else { try SMAppService.mainApp.register() }
        } catch {
            alert("Не вдалося змінити автозапуск", error.localizedDescription)
        }
    }

    @objc private func forgetAll() {
        let a = NSAlert()
        a.messageText = "Забути всі телефони?"
        a.informativeText = "Підключені телефони втратять доступ до цього Мака, а для нового підключення знадобиться новий код."
        a.addButton(withTitle: "Забути")
        a.addButton(withTitle: "Скасувати")
        NSApp.activate(ignoringOtherApps: true)
        if a.runModal() == .alertFirstButtonReturn { cfg.forgetAll() }
    }

    @objc private func openLog() {
        let url = FileManager.default.urls(for: .libraryDirectory, in: .userDomainMask)[0].appendingPathComponent("Logs/MoniTool/agent.log")
        NSWorkspace.shared.open(url)
    }

    @objc private func quit() { NSApp.terminate(nil) }

    private func alert(_ title: String, _ text: String) {
        let a = NSAlert()
        a.messageText = title
        a.informativeText = text
        NSApp.activate(ignoringOtherApps: true)
        a.runModal()
    }
}

/// "Connect a phone": the 6-digit code in large digits and the Mac's IP for manual entry.
final class PairingWindow: NSObject, NSWindowDelegate {
    private let cfg: Config
    private let server: Server
    private let window: NSWindow
    private let code = NSTextField(labelWithString: "")
    private let ip = NSTextField(wrappingLabelWithString: "")
    private let state = NSTextField(labelWithString: "")
    private var timer: Timer?

    static func spaced(_ c: String) -> String { c.count == 6 ? "\(c.prefix(3)) \(c.suffix(3))" : c }

    init(cfg: Config, server: Server) {
        self.cfg = cfg
        self.server = server
        window = NSWindow(contentRect: NSRect(x: 0, y: 0, width: 400, height: 300), styleMask: [.titled, .closable],
                          backing: .buffered, defer: false)
        super.init()
        window.title = "MoniTool — підключення телефона"
        window.isReleasedWhenClosed = false
        window.delegate = self

        let head = NSTextField(wrappingLabelWithString: "Відкрийте MoniTool на телефоні: цей Мак зʼявиться у списку. Торкніться його й введіть код:")
        head.font = .systemFont(ofSize: 13)
        code.font = .monospacedDigitSystemFont(ofSize: 48, weight: .semibold)
        code.alignment = .center
        code.isSelectable = true
        ip.font = .systemFont(ofSize: 12)
        ip.textColor = .secondaryLabelColor
        state.font = .systemFont(ofSize: 12, weight: .medium)
        let foot = NSTextField(wrappingLabelWithString: "Телефон і Мак мають бути в одній мережі Wi-Fi. Щоб керувати Маком з телефона (тачпад, клавіатура, медіакнопки), дозвольте MoniTool Agent у Системних параметрах → Приватність і безпека → Універсальний доступ.")
        foot.font = .systemFont(ofSize: 11)
        foot.textColor = .secondaryLabelColor

        let stack = NSStackView(views: [head, code, ip, state, foot])
        stack.orientation = .vertical
        stack.alignment = .centerX
        stack.spacing = 12
        stack.edgeInsets = NSEdgeInsets(top: 20, left: 24, bottom: 20, right: 24)
        stack.translatesAutoresizingMaskIntoConstraints = false
        for v in [head, ip, foot] { v.preferredMaxLayoutWidth = 352 }
        let content = NSView()
        content.addSubview(stack)
        NSLayoutConstraint.activate([
            stack.leadingAnchor.constraint(equalTo: content.leadingAnchor),
            stack.trailingAnchor.constraint(equalTo: content.trailingAnchor),
            stack.topAnchor.constraint(equalTo: content.topAnchor),
            stack.bottomAnchor.constraint(equalTo: content.bottomAnchor),
            content.widthAnchor.constraint(equalToConstant: 400),
        ])
        window.contentView = content
        refresh()
    }

    func show() {
        refresh()
        window.center()
        NSApp.activate(ignoringOtherApps: true)
        window.makeKeyAndOrderFront(nil)
        timer?.invalidate()
        timer = Timer.scheduledTimer(withTimeInterval: 2, repeats: true) { [weak self] _ in self?.refresh() }
    }

    func refresh() {
        code.stringValue = PairingWindow.spaced(cfg.pairCode)
        let ips = LocalNet.localIPv4()
        ip.stringValue = ips.isEmpty ? "Немає підключення до мережі" : "Не знаходить? На телефоні «Ввести IP вручну»: \(ips.joined(separator: ", "))"
        let devs = server.connectedDevices
        state.stringValue = devs.isEmpty ? "" : "✓ Підключено: " + devs.joined(separator: ", ")
        state.textColor = .systemGreen
    }

    func paired(_ device: String) {
        refresh()
        state.stringValue = "✓ Підключено: \(device)"
    }

    func windowWillClose(_ notification: Notification) {
        timer?.invalidate()
        timer = nil
    }
}

enum LocalNet {
    /// IPv4 addresses of the Wi-Fi / Ethernet interfaces.
    static func localIPv4() -> [String] {
        var out: [String] = []
        var ifap: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&ifap) == 0, let first = ifap else { return out }
        defer { freeifaddrs(ifap) }
        for p in sequence(first: first, next: { $0.pointee.ifa_next }) {
            let ifa = p.pointee
            guard let sa = ifa.ifa_addr, sa.pointee.sa_family == UInt8(AF_INET),
                  ifa.ifa_flags & UInt32(IFF_UP) != 0, ifa.ifa_flags & UInt32(IFF_LOOPBACK) == 0,
                  String(cString: ifa.ifa_name).hasPrefix("en") else { continue }
            var host = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            if getnameinfo(sa, socklen_t(sa.pointee.sa_len), &host, socklen_t(host.count), nil, 0, NI_NUMERICHOST) == 0 {
                out.append(String(cString: host))
            }
        }
        return out
    }
}
