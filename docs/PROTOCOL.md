# MoniTool protocol v1

Agent (Windows `agent/`, macOS `mac/`) ⇄ App (Android), same LAN.

## Discovery — UDP 47801
Phone broadcasts the ASCII string `MONITOOL_DISCOVER_V1` to `255.255.255.255:47801`.
Agent answers (unicast) with JSON:
```json
{"app":"monitool","v":1,"id":"<agent guid>","name":"MY-PC","port":47800,"ver":"1.0.0"}
```
The macOS agent adds `"os":"macos"`.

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
| `wall` | image id of the current desktop wallpaper (changes when the wallpaper changes) |
| `fg` | window in front: kind (`game`/`app`), name, full (covers the monitor), art (wide art or app icon id), artP (portrait art id), icon (art is an app icon) |

## Remote deck
Client → server:
- `{"t":"deck","on":true}` — subscribe to deck state (sent while the phone's remote screen is open).
- `{"t":"cmd","a":…}` — one command. Ignored when the PC owner turned off
  «Дозволити керування з телефона» in the tray menu (then `allow` is false).

| `a` | fields | effect |
|---|---|---|
| `media` | `k`: `play` / `next` / `prev` | current media session (falls back to media keys) |
| `vol` | `v`: 0…1 | master volume of the default output (unmutes when > 0) |
| `mute` | — | toggle mute |
| `move` | `dx`, `dy` px | move the pointer |
| `click` | `b`: `left` / `right` / `middle` | click |
| `btn` | `b`, `down`: bool | press / release a button (drag) |
| `scroll` | `dy`, `dx` wheel units (120 = notch) | positive `dy` scrolls up |
| `keys` | `k`: `"ctrl+shift+esc"`, `"win+d"`, `"f11"`… | press a combination (≤ 5 keys) |
| `text` | `s` (≤ 2000 chars) | type text as Unicode |
| `launch` | `id` | start an app pinned to the PC's taskbar (ids come from `pins`) |
| `power` | `k`: `lock` / `screen` / `sleep` / `restart` / `shutdown` | the app asks for a 1.2 s hold on the last three |

The phone never sends a program path or a shell command: it can start only what the PC's owner pinned to the taskbar.

Server → client while subscribed, whenever it changes (checked every ~250 ms):
```json
{"t":"deck","allow":true,"vol":0.42,"mute":false,
 "media":{"title":"…","artist":"…","app":"Spotify","playing":true,"art":"m-…","pos":61,"dur":215},
 "pins":[{"id":"…","name":"Telegram","icon":"p-…"}]}
```
`media` is absent when nothing plays; `art` and `icon` are image ids for `/img/{id}`.

## macOS agent differences
- `sys.admin` is always true: sensors need no root. `gpus[0]` is the Apple GPU (`memUsed` = unified memory in use), `cpu.clock` the average clock of busy cores, `cpu.power` / `gpus[0].power` from IOReport; `coreTemps` is empty.
- `fans` is empty on fanless Macs; `disks` is one row per physical drive; `fg.art` is always the app icon.
- Deck: no `media` (macOS gives other apps no now-playing info); `pins` are the apps kept in the Dock;
  `keys` combinations from the phone are Windows ones and are translated (ctrl → ⌘, `alt+tab` → ⌘Tab, `win+d` → F11 …);
  `power` `screen` sleeps the display, `restart` / `shutdown` go through loginwindow.

## Images — `GET /img/{id}`
Header `Authorization: Bearer <token>`. Returns JPEG (wallpaper, game art) or PNG (app icons); 401 without a valid token.
Ids are content hashes, so the phone can cache them forever.

Game detection: exe under a Steam library (`steamapps\common`) → Steam appid from `appmanifest_*.acf`,
art from Steam's local `appcache\librarycache`, else from the Steam CDN; other launchers' folders or
fullscreen + GPU load > 40 % also count as a game. Other windows get their 256 px shell icon.
