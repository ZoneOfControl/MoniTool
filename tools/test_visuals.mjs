// node tools/test_visuals.mjs <pairCode> <outDir> — prints wall/fg for a few seconds and saves the images
import fs from "node:fs";
const [code, out] = process.argv.slice(2);
const ws = new WebSocket("ws://127.0.0.1:47800/ws");
let token, n = 0; const got = new Set();
ws.onopen = () => ws.send(JSON.stringify({ t: "pair", code, device: "visuals-test" }));
ws.onmessage = async (e) => {
  const m = JSON.parse(e.data);
  if (m.t === "paired") { token = m.token; return; }
  if (m.t !== "snap") return;
  console.log(++n, "wall:", m.wall, "fg:", JSON.stringify(m.fg));
  for (const id of [m.wall, m.fg?.art, m.fg?.artP].filter(Boolean)) {
    if (got.has(id)) continue; got.add(id);
    const r = await fetch(`http://127.0.0.1:47800/img/${id}`, { headers: { Authorization: `Bearer ${token}` } });
    const b = Buffer.from(await r.arrayBuffer());
    fs.writeFileSync(`${out}/${id}.${r.headers.get("content-type")?.includes("png") ? "png" : "jpg"}`, b);
    console.log("  saved", id, r.status, b.length, "bytes");
  }
  const bad = await fetch(`http://127.0.0.1:47800/img/${m.wall}`);
  if (n === 1) console.log("  no-token status:", bad.status);
  if (n >= 6) process.exit(0);
};
