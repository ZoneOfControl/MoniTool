import Foundation
import Network
import CryptoKit

/// One TCP connection on the agent's port: either a plain HTTP request (/, /img/{id}) or, after the upgrade
/// handshake, a WebSocket (RFC 6455) carrying the JSON protocol. Everything runs on [queue].
final class HttpConnection {
    let conn: NWConnection
    let queue: DispatchQueue
    private var buffer = Data()
    private var upgraded = false
    private var fragments = Data()
    private var closed = false
    /// Nothing else holds the connection: it keeps itself alive until it is closed.
    private var selfRef: HttpConnection?

    /// HTTP request that is not a WebSocket upgrade: (method, path, headers) → (status, content type, body).
    var onHttp: ((String, String, [String: String]) -> (Int, String, Data))?
    /// After the handshake.
    var onOpen: (() -> Void)?
    var onText: ((String) -> Void)?
    var onClose: (() -> Void)?

    init(_ conn: NWConnection, queue: DispatchQueue) {
        self.conn = conn
        self.queue = queue
    }

    var remote: String {
        if case let .hostPort(host, _) = conn.endpoint { return "\(host)" }
        return "?"
    }

    func start() {
        selfRef = self
        conn.stateUpdateHandler = { [weak self] st in
            switch st {
            case .failed, .cancelled: self?.finish()
            default: break
            }
        }
        conn.start(queue: queue)
        receive()
    }

    private func receive() {
        conn.receive(minimumIncompleteLength: 1, maximumLength: 65536) { [weak self] data, _, done, err in
            guard let self = self else { return }
            if let data = data, !data.isEmpty {
                self.buffer.append(data)
                if self.upgraded { self.parseFrames() } else { self.parseRequest() }
            }
            if done || err != nil { self.finish(); return }
            if !self.closed { self.receive() }
        }
    }

    private func finish() {
        guard !closed else { return }
        closed = true
        conn.cancel()
        onClose?()
        onClose = nil
        onText = nil
        onOpen = nil
        onHttp = nil
        selfRef = nil
    }

    func close() {
        if upgraded { sendFrame(opcode: 0x8, payload: Data()) }
        queue.asyncAfter(deadline: .now() + 0.2) { [weak self] in self?.finish() }
    }

    /* ---------------------------------------------------------------- HTTP */

    private func parseRequest() {
        guard let end = buffer.range(of: Data("\r\n\r\n".utf8)) else {
            if buffer.count > 16384 { finish() }
            return
        }
        let head = String(decoding: buffer[..<end.lowerBound], as: UTF8.self)
        buffer.removeSubrange(..<end.upperBound)
        var lines = head.components(separatedBy: "\r\n")
        let first = lines.removeFirst().split(separator: " ")
        guard first.count >= 2 else { finish(); return }
        let method = String(first[0]), path = String(first[1])
        var headers: [String: String] = [:]
        for l in lines {
            guard let c = l.firstIndex(of: ":") else { continue }
            headers[l[..<c].trimmingCharacters(in: .whitespaces).lowercased()] = l[l.index(after: c)...].trimmingCharacters(in: .whitespaces)
        }

        if headers["upgrade"]?.lowercased() == "websocket", let key = headers["sec-websocket-key"] {
            let accept = Data(Insecure.SHA1.hash(data: Data((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").utf8))).base64EncodedString()
            let resp = "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: \(accept)\r\n\r\n"
            conn.send(content: Data(resp.utf8), completion: .contentProcessed { _ in })
            upgraded = true
            onOpen?()
            if !buffer.isEmpty { parseFrames() }
            return
        }

        let (status, type, body) = onHttp?(method, path, headers) ?? (404, "text/plain", Data("not found".utf8))
        let reason = [200: "OK", 401: "Unauthorized", 404: "Not Found", 400: "Bad Request"][status] ?? "OK"
        var resp = Data("HTTP/1.1 \(status) \(reason)\r\nContent-Type: \(type)\r\nContent-Length: \(body.count)\r\nConnection: close\r\n\r\n".utf8)
        resp.append(body)
        conn.send(content: resp, completion: .contentProcessed { [weak self] _ in self?.finish() })
    }

    /* ---------------------------------------------------------------- WebSocket frames */

    private func parseFrames() {
        while true {
            let b = [UInt8](buffer.prefix(14))
            guard b.count >= 2 else { return }
            let fin = b[0] & 0x80 != 0
            let opcode = b[0] & 0x0F
            let masked = b[1] & 0x80 != 0
            var len = Int(b[1] & 0x7F)
            var pos = 2
            if len == 126 {
                guard b.count >= 4 else { return }
                len = Int(b[2]) << 8 | Int(b[3]); pos = 4
            } else if len == 127 {
                guard b.count >= 10 else { return }
                len = 0
                for i in 2..<10 { len = len << 8 | Int(b[i]) }
                pos = 10
            }
            if len > 1 << 20 { finish(); return }
            var mask: [UInt8] = []
            if masked {
                guard b.count >= pos + 4 else { return }
                mask = Array(b[pos..<pos + 4]); pos += 4
            }
            guard buffer.count >= pos + len else { return }
            var payload = [UInt8](buffer[buffer.startIndex + pos ..< buffer.startIndex + pos + len])
            buffer.removeSubrange(buffer.startIndex ..< buffer.startIndex + pos + len)
            if masked { for i in 0..<payload.count { payload[i] ^= mask[i & 3] } }

            switch opcode {
            case 0x0, 0x1, 0x2: // continuation, text, binary
                fragments.append(contentsOf: payload)
                if fragments.count > 64 * 1024 { finish(); return }
                if fin {
                    let msg = String(decoding: fragments, as: UTF8.self)
                    fragments = Data()
                    onText?(msg)
                }
            case 0x8:
                close()
                return
            case 0x9: // ping → pong with the same payload
                sendFrame(opcode: 0xA, payload: Data(payload))
            default:
                break
            }
        }
    }

    func sendText(_ s: String) { sendFrame(opcode: 0x1, payload: Data(s.utf8)) }
    func sendText(_ d: Data) { sendFrame(opcode: 0x1, payload: d) }

    private func sendFrame(opcode: UInt8, payload: Data) {
        guard !closed else { return }
        var f = Data([0x80 | opcode])
        let n = payload.count
        if n < 126 {
            f.append(UInt8(n))
        } else if n < 65536 {
            f.append(126); f.append(UInt8(n >> 8)); f.append(UInt8(n & 0xFF))
        } else {
            f.append(127)
            for i in (0..<8).reversed() { f.append(UInt8((n >> (i * 8)) & 0xFF)) }
        }
        f.append(payload)
        conn.send(content: f, completion: .contentProcessed { _ in })
    }
}
