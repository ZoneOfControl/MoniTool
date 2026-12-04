// Protocol smoke test: node tools/test_agent.mjs <pairCode> [host]
import dgram from "node:dgram";
const code = process.argv[2], host = process.argv[3] ?? "127.0.0.1";

// 1. discovery
const sock = dgram.createSocket("udp4");
const found = await new Promise((res) => {
  sock.on("message", (m) => res(JSON.parse(m.toString())));
  sock.bind(() => { sock.setBroadcast(true); sock.send("MONITOOL_DISCOVER_V1", 47801, host); });
  setTimeout(() => res(null), 2000);
});
sock.close();
console.log("discovery:", found);

// 2. pair + stream
const ws = new WebSocket(`ws://${host}:47800/ws`);
let n = 0, t0;
ws.onopen = () => ws.send(JSON.stringify({ t: "pair", code, device: "test-script" }));
ws.onmessage = (e) => {
  const m = JSON.parse(e.data);
  if (m.t === "paired") { console.log("paired, token len", m.token.length); ws.send(JSON.stringify({ t: "sensors", on: true })); t0 = performance.now(); ws.send(JSON.stringify({ t: "ping", n: 1 })); return; }
  if (m.t === "pong") { console.log("rtt ms", (performance.now() - t0).toFixed(1)); return; }
  if (m.t === "error") { console.log("error", m); process.exit(1); }
  if (m.t === "snap" && ++n === 3) {
    const { sensors, ...rest } = m;
    console.log(JSON.stringify(rest, null, 1).slice(0, 4000));
    console.log("sensors:", sensors?.length, "types:", [...new Set(sensors?.map((s) => s.type))].join(","));
    console.log("temps:", sensors?.filter((s) => s.type === "Temperature").map((s) => `${s.hw}/${s.name}=${s.value}`).join(" | "));
    ws.close(); process.exit(0);
  }
};
setTimeout(() => { console.log("timeout"); process.exit(2); }, 15000);
