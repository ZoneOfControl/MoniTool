import CryptoKit
import Foundation
import Network

/// WebSocket server (ws://mac:47800/ws, plus GET / and GET /img/{id}) and the UDP discovery responder (47801).
/// Same protocol as the Windows agent: docs/PROTOCOL.md. Everything network-related runs on one serial queue.
final class Server {
    static let discoveryPort: UInt16 = 47801
    private static let probe = "MONITOOL_DISCOVER_V1"

    let cfg: Config
    let sampler: Sampler
    let deck: Deck
    let queue = DispatchQueue(label: "monitool.net")
    private var listener: NWListener?
    private var conns: [ObjectIdentifier: Conn] = [:]
    private var badCodes: [Date] = []
    private let devLock = NSLock()
    private var _devices: [String] = []

    /// Called on the main thread.
    var onClientsChanged: (() -> Void)?
    var onPaired: ((String) -> Void)?
    var onFailed: ((String) -> Void)?

    var connectedDevices: [String] { devLock.lock(); defer { devLock.unlock() }; return _devices }

    init(cfg: Config, sampler: Sampler, deck: Deck) {
        self.cfg = cfg
        self.sampler = sampler
        self.deck = deck
    }

    func start() throws {
        let tcp = NWProtocolTCP.Options()
        tcp.noDelay = true // a trackpad move is a tiny message: send it at once
        tcp.enableKeepalive = true
        tcp.keepaliveIdle = 15
        let params = NWParameters(tls: nil, tcp: tcp)
        params.allowLocalEndpointReuse = true
        guard let port = NWEndpoint.Port(rawValue: UInt16(cfg.port)) else { throw NSError(domain: "port", code: 1) }
        let l = try NWListener(using: params, on: port)
        l.newConnectionHandler = { [weak self] c in self?.accept(c) }
        l.stateUpdateHandler = { [weak self] st in
            switch st {
            case .ready: Log.write("listening on \(port)")
            case .failed(let e):
                Log.write("listener: \(e)")
                DispatchQueue.main.async { self?.onFailed?("\(e)") }
            default: break
            }
        }
        l.start(queue: queue)
        listener = l
        startDiscovery()
    }

    private func accept(_ c: NWConnection) {
        let conn = Conn(c, server: self)
        conns[ObjectIdentifier(conn)] = conn
        conn.start()
    }

    fileprivate func removed(_ c: Conn) {
        conns[ObjectIdentifier(c)] = nil
        if c.authed { clientsChanged() }
    }

    fileprivate func clientsChanged() {
        let list = conns.values.filter { $0.authed }
        devLock.lock(); _devices = list.map { $0.device }; devLock.unlock()
        sampler.intervalMs = list.map { $0.rateMs }.min() ?? 1000
        DispatchQueue.main.async { self.onClientsChanged?() }
    }

    fileprivate func codeRateLimited() -> Bool {
        badCodes.removeAll { $0 < Date().addingTimeInterval(-60) }
        return badCodes.count >= 5
    }

    fileprivate func badCode() { badCodes.append(Date()) }

    fileprivate func paired(_ device: String) { DispatchQueue.main.async { self.onPaired?(device) } }

    /* ================================================================ discovery */

    private func startDiscovery() {
        let fd = socket(AF_INET, SOCK_DGRAM, IPPROTO_UDP)
        guard fd >= 0 else { Log.write("udp: socket failed"); return }
        var yes: Int32 = 1
        setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, &yes, socklen_t(MemoryLayout<Int32>.size))
        setsockopt(fd, SOL_SOCKET, SO_REUSEPORT, &yes, socklen_t(MemoryLayout<Int32>.size))
        setsockopt(fd, SOL_SOCKET, SO_BROADCAST, &yes, socklen_t(MemoryLayout<Int32>.size))
        var addr = sockaddr_in()
        addr.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        addr.sin_family = sa_family_t(AF_INET)
        addr.sin_port = Server.discoveryPort.bigEndian
        addr.sin_addr.s_addr = INADDR_ANY
        let ok = withUnsafePointer(to: &addr) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { bind(fd, $0, socklen_t(MemoryLayout<sockaddr_in>.size)) }
        }
        guard ok == 0 else { Log.write("udp: bind \(Server.discoveryPort) failed: \(errno)"); close(fd); return }
        let t = Thread { [weak self] in self?.discoveryLoop(fd) }
        t.name = "discovery"
        t.start()
    }

    private func discoveryLoop(_ fd: Int32) {
        var buf = [UInt8](repeating: 0, count: 512)
        while true {
            var from = sockaddr_storage()
            var len = socklen_t(MemoryLayout<sockaddr_storage>.size)
            let n = withUnsafeMutablePointer(to: &from) {
                $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { recvfrom(fd, &buf, buf.count, 0, $0, &len) }
            }
            if n < 0 { Thread.sleep(forTimeInterval: 0.5); continue }
            let msg = String(decoding: buf[0..<n], as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
            guard msg == Server.probe else { continue }
            let reply: [String: Any] = ["app": "monitool", "v": 1, "id": cfg.id, "name": cfg.name, "port": cfg.port,
                                        "ver": AgentInfo.version, "os": "macos"]
            guard let data = try? JSONSerialization.data(withJSONObject: reply) else { continue }
            _ = data.withUnsafeBytes { p in
                withUnsafePointer(to: &from) {
                    $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { sendto(fd, p.baseAddress, data.count, 0, $0, len) }
                }
            }
        }
    }
}

/* ==================================================================== one TCP connection */

private final class Conn {
    let c: NWConnection
    unowned let server: Server
    private var buf: [UInt8] = []
    private var isWs = false
    private var closed = false
    private var frag: [UInt8] = []
    private var pending = 0

    // session state, once authenticated
    private(set) var authed = false
    private(set) var device = ""
    private(set) var rateMs = 1000
    private var sensors = false
    private var deck = false
    private var lastVer: Int64 = -1
    private var lastDeck: Int64 = -1
    private var nextSnap: UInt64 = 0

    private var q: DispatchQueue { server.queue }

    init(_ c: NWConnection, server: Server) {
        self.c = c
        self.server = server
    }

    func start() {
        c.stateUpdateHandler = { [weak self] st in
            switch st {
            case .failed, .cancelled: self?.close()
            default: break
            }
        }
        c.start(queue: q)
        receive()
        // HTTP request or WebSocket authentication within 10 s
        q.asyncAfter(deadline: .now() + 10) { [weak self] in
            guard let self, !self.authed, !self.closed else { return }
            if self.isWs { self.sendJson(["t": "error", "code": "expected_auth"]) }
            self.close()
        }
    }

    private func receive() {
        c.receive(minimumIncompleteLength: 1, maximumLength: 65536) { [weak self] data, _, done, err in
            guard let self, !self.closed else { return }
            if let d = data, !d.isEmpty {
                self.buf.append(contentsOf: d)
                self.process()
            }
            if done || err != nil { self.close(); return }
            if !self.closed { self.receive() }
        }
    }

    func close() {
        guard !closed else { return }
        closed = true
        c.cancel()
        if authed { Log.write("client left: \(device)") }
        server.removed(self)
    }

    private func process() {
        if isWs { parseFrames() } else { parseHttp() }
    }

    /* ---------------------------------------------------------------- HTTP */

    private func parseHttp() {
        guard let end = find(buf, [13, 10, 13, 10]) else {
            if buf.count > 16384 { close() }
            return
        }
        let head = String(decoding: buf[0..<end], as: UTF8.self)
        buf.removeFirst(end + 4)
        let lines = head.components(separatedBy: "\r\n")
        let parts = lines.first?.split(separator: " ") ?? []
        guard parts.count >= 2, parts[0] == "GET" else { respond(405, "text/plain", Data("method not allowed".utf8)); return }
        var headers: [String: String] = [:]
        for l in lines.dropFirst() {
            guard let i = l.firstIndex(of: ":") else { continue }
            headers[l[..<i].lowercased()] = l[l.index(after: i)...].trimmingCharacters(in: .whitespaces)
        }
        let path = String(parts[1].split(separator: "?", maxSplits: 1).first ?? "")

        if path == "/ws" {
            guard headers["upgrade"]?.lowercased() == "websocket", let key = headers["sec-websocket-key"] else {
                respond(400, "text/plain", Data("websocket expected".utf8)); return
            }
            let accept = Data(Insecure.SHA1.hash(data: Data((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").utf8))).base64EncodedString()
            let resp = "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: \(accept)\r\n\r\n"
            c.send(content: Data(resp.utf8), completion: .contentProcessed { _ in })
            isWs = true
            if !buf.isEmpty { parseFrames() }
            return
        }
        if path == "/" {
            respond(200, "text/plain; charset=utf-8", Data("MoniTool Agent \(AgentInfo.version) (macOS) — open the MoniTool app on your phone.".utf8))
            return
        }
        if path.hasPrefix("/img/") {
            let auth = headers["authorization"] ?? ""
            let token = auth.hasPrefix("Bearer ") ? String(auth.dropFirst(7)) : ""
            guard server.cfg.findToken(token) != nil else { respond(401, "text/plain", Data("unauthorized".utf8)); return }
            let id = String(path.dropFirst(5))
            if let img = ImageStore.get(id) { respond(200, img.type, img.data) } else { respond(404, "text/plain", Data("not found".utf8)) }
            return
        }
        respond(404, "text/plain", Data("not found".utf8))
    }

    private func respond(_ code: Int, _ type: String, _ body: Data) {
        let reason = [200: "OK", 400: "Bad Request", 401: "Unauthorized", 404: "Not Found", 405: "Method Not Allowed"][code] ?? "OK"
        var d = Data("HTTP/1.1 \(code) \(reason)\r\nContent-Type: \(type)\r\nContent-Length: \(body.count)\r\nConnection: close\r\nCache-Control: no-store\r\n\r\n".utf8)
        d.append(body)
        c.send(content: d, completion: .contentProcessed { [weak self] _ in self?.close() })
    }

    /* ---------------------------------------------------------------- WebSocket frames */

    private func parseFrames() {
        while !closed && buf.count >= 2 {
            let b0 = buf[0], b1 = buf[1]
            let fin = b0 & 0x80 != 0, op = b0 & 0x0F, masked = b1 & 0x80 != 0
            var len = Int(b1 & 0x7F), idx = 2
            if len == 126 {
                guard buf.count >= 4 else { return }
                len = Int(buf[2]) << 8 | Int(buf[3]); idx = 4
            } else if len == 127 {
                guard buf.count >= 10 else { return }
                var l: UInt64 = 0
                for i in 2..<10 { l = l << 8 | UInt64(buf[i]) }
                guard l <= 64 * 1024 else { close(); return }
                len = Int(l); idx = 10
            }
            guard len <= 64 * 1024 else { close(); return }
            var mask: [UInt8] = []
            if masked {
                guard buf.count >= idx + 4 else { return }
                mask = Array(buf[idx..<idx + 4]); idx += 4
            }
            guard buf.count >= idx + len else { return }
            var payload = Array(buf[idx..<idx + len])
            buf.removeFirst(idx + len)
            if masked { for i in 0..<payload.count { payload[i] ^= mask[i & 3] } }

            switch op {
            case 0x0, 0x1, 0x2:
                frag.append(contentsOf: payload)
                if frag.count > 64 * 1024 { close(); return }
                if fin {
                    let msg = frag
                    frag = []
                    onMessage(msg)
                }
            case 0x8:
                sendFrame(0x8, payload.count >= 2 ? Array(payload.prefix(2)) : [0x03, 0xE8]) { [weak self] in self?.close() }
                return
            case 0x9:
                sendFrame(0xA, payload)
            default:
                break // pong or unknown
            }
        }
    }

    private func sendFrame(_ op: UInt8, _ payload: [UInt8], then: (() -> Void)? = nil) {
        var f: [UInt8] = [0x80 | op]
        let n = payload.count
        if n < 126 { f.append(UInt8(n)) }
        else if n < 65536 { f += [126, UInt8(n >> 8), UInt8(n & 0xFF)] }
        else { f.append(127); for i in (0..<8).reversed() { f.append(UInt8((UInt64(n) >> (UInt64(i) * 8)) & 0xFF)) } }
        f += payload
        pending += 1
        c.send(content: Data(f), completion: .contentProcessed { [weak self] err in
            guard let self else { return }
            self.pending -= 1
            if err != nil { self.close() }
            then?()
        })
    }

    private func sendText(_ data: Data) { sendFrame(0x1, Array(data)) }

    private func sendJson(_ o: [String: Any]) {
        if let d = try? JSONSerialization.data(withJSONObject: o) { sendText(d) }
    }

    private func closeWith(_ code: UInt16) {
        sendFrame(0x8, [UInt8(code >> 8), UInt8(code & 0xFF)]) { [weak self] in self?.close() }
    }

    /* ---------------------------------------------------------------- protocol */

    private func onMessage(_ bytes: [UInt8]) {
        let m = (try? JSONSerialization.jsonObject(with: Data(bytes))) as? [String: Any] ?? [:]
        let t = m["t"] as? String ?? ""
        if !authed { authenticate(t, m); return }
        switch t {
        case "ping":
            sendJson(["t": "pong", "n": (m["n"] as? NSNumber)?.intValue ?? 0])
        case "rate":
            rateMs = min(5000, max(250, (m["ms"] as? NSNumber)?.intValue ?? 1000))
            server.clientsChanged()
        case "sensors":
            sensors = m["on"] as? Bool ?? false
        case "deck":
            deck = m["on"] as? Bool ?? false
        case "cmd":
            server.deck.run(m, from: device)
        default:
            break
        }
    }

    private func authenticate(_ t: String, _ m: [String: Any]) {
        let cfg = server.cfg
        switch t {
        case "pair":
            let code = m["code"] as? String ?? ""
            if server.codeRateLimited() || !cfg.checkCode(code) {
                server.badCode()
                sendJson(["t": "error", "code": "bad_code"])
                closeWith(1008)
                return
            }
            let dev = cfg.addDevice(m["device"] as? String ?? "")
            device = dev.device
            sendJson(["t": "paired", "token": dev.token, "id": cfg.id, "name": cfg.name])
            server.paired(dev.device)
        case "hello":
            let token = m["token"] as? String ?? ""
            guard let dev = cfg.findToken(token) else {
                sendJson(["t": "error", "code": "bad_token"])
                closeWith(1008)
                return
            }
            cfg.touch(token)
            device = dev.device
            sendJson(["t": "welcome", "id": cfg.id, "name": cfg.name, "ver": AgentInfo.version])
        default:
            sendJson(["t": "error", "code": "expected_auth"])
            closeWith(1008)
            return
        }
        authed = true
        Log.write("client connected: \(device) \(c.endpoint)")
        server.clientsChanged()
        tick()
    }

    /// Pushes a snapshot every rateMs when the sampler has a new one, and deck changes within ~250 ms.
    private func tick() {
        guard !closed else { return }
        let now = DispatchTime.now().uptimeNanoseconds / 1_000_000
        if now >= nextSnap {
            nextSnap = now + UInt64(rateMs)
            let (ver, data) = server.sampler.latest(sensors: sensors)
            // a phone that cannot keep up skips snapshots instead of queueing them
            if ver != lastVer && pending < 4 {
                lastVer = ver
                sendText(data)
            }
        }
        if !deck {
            lastDeck = -1
        } else {
            let (ver, data) = server.deck.latest()
            if ver != lastDeck { lastDeck = ver; sendText(data) }
        }
        let wait = deck ? min(rateMs, 250) : min(rateMs, 1000)
        q.asyncAfter(deadline: .now() + .milliseconds(wait)) { [weak self] in self?.tick() }
    }
}

private func find(_ hay: [UInt8], _ needle: [UInt8]) -> Int? {
    guard hay.count >= needle.count else { return nil }
    outer: for i in 0...(hay.count - needle.count) {
        for j in 0..<needle.count where hay[i + j] != needle[j] { continue outer }
        return i
    }
    return nil
}
