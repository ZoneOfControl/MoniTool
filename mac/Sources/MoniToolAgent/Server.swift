import Foundation
import Network

/// WebSocket + HTTP server on TCP 47800 and the UDP discovery responder on 47801. Protocol: docs/PROTOCOL.md.
final class Server {
    static let discoveryPort: UInt16 = 47801
    private static let probe = "MONITOOL_DISCOVER_V1"

    private let cfg: Config
    private let sampler: Sampler
    private let deck: Deck
    private var listener: NWListener?
    private let lock = NSLock()
    private var clients: [ObjectIdentifier: Client] = [:]
    private var badCodes: [Date] = []

    /// Called on the main queue.
    var clientsChanged: (() -> Void)?
    var paired: ((String) -> Void)?

    var connectedDevices: [String] {
        lock.lock(); defer { lock.unlock() }
        return clients.values.map { $0.device }
    }

    final class Client {
        var device = ""
        var rateMs = 1000
        var sensors = false
        var deck = false
        var authed = false
        var timer: DispatchSourceTimer?
    }

    init(cfg: Config, sampler: Sampler, deck: Deck) {
        self.cfg = cfg
        self.sampler = sampler
        self.deck = deck
    }

    func start() {
        let tcp = NWProtocolTCP.Options()
        tcp.noDelay = true // trackpad moves go out at once
        let params = NWParameters(tls: nil, tcp: tcp)
        params.allowLocalEndpointReuse = true
        do {
            let l = try NWListener(using: params, on: NWEndpoint.Port(rawValue: UInt16(cfg.port))!)
            l.newConnectionHandler = { [weak self] c in self?.accept(c) }
            l.stateUpdateHandler = { st in
                if case let .failed(e) = st { Log.write("listener failed: \(e)") }
            }
            l.start(queue: DispatchQueue(label: "listener"))
            listener = l
        } catch {
            Log.write("listen \(cfg.port): \(error)")
        }
        let t = Thread { [weak self] in self?.discoveryLoop() }
        t.name = "discovery"
        t.start()
    }

    /* ---------------------------------------------------------------- UDP discovery */

    private func discoveryLoop() {
        let fd = socket(AF_INET, SOCK_DGRAM, IPPROTO_UDP)
        guard fd >= 0 else { Log.write("udp socket failed"); return }
        var on: Int32 = 1
        setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, &on, socklen_t(MemoryLayout<Int32>.size))
        setsockopt(fd, SOL_SOCKET, SO_REUSEPORT, &on, socklen_t(MemoryLayout<Int32>.size))
        setsockopt(fd, SOL_SOCKET, SO_BROADCAST, &on, socklen_t(MemoryLayout<Int32>.size))
        var addr = sockaddr_in()
        addr.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        addr.sin_family = sa_family_t(AF_INET)
        addr.sin_port = Server.discoveryPort.bigEndian
        addr.sin_addr.s_addr = in_addr_t(0) // any interface
        let ok = withUnsafePointer(to: &addr) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { bind(fd, $0, socklen_t(MemoryLayout<sockaddr_in>.size)) }
        }
        guard ok == 0 else { Log.write("udp bind failed: \(errno)"); close(fd); return }

        var buf = [UInt8](repeating: 0, count: 512)
        while true {
            var from = sockaddr_in()
            var fromLen = socklen_t(MemoryLayout<sockaddr_in>.size)
            let n = withUnsafeMutablePointer(to: &from) {
                $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { recvfrom(fd, &buf, buf.count, 0, $0, &fromLen) }
            }
            if n <= 0 { usleep(200_000); continue }
            let msg = String(decoding: buf[0..<n], as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
            guard msg == Server.probe else { continue }
            let reply: [String: Any] = ["app": "monitool", "v": 1, "id": cfg.id, "name": cfg.name, "port": cfg.port,
                                        "ver": App.version, "os": "mac"]
            guard let data = try? JSONSerialization.data(withJSONObject: reply) else { continue }
            _ = data.withUnsafeBytes { p in
                withUnsafePointer(to: &from) {
                    $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { sendto(fd, p.baseAddress, data.count, 0, $0, fromLen) }
                }
            }
        }
    }

    /* ---------------------------------------------------------------- sessions */

    private func accept(_ c: NWConnection) {
        let q = DispatchQueue(label: "conn")
        let h = HttpConnection(c, queue: q)
        let client = Client()
        h.onHttp = { [weak self] method, path, headers in
            self?.http(method, path, headers) ?? (404, "text/plain", Data())
        }
        h.onOpen = { [weak h] in
            // first message must authenticate within 10 s
            q.asyncAfter(deadline: .now() + 10) { if !client.authed { h?.close() } }
        }
        h.onText = { [weak self, weak h] text in
            guard let self = self, let h = h else { return }
            guard let data = text.data(using: .utf8),
                  let m = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else { return }
            if client.authed { self.message(m, client, h) } else { self.auth(m, client, h, q) }
        }
        h.onClose = { [weak self] in
            client.timer?.cancel()
            client.timer = nil
            guard let self = self, client.authed else { return }
            self.lock.lock()
            self.clients[ObjectIdentifier(client)] = nil
            self.lock.unlock()
            self.updateSamplerRate()
            Log.write("client left: \(client.device)")
            DispatchQueue.main.async { self.clientsChanged?() }
        }
        h.start()
    }

    private func http(_ method: String, _ path: String, _ headers: [String: String]) -> (Int, String, Data) {
        if path == "/" {
            return (200, "text/plain; charset=utf-8", Data("MoniTool Agent \(App.version) — open the MoniTool app on your phone.".utf8))
        }
        if path.hasPrefix("/img/") {
            let auth = headers["authorization"] ?? ""
            let token = auth.hasPrefix("Bearer ") ? String(auth.dropFirst(7)) : ""
            guard cfg.findToken(token) != nil else { return (401, "text/plain", Data()) }
            guard let img = ImageStore.shared.get(String(path.dropFirst(5))) else { return (404, "text/plain", Data()) }
            return (200, img.type, img.data)
        }
        return (404, "text/plain", Data("not found".utf8))
    }

    private func codeRateLimited() -> Bool {
        lock.lock(); defer { lock.unlock() }
        badCodes.removeAll { $0 < Date().addingTimeInterval(-60) }
        return badCodes.count >= 5
    }

    private func send(_ h: HttpConnection, _ o: [String: Any]) {
        if let d = try? JSONSerialization.data(withJSONObject: o) { h.sendText(d) }
    }

    private func auth(_ m: [String: Any], _ client: Client, _ h: HttpConnection, _ q: DispatchQueue) {
        switch m["t"] as? String {
        case "pair":
            let code = m["code"] as? String ?? ""
            if codeRateLimited() || code != cfg.pairCode {
                lock.lock(); badCodes.append(Date()); lock.unlock()
                send(h, ["t": "error", "code": "bad_code"])
                h.close()
                return
            }
            let dev = cfg.addDevice(m["device"] as? String ?? "")
            client.device = dev.device
            send(h, ["t": "paired", "token": dev.token, "id": cfg.id, "name": cfg.name])
            DispatchQueue.main.async { self.paired?(dev.device) }
        case "hello":
            let token = m["token"] as? String ?? ""
            guard let dev = cfg.findToken(token) else {
                send(h, ["t": "error", "code": "bad_token"])
                h.close()
                return
            }
            cfg.touch(token)
            client.device = dev.device
            send(h, ["t": "welcome", "id": cfg.id, "name": cfg.name, "ver": App.version])
        default:
            send(h, ["t": "error", "code": "expected_auth"])
            h.close()
            return
        }
        client.authed = true
        lock.lock(); clients[ObjectIdentifier(client)] = client; lock.unlock()
        Log.write("client connected: \(client.device) \(h.remote)")
        DispatchQueue.main.async { self.clientsChanged?() }
        startPush(client, h, q)
    }

    /// Snapshots at the phone's rate; the deck every 100 ms when it changed, so volume and track feel instant.
    private func startPush(_ client: Client, _ h: HttpConnection, _ q: DispatchQueue) {
        var lastVer = -1, lastDeck = -1
        var nextSnap = DispatchTime.now()
        let t = DispatchSource.makeTimerSource(queue: q)
        t.schedule(deadline: .now(), repeating: .milliseconds(100))
        t.setEventHandler { [weak self, weak h] in
            guard let self = self, let h = h else { return }
            if DispatchTime.now() >= nextSnap {
                nextSnap = .now() + .milliseconds(client.rateMs)
                let (ver, plain, full) = self.sampler.latest()
                if ver != lastVer {
                    lastVer = ver
                    h.sendText(client.sensors ? full : plain)
                }
            }
            if !client.deck { lastDeck = -1 } else {
                let (ver, data) = self.deck.latest()
                if ver != lastDeck { lastDeck = ver; h.sendText(data) }
            }
        }
        client.timer = t
        t.resume()
    }

    private func message(_ m: [String: Any], _ client: Client, _ h: HttpConnection) {
        switch m["t"] as? String {
        case "ping":
            send(h, ["t": "pong", "n": (m["n"] as? Int) ?? 0])
        case "rate":
            client.rateMs = min(5000, max(250, (m["ms"] as? Int) ?? 1000))
            updateSamplerRate()
        case "sensors":
            client.sensors = (m["on"] as? Bool) ?? false
        case "deck":
            client.deck = (m["on"] as? Bool) ?? false
            deck.setActive(anyDeckClient())
        case "cmd":
            if cfg.allowControl { deck.run(m) }
        default:
            break
        }
    }

    private func anyDeckClient() -> Bool {
        lock.lock(); defer { lock.unlock() }
        return clients.values.contains { $0.deck }
    }

    private func updateSamplerRate() {
        lock.lock()
        let rate = clients.isEmpty ? 1000 : clients.values.map { $0.rateMs }.min()!
        lock.unlock()
        sampler.intervalMs = rate
        deck.setActive(anyDeckClient())
    }
}
