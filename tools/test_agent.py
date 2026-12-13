#!/usr/bin/env python3
"""Protocol smoke test without a phone and without dependencies (macOS has python3).

    python3 tools/test_agent.py <pairCode> [host]

Discovers the agent over UDP, pairs as "test-script", asks for the sensor list, prints the third snapshot
and a ping round trip. Pairing adds a "test-script" phone: remove it with "Forget all phones" in the agent's menu.
"""
import base64
import json
import os
import socket
import struct
import sys
import time

code = sys.argv[1]
host = sys.argv[2] if len(sys.argv) > 2 else "127.0.0.1"

# 1. discovery
u = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
u.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
u.settimeout(2)
u.sendto(b"MONITOOL_DISCOVER_V1", (host, 47801))
try:
    print("discovery:", json.loads(u.recvfrom(2048)[0]))
except socket.timeout:
    print("discovery: no answer")

# 2. WebSocket
s = socket.create_connection((host, 47800), timeout=10)
key = base64.b64encode(os.urandom(16)).decode()
s.sendall(f"GET /ws HTTP/1.1\r\nHost: {host}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
          f"Sec-WebSocket-Key: {key}\r\nSec-WebSocket-Version: 13\r\n\r\n".encode())
buf = b""
while b"\r\n\r\n" not in buf:
    buf += s.recv(4096)
head, buf = buf.split(b"\r\n\r\n", 1)
assert b" 101 " in head.split(b"\r\n")[0], head


def send(obj):
    data = json.dumps(obj).encode()
    mask = os.urandom(4)
    n = len(data)
    hdr = bytes([0x81]) + (bytes([0x80 | n]) if n < 126 else bytes([0x80 | 126]) + struct.pack(">H", n))
    s.sendall(hdr + mask + bytes(b ^ mask[i % 4] for i, b in enumerate(data)))


def recv():
    global buf
    while True:
        if len(buf) >= 2:
            n, i = buf[1] & 0x7F, 2
            if n == 126 and len(buf) >= 4:
                n, i = struct.unpack(">H", buf[2:4])[0], 4
            elif n == 127 and len(buf) >= 10:
                n, i = struct.unpack(">Q", buf[2:10])[0], 10
            if n < 126 or i > 2:
                if len(buf) >= i + n:
                    op, payload, buf = buf[0] & 0x0F, buf[i:i + n], buf[i + n:]
                    if op == 8:
                        return None
                    if op == 1:
                        return json.loads(payload)
                    continue
        chunk = s.recv(65536)
        if not chunk:
            return None
        buf += chunk


send({"t": "pair", "code": code, "device": "test-script"})
m = recv()
print("auth:", {k: (v[:8] + "…" if k == "token" else v) for k, v in (m or {}).items()})
if not m or m.get("t") != "paired":
    sys.exit(1)
send({"t": "sensors", "on": True})
send({"t": "deck", "on": True})
t0 = time.perf_counter()
send({"t": "ping", "n": 1})
snaps, deck = 0, None
deadline = time.time() + 15
while time.time() < deadline:
    m = recv()
    if m is None:
        print("closed")
        sys.exit(1)
    if m["t"] == "pong":
        print(f"rtt ms {(time.perf_counter() - t0) * 1000:.1f}")
    elif m["t"] == "deck":
        deck = m
    elif m["t"] == "snap":
        snaps += 1
        if snaps == 3:
            sensors = m.pop("sensors", [])
            print(json.dumps(m, indent=1, ensure_ascii=False)[:6000])
            print("sensors:", len(sensors), "types:", sorted({x["type"] for x in sensors}))
            for x in sensors:
                print(f"  {x['hw']} / {x['type']} / {x['name']} = {x['value']}")
            print("deck:", json.dumps(deck, ensure_ascii=False)[:1500] if deck else None)
            sys.exit(0)
print("timeout")
sys.exit(2)
