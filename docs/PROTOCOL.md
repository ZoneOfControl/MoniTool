# MoniTool protocol v1

Agent (Windows) ⇄ App (Android), same LAN.

## Discovery — UDP 47801
Phone broadcasts the ASCII string `MONITOOL_DISCOVER_V1` to `255.255.255.255:47801`.
Agent answers (unicast) with JSON:
```json
{"app":"monitool","v":1,"id":"<agent guid>","name":"LenovoLOQ","port":47800,"ver":"1.0.0"}
```

## Session — WebSocket `ws://<pc>:47800/ws`
First client message must be one of:
- `{"t":"pair","code":"123456","device":"Pixel 8"}` — code shown in the agent's tray window.
- `{"t":"hello","token":"<token>"}` — token received from an earlier pairing.

Server answers:
- `{"t":"paired","token":"…","id":"…","name":"…"}` after a correct code (then streaming starts).
- `{"t":"welcome","id":"…","name":"…","ver":"1.0.0"}` after a valid token.
- `{"t":"error","code":"bad_code"|"bad_token"|"expected_auth"}` and the socket closes.

Client → server after auth:
- `{"t":"ping","n":42}` → `{"t":"pong","n":42}` (round-trip latency phone⇄PC).
- `{"t":"rate","ms":1000}` — push interval, 250…5000 ms.
- `{"t":"sensors","on":true}` — include the full sensor list in each snapshot.

Server → client: `{"t":"snap", …}` every interval. Fields (any may be null/absent):

| key | content |
|---|---|
| `sys` | host, os, uptime (s), procs, threads, admin (bool — sensors limited without admin) |
| `cpu` | name, load %, temp °C, clock MHz, power W, voltage V, cores [load %], coreTemps [°C] |
| `gpus` | [ name, load %, temp, hotspot, memUsed MB, memTotal MB, clock MHz, memClock MHz, power W, fan %, fanRpm ] |
| `ram` | used, total (bytes), load % |
| `disks` | [ name, temp, read, write (B/s), activity %, usedPct ] — physical drives (admin) |
| `volumes` | [ name ("C:"), used, total (bytes) ] — system drive first |
| `net` | down, up (B/s), ping ms, jitter ms, loss %, target |
| `fans` | [ name, rpm ] |
| `battery` | percent, plugged, rate W |
| `top` | [ name, cpu %, mem bytes ] — top 5 processes by CPU |
| `sensors` | [ hw, type, name, value, min, max ] — only when subscribed |
