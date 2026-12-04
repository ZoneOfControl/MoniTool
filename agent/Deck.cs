using System.Diagnostics;
using System.Runtime.InteropServices;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Text.Json.Serialization;
using Windows.Media.Control;

namespace MoniTool.Agent;

/// <summary>
/// The phone's remote deck: what plays and how loud (pushed as {"t":"deck"}), and the commands the phone may send.
/// The phone never sends a program path: it launches only the apps pinned to this PC's taskbar, by id.
/// </summary>
public sealed class Deck : IDisposable
{
    public sealed record Media(string Title, string Artist, string App, bool Playing, string? Art, double? Pos, double? Dur);
    public sealed record Pin(string Id, string Name, string? Icon);

    readonly Config _cfg;
    readonly CancellationTokenSource _cts = new();
    readonly Thread _pinsThread;
    GlobalSystemMediaTransportControlsSessionManager? _mgr;
    string _artKey = "";
    string? _artId;
    volatile List<(Pin pin, string path)> _pins = new();

    public byte[] Latest { get; private set; } = "{}"u8.ToArray();
    public long Version { get; private set; }

    static readonly JsonSerializerOptions Json = new()
    {
        PropertyNamingPolicy = JsonNamingPolicy.CamelCase,
        DefaultIgnoreCondition = JsonIgnoreCondition.WhenWritingNull,
    };

    public Deck(Config cfg)
    {
        _cfg = cfg;
        _ = Task.Run(Loop);
        // shell icons want an STA thread
        _pinsThread = new Thread(PinsLoop) { IsBackground = true, Name = "pins" };
        _pinsThread.SetApartmentState(ApartmentState.STA);
        _pinsThread.Start();
    }

    /* ================================================================ state */

    async Task Loop()
    {
        var last = "";
        while (!_cts.IsCancellationRequested)
        {
            try
            {
                var (vol, mute) = Audio.Get();
                var media = await ReadMedia();
                var json = JsonSerializer.Serialize(new
                {
                    t = "deck",
                    allow = _cfg.AllowControl,
                    vol = vol.HasValue ? Math.Round(vol.Value, 3) : (double?)null,
                    mute,
                    media,
                    pins = _pins.Select(p => p.pin).ToList(),
                }, Json);
                // position ticks every second while playing: that alone is not worth a push to an idle phone, but it is cheap
                if (json != last) { last = json; Latest = System.Text.Encoding.UTF8.GetBytes(json); Version++; }
            }
            catch (Exception e) { Log.Write("deck: " + e.Message); }
            try { await Task.Delay(700, _cts.Token); } catch { break; }
        }
    }

    async Task<Media?> ReadMedia()
    {
        try
        {
            _mgr ??= await GlobalSystemMediaTransportControlsSessionManager.RequestAsync();
            var s = _mgr.GetCurrentSession();
            if (s == null) return null;
            var p = await s.TryGetMediaPropertiesAsync();
            var playing = s.GetPlaybackInfo().PlaybackStatus == GlobalSystemMediaTransportControlsSessionPlaybackStatus.Playing;
            var app = AppName(s.SourceAppUserModelId);
            var key = $"{p.Title}|{p.Artist}|{app}";
            if (key != _artKey)
            {
                _artKey = key;
                _artId = null;
                if (p.Thumbnail != null)
                {
                    try
                    {
                        using var ws = await p.Thumbnail.OpenReadAsync();
                        using var st = ws.AsStreamForRead();
                        using var img = Image.FromStream(st);
                        var id = "m-" + ImageStore.Hash(key);
                        var data = ImageStore.Encode(img, 600);
                        if (data != null) { ImageStore.Put(id, data, "image/jpeg"); _artId = id; }
                    }
                    catch (Exception e) { Log.Write("media art: " + e.Message); }
                }
            }
            double? pos = null, dur = null;
            try
            {
                var tl = s.GetTimelineProperties();
                if (tl.EndTime > TimeSpan.Zero)
                {
                    dur = Math.Round(tl.EndTime.TotalSeconds);
                    // the position is a snapshot from LastUpdatedTime: advance it while playing
                    var at = tl.Position + (playing ? DateTimeOffset.Now - tl.LastUpdatedTime : TimeSpan.Zero);
                    pos = Math.Round(Math.Clamp(at.TotalSeconds, 0, dur.Value));
                }
            }
            catch { /* some players have no timeline */ }
            if (string.IsNullOrWhiteSpace(p.Title)) return null;
            return new Media(p.Title, p.Artist ?? "", app, playing, _artId, pos, dur);
        }
        catch (Exception e)
        {
            Log.Write("media: " + e.Message);
            _mgr = null;
            return null;
        }
    }

    /// <summary>"Spotify.exe" → Spotify, "Microsoft.ZuneMusic_8wekyb3d8bbwe!App" → ZuneMusic, "chrome" → Chrome.</summary>
    static string AppName(string aumid)
    {
        var s = aumid.Split('!')[0];
        if (s.EndsWith(".exe", StringComparison.OrdinalIgnoreCase)) s = s[..^4];
        if (s.Contains('_')) s = s[..s.IndexOf('_')];
        if (s.Contains('.')) s = s[(s.LastIndexOf('.') + 1)..];
        s = s.Split('\\').Last();
        return s.Length == 0 ? "" : char.ToUpperInvariant(s[0]) + s[1..];
    }

    /* ================================================================ taskbar pins */

    static readonly string PinsDir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
        @"Microsoft\Internet Explorer\Quick Launch\User Pinned\TaskBar");

    void PinsLoop()
    {
        var lastKey = "";
        while (!_cts.IsCancellationRequested)
        {
            try
            {
                var files = Directory.Exists(PinsDir)
                    ? Directory.GetFiles(PinsDir, "*.lnk").OrderBy(File.GetCreationTimeUtc).ToList()
                    : new List<string>();
                var key = string.Join("|", files.Select(f => f + File.GetLastWriteTimeUtc(f).Ticks));
                if (key != lastKey)
                {
                    lastKey = key;
                    var list = new List<(Pin, string)>();
                    foreach (var f in files.Take(16))
                    {
                        var id = ImageStore.Hash(f.ToLowerInvariant());
                        var iconId = "p-" + id;
                        if (!ImageStore.Has(iconId)) { var png = ShellIcon.Get(f, 128); if (png != null) ImageStore.Put(iconId, png, "image/png"); }
                        list.Add((new Pin(id, Path.GetFileNameWithoutExtension(f), ImageStore.Has(iconId) ? iconId : null), f));
                    }
                    _pins = list;
                }
                else
                {
                    // ImageStore keeps only the last 40 images: put evicted icons back
                    foreach (var (pin, path) in _pins)
                        if (pin.Icon != null && !ImageStore.Has(pin.Icon) && ShellIcon.Get(path, 128) is { } png)
                            ImageStore.Put(pin.Icon, png, "image/png");
                }
            }
            catch (Exception e) { Log.Write("pins: " + e.Message); }
            Thread.Sleep(5000);
        }
    }

    /* ================================================================ commands */

    /// <summary>Runs one {"t":"cmd"} from a paired phone. Returns false when control is off on this PC.</summary>
    public bool Run(JsonObject m, string device)
    {
        if (!_cfg.AllowControl) return false;
        string S(string k) => m[k]?.GetValue<string>() ?? "";
        double D(string k) { try { return m[k]?.GetValue<double>() ?? 0; } catch { return 0; } }
        try
        {
            switch (S("a"))
            {
                case "media": _ = MediaKey(S("k")); break;
                case "vol": Audio.Set((float)Math.Clamp(D("v"), 0, 1)); break;
                case "mute": Audio.ToggleMute(); break;
                case "move": Input.Move((int)Math.Round(D("dx")), (int)Math.Round(D("dy"))); break;
                case "click": Input.Click(S("b")); break;
                case "btn": Input.Button(S("b"), m["down"]?.GetValue<bool>() ?? false); break;
                case "scroll": Input.Scroll((int)Math.Round(D("dy")), (int)Math.Round(D("dx"))); break;
                case "keys": Input.Keys(S("k")); break;
                case "text": var s = S("s"); if (s.Length <= 2000) Input.Text(s); break;
                case "launch": Launch(S("id")); break;
                case "power": Power(S("k"), device); break;
            }
        }
        catch (Exception e) { Log.Write($"cmd {S("a")}: {e.Message}"); }
        return true;
    }

    async Task MediaKey(string k)
    {
        var s = _mgr?.GetCurrentSession();
        var ok = s != null && k switch
        {
            "play" => await s.TryTogglePlayPauseAsync(),
            "next" => await s.TrySkipNextAsync(),
            "prev" => await s.TrySkipPreviousAsync(),
            _ => false,
        };
        if (!ok) Input.Keys(k switch { "next" => "medianext", "prev" => "mediaprev", _ => "mediaplay" });
    }

    void Launch(string id)
    {
        var p = _pins.FirstOrDefault(x => x.pin.Id == id);
        if (p.path == null) return;
        Log.Write("launch: " + p.pin.Name);
        Process.Start(new ProcessStartInfo(p.path) { UseShellExecute = true });
    }

    [DllImport("user32.dll")] static extern bool LockWorkStation();
    [DllImport("powrprof.dll")] static extern bool SetSuspendState(bool hibernate, bool force, bool disableWake);
    [DllImport("user32.dll")] static extern bool PostMessage(IntPtr h, uint msg, IntPtr w, IntPtr l);

    static void Power(string k, string device)
    {
        Log.Write($"power {k} from {device}");
        switch (k)
        {
            case "lock": LockWorkStation(); break;
            case "screen": PostMessage(new IntPtr(0xFFFF), 0x0112 /* WM_SYSCOMMAND */, new IntPtr(0xF170) /* SC_MONITORPOWER */, new IntPtr(2)); break;
            case "sleep": SetSuspendState(false, false, false); break;
            case "restart": Program.Run("shutdown", "/r /t 0"); break;
            case "shutdown": Program.Run("shutdown", "/s /t 0"); break;
        }
    }

    public void Dispose() => _cts.Cancel();

    /* ================================================================ Core Audio */

    static class Audio
    {
        [ComImport, Guid("BCDE0395-E52F-467C-8E3D-C4579291692E")] class MMDeviceEnumerator { }

        [ComImport, Guid("A95664D2-9614-4F35-A746-DE8DB63617E6"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
        interface IMMDeviceEnumerator
        {
            [PreserveSig] int EnumAudioEndpoints(int flow, int mask, out IntPtr devices);
            [PreserveSig] int GetDefaultAudioEndpoint(int flow, int role, out IMMDevice device);
        }

        [ComImport, Guid("D666063F-1587-4E43-81F1-B948E807363F"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
        interface IMMDevice
        {
            [PreserveSig] int Activate(ref Guid iid, int ctx, IntPtr p, [MarshalAs(UnmanagedType.IUnknown)] out object o);
        }

        [ComImport, Guid("5CDF2C82-841E-4546-9722-0CF74078229A"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
        interface IAudioEndpointVolume
        {
            [PreserveSig] int RegisterControlChangeNotify(IntPtr p);
            [PreserveSig] int UnregisterControlChangeNotify(IntPtr p);
            [PreserveSig] int GetChannelCount(out uint n);
            [PreserveSig] int SetMasterVolumeLevel(float db, ref Guid ctx);
            [PreserveSig] int SetMasterVolumeLevelScalar(float v, ref Guid ctx);
            [PreserveSig] int GetMasterVolumeLevel(out float db);
            [PreserveSig] int GetMasterVolumeLevelScalar(out float v);
            [PreserveSig] int SetChannelVolumeLevel(uint ch, float db, ref Guid ctx);
            [PreserveSig] int SetChannelVolumeLevelScalar(uint ch, float v, ref Guid ctx);
            [PreserveSig] int GetChannelVolumeLevel(uint ch, out float db);
            [PreserveSig] int GetChannelVolumeLevelScalar(uint ch, out float v);
            [PreserveSig] int SetMute([MarshalAs(UnmanagedType.Bool)] bool mute, ref Guid ctx);
            [PreserveSig] int GetMute([MarshalAs(UnmanagedType.Bool)] out bool mute);
        }

        static IAudioEndpointVolume? Endpoint()
        {
            try
            {
                var en = (IMMDeviceEnumerator)new MMDeviceEnumerator();
                if (en.GetDefaultAudioEndpoint(0 /* render */, 1 /* multimedia */, out var dev) != 0) return null;
                var iid = typeof(IAudioEndpointVolume).GUID;
                return dev.Activate(ref iid, 23 /* CLSCTX_ALL */, IntPtr.Zero, out var o) == 0 ? (IAudioEndpointVolume)o : null;
            }
            catch { return null; }
        }

        public static (double? vol, bool? mute) Get()
        {
            var ep = Endpoint();
            if (ep == null) return (null, null);
            ep.GetMasterVolumeLevelScalar(out var v);
            ep.GetMute(out var m);
            return (v, m);
        }

        public static void Set(float v)
        {
            var ep = Endpoint();
            if (ep == null) return;
            var g = Guid.Empty;
            ep.SetMasterVolumeLevelScalar(v, ref g);
            if (v > 0) ep.SetMute(false, ref g);
        }

        public static void ToggleMute()
        {
            var ep = Endpoint();
            if (ep == null) return;
            var g = Guid.Empty;
            ep.GetMute(out var m);
            ep.SetMute(!m, ref g);
        }
    }

    /* ================================================================ SendInput */

    static class Input
    {
        [StructLayout(LayoutKind.Sequential)]
        struct MOUSEINPUT { public int dx, dy; public uint data, flags, time; public IntPtr extra; }

        [StructLayout(LayoutKind.Sequential)]
        struct KEYBDINPUT { public ushort vk, scan; public uint flags, time; public IntPtr extra; }

        [StructLayout(LayoutKind.Explicit)]
        struct UNION { [FieldOffset(0)] public MOUSEINPUT mi; [FieldOffset(0)] public KEYBDINPUT ki; }

        [StructLayout(LayoutKind.Sequential)]
        struct INPUT { public uint type; public UNION u; }

        [DllImport("user32.dll", SetLastError = true)] static extern uint SendInput(uint n, INPUT[] inputs, int size);

        static void Send(params INPUT[] i) => SendInput((uint)i.Length, i, Marshal.SizeOf<INPUT>());

        static INPUT Mouse(uint flags, int dx = 0, int dy = 0, int data = 0) =>
            new() { type = 0, u = new UNION { mi = new MOUSEINPUT { dx = dx, dy = dy, flags = flags, data = unchecked((uint)data) } } };

        static INPUT Key(ushort vk, bool up, bool unicode = false, char ch = '\0')
        {
            uint f = up ? 0x2u : 0;
            if (unicode) f |= 0x4; // KEYEVENTF_UNICODE
            else if (Extended.Contains(vk)) f |= 0x1;
            return new() { type = 1, u = new UNION { ki = new KEYBDINPUT { vk = unicode ? (ushort)0 : vk, scan = unicode ? ch : (ushort)0, flags = f } } };
        }

        public static void Move(int dx, int dy)
        {
            if (dx == 0 && dy == 0) return;
            Send(Mouse(0x1 /* MOVE */, Math.Clamp(dx, -500, 500), Math.Clamp(dy, -500, 500)));
        }

        static (uint down, uint up) Flags(string b) => b switch
        {
            "right" => (0x8u, 0x10u),
            "middle" => (0x20u, 0x40u),
            _ => (0x2u, 0x4u),
        };

        public static void Click(string b) { var (d, u) = Flags(b); Send(Mouse(d), Mouse(u)); }

        public static void Button(string b, bool down) { var (d, u) = Flags(b); Send(Mouse(down ? d : u)); }

        /// <summary>Wheel units (120 = one notch); positive [dy] scrolls up, positive [dx] right.</summary>
        public static void Scroll(int dy, int dx)
        {
            if (dy != 0) Send(Mouse(0x800 /* WHEEL */, data: Math.Clamp(dy, -1200, 1200)));
            if (dx != 0) Send(Mouse(0x1000 /* HWHEEL */, data: Math.Clamp(dx, -1200, 1200)));
        }

        public static void Text(string s)
        {
            var list = new List<INPUT>();
            foreach (var ch in s.Replace("\r\n", "\n"))
            {
                if (ch == '\n') { list.Add(Key(0x0D, false)); list.Add(Key(0x0D, true)); continue; }
                list.Add(Key(0, false, true, ch));
                list.Add(Key(0, true, true, ch));
            }
            if (list.Count > 0) Send(list.ToArray());
        }

        /// <summary>"ctrl+shift+esc", "win+d", "alt+f4", "mediaplay": presses all, releases in reverse.</summary>
        public static void Keys(string combo)
        {
            var vks = combo.ToLowerInvariant().Split('+', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries)
                .Select(Vk).ToList();
            if (vks.Count == 0 || vks.Count > 5 || vks.Any(v => v == 0)) return;
            var list = vks.Select(v => Key(v, false)).ToList();
            list.AddRange(Enumerable.Reverse(vks).Select(v => Key(v, true)));
            Send(list.ToArray());
        }

        static readonly HashSet<ushort> Extended = new()
            { 0x21, 0x22, 0x23, 0x24, 0x25, 0x26, 0x27, 0x28, 0x2D, 0x2E, 0x5B, 0x5C, 0x2C, 0xA3, 0xA5 };

        static ushort Vk(string k) => k switch
        {
            "ctrl" => 0xA2, "shift" => 0xA0, "alt" => 0xA4, "win" => 0x5B,
            "tab" => 0x09, "esc" => 0x1B, "enter" => 0x0D, "space" => 0x20, "backspace" => 0x08,
            "del" => 0x2E, "ins" => 0x2D, "home" => 0x24, "end" => 0x23, "pgup" => 0x21, "pgdn" => 0x22,
            "left" => 0x25, "up" => 0x26, "right" => 0x27, "down" => 0x28, "prtsc" => 0x2C,
            "mediaplay" => 0xB3, "medianext" => 0xB0, "mediaprev" => 0xB1,
            "volup" => 0xAF, "voldown" => 0xAE, "volmute" => 0xAD,
            _ when k.Length == 1 && char.IsAsciiLetterOrDigit(k[0]) => char.ToUpperInvariant(k[0]),
            _ when k.Length is 2 or 3 && k[0] == 'f' && int.TryParse(k[1..], out var n) && n is >= 1 and <= 12 => (ushort)(0x6F + n),
            _ => 0,
        };
    }
}
