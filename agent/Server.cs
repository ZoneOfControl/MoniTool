using System.Collections.Concurrent;
using System.Net;
using System.Net.Sockets;
using System.Net.WebSockets;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using Microsoft.AspNetCore.Builder;
using Microsoft.AspNetCore.Hosting;
using Microsoft.AspNetCore.Http;
using Microsoft.Extensions.Logging;

namespace MoniTool.Agent;

/// <summary>WebSocket server (ws://pc:47800/ws) and UDP discovery responder (47801). Protocol: docs/PROTOCOL.md.</summary>
public sealed class Server : IAsyncDisposable
{
    public const int DiscoveryPort = 47801;
    const string Probe = "MONITOOL_DISCOVER_V1";

    readonly Config _cfg;
    readonly Sampler _sampler;
    readonly Deck _deck;
    WebApplication? _app;
    UdpClient? _udp;
    readonly CancellationTokenSource _cts = new();
    readonly ConcurrentDictionary<Guid, Client> _clients = new();
    readonly Queue<DateTime> _badCodes = new();

    public event Action? ClientsChanged;
    public event Action<string>? Paired;
    public IReadOnlyCollection<string> ConnectedDevices => _clients.Values.Select(c => c.Device).ToList();

    sealed class Client
    {
        public string Device = "";
        public int RateMs = 1000;
        public bool Sensors;
        public volatile bool Deck;
    }

    public Server(Config cfg, Sampler sampler, Deck deck)
    {
        _cfg = cfg;
        _sampler = sampler;
        _deck = deck;
    }

    public async Task StartAsync()
    {
        var b = WebApplication.CreateSlimBuilder();
        b.Logging.ClearProviders();
        b.WebHost.UseKestrel(o => o.ListenAnyIP(_cfg.Port));
        _app = b.Build();
        _app.UseWebSockets(new WebSocketOptions { KeepAliveInterval = TimeSpan.FromSeconds(15) });
        _app.MapGet("/", () => Results.Text($"MoniTool Agent {Program.Version} — open the MoniTool app on your phone."));
        // troubleshooting, only from this PC: which account and folders the agent really runs with
        _app.MapGet("/diag", (HttpContext ctx) =>
        {
            if (ctx.Connection.RemoteIpAddress is not { } ip || !IPAddress.IsLoopback(ip)) return Results.NotFound();
            using var me = System.Security.Principal.WindowsIdentity.GetCurrent();
            return Results.Text(string.Join(Environment.NewLine,
                $"version {Program.Version}", $"user {me.Name}", $"admin {Program.IsAdmin()}",
                $"roaming {UserDirs.Roaming}", $"local {UserDirs.Local}",
                $"profile {Environment.GetFolderPath(Environment.SpecialFolder.UserProfile)}",
                $"args {string.Join(' ', Environment.GetCommandLineArgs().Skip(1))}",
                $"fans {_sampler.FanSource}"));
        });
        _app.MapGet("/img/{id}", (string id, HttpContext ctx) =>
        {
            var auth = ctx.Request.Headers.Authorization.ToString();
            var token = auth.StartsWith("Bearer ") ? auth[7..] : "";
            if (token.Length == 0 || _cfg.FindToken(token) == null) return Results.StatusCode(401);
            var img = ImageStore.Get(id);
            return img == null ? Results.NotFound() : Results.Bytes(img.Value.data, img.Value.type);
        });
        _app.Map("/ws", async ctx =>
        {
            if (!ctx.WebSockets.IsWebSocketRequest) { ctx.Response.StatusCode = 400; return; }
            using var ws = await ctx.WebSockets.AcceptWebSocketAsync();
            await HandleAsync(ws, ctx.Connection.RemoteIpAddress);
        });
        await _app.StartAsync();

        _udp = new UdpClient(new IPEndPoint(IPAddress.Any, DiscoveryPort)) { EnableBroadcast = true };
        _ = Task.Run(DiscoveryLoop);
    }

    async Task DiscoveryLoop()
    {
        var reply = Encoding.UTF8.GetBytes(JsonSerializer.Serialize(new
        {
            app = "monitool", v = 1, id = _cfg.Id, name = _cfg.Name, port = _cfg.Port, ver = Program.Version,
        }));
        while (!_cts.IsCancellationRequested)
        {
            try
            {
                var r = await _udp!.ReceiveAsync(_cts.Token);
                if (Encoding.ASCII.GetString(r.Buffer).Trim() == Probe)
                    await _udp.SendAsync(reply, r.RemoteEndPoint, _cts.Token);
            }
            catch (OperationCanceledException) { break; }
            catch (Exception e) { Log.Write("udp: " + e.Message); await Task.Delay(500); }
        }
    }

    static Task SendJson(WebSocket ws, object o, CancellationToken ct) =>
        ws.SendAsync(JsonSerializer.SerializeToUtf8Bytes(o), WebSocketMessageType.Text, true, ct);

    static async Task<JsonObject?> ReceiveJson(WebSocket ws, CancellationToken ct)
    {
        var buf = new byte[8192];
        using var ms = new MemoryStream();
        while (true)
        {
            var r = await ws.ReceiveAsync(buf, ct);
            if (r.MessageType == WebSocketMessageType.Close) return null;
            ms.Write(buf, 0, r.Count);
            if (ms.Length > 64 * 1024) return null;
            if (r.EndOfMessage) break;
        }
        try { return JsonNode.Parse(ms.ToArray()) as JsonObject; } catch { return new JsonObject(); }
    }

    bool CodeRateLimited()
    {
        lock (_badCodes)
        {
            while (_badCodes.Count > 0 && _badCodes.Peek() < DateTime.UtcNow.AddMinutes(-1)) _badCodes.Dequeue();
            return _badCodes.Count >= 5;
        }
    }

    async Task HandleAsync(WebSocket ws, IPAddress? ip)
    {
        var ct = _cts.Token;
        var id = Guid.NewGuid();
        var client = new Client();

        // ---- authentication: first message within 10 s ----
        using var authCts = CancellationTokenSource.CreateLinkedTokenSource(ct);
        authCts.CancelAfter(TimeSpan.FromSeconds(10));
        JsonObject? hello;
        try { hello = await ReceiveJson(ws, authCts.Token); } catch { return; }
        if (hello == null) return;

        var t = hello["t"]?.GetValue<string>();
        if (t == "pair")
        {
            var code = hello["code"]?.GetValue<string>() ?? "";
            if (CodeRateLimited() || code != _cfg.PairCode)
            {
                lock (_badCodes) _badCodes.Enqueue(DateTime.UtcNow);
                await SendJson(ws, new { t = "error", code = "bad_code" }, ct);
                await ws.CloseAsync(WebSocketCloseStatus.PolicyViolation, "bad code", ct);
                return;
            }
            var dev = _cfg.AddDevice(hello["device"]?.GetValue<string>() ?? "");
            client.Device = dev.Device;
            await SendJson(ws, new { t = "paired", token = dev.Token, id = _cfg.Id, name = _cfg.Name }, ct);
            Paired?.Invoke(dev.Device);
        }
        else if (t == "hello")
        {
            var dev = _cfg.FindToken(hello["token"]?.GetValue<string>() ?? "");
            if (dev == null)
            {
                await SendJson(ws, new { t = "error", code = "bad_token" }, ct);
                await ws.CloseAsync(WebSocketCloseStatus.PolicyViolation, "bad token", ct);
                return;
            }
            dev.LastSeen = DateTime.Now;
            client.Device = dev.Device;
            await SendJson(ws, new { t = "welcome", id = _cfg.Id, name = _cfg.Name, ver = Program.Version }, ct);
        }
        else
        {
            await SendJson(ws, new { t = "error", code = "expected_auth" }, ct);
            return;
        }

        Log.Write($"client connected: {client.Device} {ip}");
        _clients[id] = client;
        ClientsChanged?.Invoke();
        var sendLock = new SemaphoreSlim(1, 1);

        // ---- push loop ----
        var push = Task.Run(async () =>
        {
            long lastVer = -1, lastDeck = -1;
            var nextSnap = 0L;
            while (ws.State == WebSocketState.Open && !ct.IsCancellationRequested)
            {
                if (Environment.TickCount64 >= nextSnap)
                {
                    nextSnap = Environment.TickCount64 + client.RateMs;
                    if (_sampler.Version != lastVer)
                    {
                        lastVer = _sampler.Version;
                        await Send(client.Sensors ? _sampler.LatestWithSensors : _sampler.Latest);
                    }
                }
                // the deck is checked more often than snapshots so volume and track changes feel instant
                if (!client.Deck) lastDeck = -1;
                else if (_deck.Version != lastDeck) { lastDeck = _deck.Version; await Send(_deck.Latest); }
                await Task.Delay(client.Deck ? Math.Min(client.RateMs, 250) : client.RateMs, ct);
            }

            async Task Send(byte[] data)
            {
                await sendLock.WaitAsync(ct);
                try { await ws.SendAsync(data, WebSocketMessageType.Text, true, ct); }
                finally { sendLock.Release(); }
            }
        }, ct);

        // ---- receive loop ----
        try
        {
            while (ws.State == WebSocketState.Open)
            {
                var m = await ReceiveJson(ws, ct);
                if (m == null) break;
                switch (m["t"]?.GetValue<string>())
                {
                    case "ping":
                        await sendLock.WaitAsync(ct);
                        try { await SendJson(ws, new { t = "pong", n = m["n"]?.GetValue<int>() ?? 0 }, ct); }
                        finally { sendLock.Release(); }
                        break;
                    case "rate":
                        client.RateMs = Math.Clamp(m["ms"]?.GetValue<int>() ?? 1000, 250, 5000);
                        UpdateSamplerRate();
                        break;
                    case "sensors":
                        client.Sensors = m["on"]?.GetValue<bool>() ?? false;
                        break;
                    case "deck":
                        client.Deck = m["on"]?.GetValue<bool>() ?? false;
                        break;
                    case "cmd":
                        _deck.Run(m, client.Device);
                        break;
                }
            }
        }
        catch { /* disconnected */ }
        finally
        {
            _clients.TryRemove(id, out _);
            UpdateSamplerRate();
            ClientsChanged?.Invoke();
            Log.Write($"client left: {client.Device}");
            try { await push; } catch { }
        }
    }

    void UpdateSamplerRate() =>
        _sampler.IntervalMs = _clients.IsEmpty ? 1000 : _clients.Values.Min(c => c.RateMs);

    public async ValueTask DisposeAsync()
    {
        _cts.Cancel();
        _udp?.Dispose();
        if (_app != null) await _app.DisposeAsync();
    }
}
