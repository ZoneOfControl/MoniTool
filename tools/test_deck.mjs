// Remote deck smoke test: node tools/test_deck.mjs <pairCode> [host]
// Pairs, subscribes to the deck, prints two deck states and nudges the pointer 40 px right and back.
// It changes nothing else on the PC.
const code = process.argv[2], host = process.argv[3] ?? "127.0.0.1";
const ws = new WebSocket(`ws://${host}:47800/ws`);
let decks = 0;
ws.onopen = () => ws.send(JSON.stringify({ t: "pair", code, device: "deck-test" }));
ws.onmessage = (e) => {
  const m = JSON.parse(e.data);
  if (m.t === "error") { console.log("error", m); process.exit(1); }
  if (m.t === "paired") {
    console.log("paired");
    ws.send(JSON.stringify({ t: "deck", on: true }));
    ws.send(JSON.stringify({ t: "cmd", a: "move", dx: 40, dy: 0 }));
    setTimeout(() => ws.send(JSON.stringify({ t: "cmd", a: "move", dx: -40, dy: 0 })), 300);
    return;
  }
  if (m.t === "deck") {
    console.log(JSON.stringify(m, null, 1));
    if (++decks === 2) { ws.close(); process.exit(0); }
  }
};
setTimeout(() => { console.log(decks ? "done" : "timeout: no deck state"); process.exit(decks ? 0 : 2); }, 6000);
