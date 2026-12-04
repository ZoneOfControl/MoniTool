using System.Collections.Concurrent;
using System.Diagnostics;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;
using Microsoft.Win32;

namespace MoniTool.Agent;

/// <summary>Images the phone can download by id from GET /img/{id}.</summary>
public static class ImageStore
{
    static readonly ConcurrentDictionary<string, (byte[] data, string type)> Images = new();
    static readonly ConcurrentQueue<string> Order = new();

    public static void Put(string id, byte[] data, string type)
    {
        if (Images.TryAdd(id, (data, type))) Order.Enqueue(id);
        while (Order.Count > 40 && Order.TryDequeue(out var old)) Images.TryRemove(old, out _);
    }

    public static bool Has(string id) => Images.ContainsKey(id);
    public static (byte[] data, string type)? Get(string id) => Images.TryGetValue(id, out var v) ? v : null;

    public static string Hash(string s) => Convert.ToHexString(SHA1.HashData(Encoding.UTF8.GetBytes(s)))[..16].ToLowerInvariant();

    /// <summary>Loads an image, fits it into maxSide px and encodes it as JPEG (or PNG when it has transparency).</summary>
    public static byte[]? Encode(Image src, int maxSide, bool png = false)
    {
        try
        {
            var scale = Math.Min(1.0, (double)maxSide / Math.Max(src.Width, src.Height));
            var w = Math.Max(1, (int)(src.Width * scale));
            var h = Math.Max(1, (int)(src.Height * scale));
            using var bmp = new Bitmap(w, h, png ? PixelFormat.Format32bppArgb : PixelFormat.Format24bppRgb);
            using (var g = Graphics.FromImage(bmp))
            {
                g.InterpolationMode = InterpolationMode.HighQualityBicubic;
                g.SmoothingMode = SmoothingMode.HighQuality;
                g.PixelOffsetMode = PixelOffsetMode.HighQuality;
                g.DrawImage(src, 0, 0, w, h);
            }
            using var ms = new MemoryStream();
            if (png) bmp.Save(ms, ImageFormat.Png);
            else
            {
                var enc = ImageCodecInfo.GetImageEncoders().First(c => c.FormatID == ImageFormat.Jpeg.Guid);
                using var p = new EncoderParameters(1);
                p.Param[0] = new EncoderParameter(System.Drawing.Imaging.Encoder.Quality, 85L);
                bmp.Save(ms, enc, p);
            }
            return ms.ToArray();
        }
        catch (Exception e) { Log.Write("encode: " + e.Message); return null; }
    }

    public static byte[]? EncodeFile(string path, int maxSide)
    {
        try
        {
            using var fs = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete);
            using var img = Image.FromStream(fs);
            return Encode(img, maxSide);
        }
        catch (Exception e) { Log.Write($"load {path}: {e.Message}"); return null; }
    }
}

/// <summary>What is in front on the PC: a game or app, whether it is fullscreen, and its artwork.</summary>
public sealed record Foreground(string Kind, string Name, bool Full, string? Art, string? ArtP, bool Icon);

/// <summary>
/// Polls the desktop wallpaper and the foreground window once a second on its own STA thread
/// (shell icon extraction needs COM). Artwork is prepared in the background and put into <see cref="ImageStore"/>.
/// </summary>
public sealed class VisualsWatcher : IDisposable
{
    readonly Func<double?> _gpuLoad;
    readonly Thread _thread;
    volatile bool _stop;
    static readonly HttpClient Http = new() { Timeout = TimeSpan.FromSeconds(8) };

    public string? WallpaperId { get; private set; }
    public Foreground? Current { get; private set; }

    string _wallKey = "";
    string? _lastExe;
    long _nextWallCheck;
    readonly Steam _steam = new();
    readonly ConcurrentDictionary<string, Task> _artJobs = new();

    public VisualsWatcher(Func<double?> gpuLoad)
    {
        _gpuLoad = gpuLoad;
        _thread = new Thread(Loop) { IsBackground = true, Name = "visuals" };
        _thread.SetApartmentState(ApartmentState.STA);
        _thread.Start();
    }

    void Loop()
    {
        while (!_stop)
        {
            try
            {
                if (Environment.TickCount64 >= _nextWallCheck)
                {
                    CheckWallpaper();
                    _nextWallCheck = Environment.TickCount64 + 3000;
                }
                Current = ReadForeground();
            }
            catch (Exception e) { Log.Write("visuals: " + e.Message); }
            Thread.Sleep(1000);
        }
    }

    /* ---------------- wallpaper ---------------- */

    [DllImport("user32.dll", CharSet = CharSet.Unicode)]
    static extern bool SystemParametersInfo(uint action, uint uParam, StringBuilder vParam, uint winIni);

    void CheckWallpaper()
    {
        var sb = new StringBuilder(520);
        SystemParametersInfo(0x0073 /* SPI_GETDESKWALLPAPER */, (uint)sb.Capacity, sb, 0);
        var path = sb.ToString();
        // slideshow / Spotlight: Windows keeps the current picture in TranscodedWallpaper
        if (string.IsNullOrEmpty(path) || !File.Exists(path))
            path = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), @"Microsoft\Windows\Themes\TranscodedWallpaper");
        if (!File.Exists(path)) { WallpaperId = null; return; }

        var fi = new FileInfo(path);
        var key = $"{path}|{fi.LastWriteTimeUtc.Ticks}|{fi.Length}";
        if (key == _wallKey) return;
        var id = "w-" + ImageStore.Hash(key);
        var data = ImageStore.EncodeFile(path, 2400);
        if (data == null) return;
        ImageStore.Put(id, data, "image/jpeg");
        _wallKey = key;
        WallpaperId = id;
        Log.Write("wallpaper changed: " + path);
    }

    /* ---------------- foreground window ---------------- */

    [StructLayout(LayoutKind.Sequential)] struct RECT { public int L, T, R, B; }
    [StructLayout(LayoutKind.Sequential)] struct MONITORINFO { public int cbSize; public RECT rcMonitor, rcWork; public uint dwFlags; }

    [DllImport("user32.dll")] static extern IntPtr GetForegroundWindow();
    [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr h, out uint pid);
    [DllImport("user32.dll")] static extern bool GetWindowRect(IntPtr h, out RECT r);
    [DllImport("user32.dll")] static extern IntPtr MonitorFromWindow(IntPtr h, uint flags);
    [DllImport("user32.dll")] static extern bool GetMonitorInfo(IntPtr m, ref MONITORINFO mi);
    [DllImport("user32.dll", CharSet = CharSet.Unicode)] static extern int GetClassName(IntPtr h, StringBuilder s, int n);
    [DllImport("user32.dll", CharSet = CharSet.Unicode)] static extern int GetWindowText(IntPtr h, StringBuilder s, int n);
    [DllImport("kernel32.dll")] static extern IntPtr OpenProcess(uint access, bool inherit, uint pid);
    [DllImport("kernel32.dll")] static extern bool CloseHandle(IntPtr h);
    [DllImport("kernel32.dll", CharSet = CharSet.Unicode)] static extern bool QueryFullProcessImageName(IntPtr h, int flags, StringBuilder s, ref int size);

    static readonly HashSet<string> ShellClasses = new(StringComparer.OrdinalIgnoreCase)
        { "Progman", "WorkerW", "Shell_TrayWnd", "Shell_SecondaryTrayWnd", "Windows.UI.Core.CoreWindow", "NotifyIconOverflowWindow" };

    static readonly string[] GamePaths =
    {
        @"\steamapps\common\", @"\Epic Games\", @"\GOG Galaxy\Games\", @"\GOG Games\", @"\XboxGames\",
        @"\Riot Games\", @"\Ubisoft Game Launcher\games\", @"\EA Games\", @"\Electronic Arts\", @"\Battle.net\",
        @"\Blizzard\", @"\Rockstar Games\", @"\Wargaming.net\", @"\Games\",
    };

    Foreground? ReadForeground()
    {
        var h = GetForegroundWindow();
        if (h == IntPtr.Zero) return null;
        var cls = new StringBuilder(256);
        GetClassName(h, cls, cls.Capacity);
        if (ShellClasses.Contains(cls.ToString())) return null;

        GetWindowThreadProcessId(h, out var pid);
        if (pid == Environment.ProcessId) return null;
        var exe = ProcessPath(pid);
        if (exe != _lastExe) { Log.Write($"foreground: {exe ?? "?"} ({cls})"); _lastExe = exe; }
        if (exe == null) return null;

        GetWindowRect(h, out var r);
        var mi = new MONITORINFO { cbSize = Marshal.SizeOf<MONITORINFO>() };
        GetMonitorInfo(MonitorFromWindow(h, 2), ref mi);
        var full = r.L <= mi.rcMonitor.L && r.T <= mi.rcMonitor.T && r.R >= mi.rcMonitor.R && r.B >= mi.rcMonitor.B;

        var steam = _steam.Find(exe);
        var launcherGame = steam != null || GamePaths.Any(p => exe.Contains(p, StringComparison.OrdinalIgnoreCase));
        var isGame = launcherGame || (full && (_gpuLoad() ?? 0) > 40);

        string name;
        if (steam != null) name = steam.Value.name;
        else
        {
            try
            {
                var v = FileVersionInfo.GetVersionInfo(exe);
                name = !string.IsNullOrWhiteSpace(v.FileDescription) ? v.FileDescription! :
                       !string.IsNullOrWhiteSpace(v.ProductName) ? v.ProductName! : Path.GetFileNameWithoutExtension(exe);
            }
            catch { name = Path.GetFileNameWithoutExtension(exe); }
        }

        if (steam != null)
        {
            var (appid, _) = steam.Value;
            string hId = $"s-{appid}-h", pId = $"s-{appid}-p";
            Prepare($"steam{appid}", () => _steam.LoadArt(appid, hId, pId));
            bool hasH = ImageStore.Has(hId), hasP = ImageStore.Has(pId);
            if (hasH || hasP)
                return new Foreground("game", name, full, hasH ? hId : pId, hasP ? pId : hId, false);
        }

        var iconId = "i-" + ImageStore.Hash(exe.ToLowerInvariant());
        if (!ImageStore.Has(iconId)) { var png = ShellIcon.Get(exe, 256); if (png != null) ImageStore.Put(iconId, png, "image/png"); }
        return new Foreground(isGame ? "game" : "app", name, full,
            ImageStore.Has(iconId) ? iconId : null, null, true);
    }

    void Prepare(string key, Func<Task> job)
    {
        if (_artJobs.ContainsKey(key)) return;
        _artJobs[key] = Task.Run(async () =>
        {
            try { await job(); } catch (Exception e) { Log.Write($"art {key}: {e.Message}"); }
        });
    }

    static string? ProcessPath(uint pid)
    {
        var h = OpenProcess(0x1000 /* QUERY_LIMITED_INFORMATION */, false, pid);
        if (h == IntPtr.Zero) return null;
        try
        {
            var sb = new StringBuilder(1024);
            var n = sb.Capacity;
            return QueryFullProcessImageName(h, 0, sb, ref n) ? sb.ToString() : null;
        }
        finally { CloseHandle(h); }
    }

    public void Dispose() => _stop = true;

    /* ---------------- Steam ---------------- */

    sealed class Steam
    {
        string? _root;
        List<(string lib, string appid, string name, string dir)> _apps = new();
        long _nextScan;

        public (string appid, string name)? Find(string exe)
        {
            if (Environment.TickCount64 >= _nextScan) { Scan(); _nextScan = Environment.TickCount64 + 5 * 60_000; }
            var i = exe.IndexOf(@"\steamapps\common\", StringComparison.OrdinalIgnoreCase);
            if (i < 0) return null;
            var lib = exe[..i];
            var rest = exe[(i + @"\steamapps\common\".Length)..];
            var dir = rest.Split('\\')[0];
            var a = _apps.FirstOrDefault(x => x.dir.Equals(dir, StringComparison.OrdinalIgnoreCase)
                                              && x.lib.Equals(lib, StringComparison.OrdinalIgnoreCase));
            if (a.appid == null) a = _apps.FirstOrDefault(x => x.dir.Equals(dir, StringComparison.OrdinalIgnoreCase));
            return a.appid == null ? null : (a.appid, a.name);
        }

        void Scan()
        {
            try
            {
                _root ??= (Registry.CurrentUser.OpenSubKey(@"Software\Valve\Steam")?.GetValue("SteamPath") as string)?.Replace('/', '\\');
                if (_root == null || !Directory.Exists(_root)) return;
                var libs = new HashSet<string>(StringComparer.OrdinalIgnoreCase) { _root };
                var vdf = Path.Combine(_root, @"steamapps\libraryfolders.vdf");
                if (File.Exists(vdf))
                    foreach (Match m in Regex.Matches(File.ReadAllText(vdf), "\"path\"\\s+\"([^\"]+)\""))
                        libs.Add(m.Groups[1].Value.Replace(@"\\", @"\"));
                var list = new List<(string, string, string, string)>();
                foreach (var lib in libs)
                {
                    var sa = Path.Combine(lib, "steamapps");
                    if (!Directory.Exists(sa)) continue;
                    foreach (var acf in Directory.EnumerateFiles(sa, "appmanifest_*.acf"))
                    {
                        var t = File.ReadAllText(acf);
                        string G(string k) => Regex.Match(t, $"\"{k}\"\\s+\"([^\"]*)\"").Groups[1].Value;
                        list.Add((lib.TrimEnd('\\'), G("appid"), G("name"), G("installdir")));
                    }
                }
                _apps = list;
            }
            catch (Exception e) { Log.Write("steam scan: " + e.Message); }
        }

        /// <summary>Hero (wide) and 600x900 (portrait) art: from Steam's local cache, else from the Steam CDN.</summary>
        public async Task LoadArt(string appid, string heroId, string portraitId)
        {
            foreach (var (file, id, max) in new[] { ("library_hero.jpg", heroId, 2400), ("library_600x900.jpg", portraitId, 1200) })
            {
                byte[]? data = null;
                var local = FindCached(appid, file);
                if (local != null) data = ImageStore.EncodeFile(local, max);
                if (data == null)
                {
                    try
                    {
                        var bytes = await Http.GetByteArrayAsync($"https://cdn.cloudflare.steamstatic.com/steam/apps/{appid}/{file}");
                        using var img = Image.FromStream(new MemoryStream(bytes));
                        data = ImageStore.Encode(img, max);
                    }
                    catch { /* no such art */ }
                }
                if (data != null) ImageStore.Put(id, data, "image/jpeg");
            }
        }

        string? FindCached(string appid, string file)
        {
            if (_root == null) return null;
            var cache = Path.Combine(_root, @"appcache\librarycache");
            var flat = Path.Combine(cache, $"{appid}_{file}");
            if (File.Exists(flat)) return flat;
            var dir = Path.Combine(cache, appid);
            if (!Directory.Exists(dir)) return null;
            return Directory.EnumerateFiles(dir, file, SearchOption.AllDirectories).FirstOrDefault();
        }
    }
}

/// <summary>256 px shell icon of an exe with alpha, as PNG.</summary>
static class ShellIcon
{
    [ComImport, Guid("bcc18b79-ba16-442f-80c4-8a59c30c463b"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IShellItemImageFactory { [PreserveSig] int GetImage(SIZE size, int flags, out IntPtr hbm); }

    [StructLayout(LayoutKind.Sequential)] struct SIZE { public int cx, cy; }

    [StructLayout(LayoutKind.Sequential)]
    struct BITMAP { public int bmType, bmWidth, bmHeight, bmWidthBytes; public ushort bmPlanes, bmBitsPixel; public IntPtr bmBits; }

    [DllImport("shell32.dll", CharSet = CharSet.Unicode, PreserveSig = false)]
    static extern void SHCreateItemFromParsingName(string path, IntPtr pbc, [MarshalAs(UnmanagedType.LPStruct)] Guid riid,
        [MarshalAs(UnmanagedType.Interface)] out IShellItemImageFactory ppv);

    [DllImport("gdi32.dll")] static extern int GetObject(IntPtr h, int size, out BITMAP bmp);
    [DllImport("gdi32.dll")] static extern bool DeleteObject(IntPtr h);

    public static byte[]? Get(string path, int size)
    {
        IntPtr hbm = IntPtr.Zero;
        try
        {
            SHCreateItemFromParsingName(path, IntPtr.Zero, typeof(IShellItemImageFactory).GUID, out var f);
            // SIIGBF_BIGGERSIZEOK | SIIGBF_ICONONLY
            if (f.GetImage(new SIZE { cx = size, cy = size }, 0x1 | 0x4, out hbm) != 0) return null;
            GetObject(hbm, Marshal.SizeOf<BITMAP>(), out var b);
            if (b.bmBits == IntPtr.Zero || b.bmBitsPixel != 32) return null;
            using var bmp = new Bitmap(b.bmWidth, b.bmHeight, b.bmWidthBytes, PixelFormat.Format32bppPArgb, b.bmBits);
            using var copy = new Bitmap(bmp); // detach from the GDI memory
            if (b.bmHeight > 0) copy.RotateFlip(RotateFlipType.RotateNoneFlipY); // DIBs are bottom-up
            return ImageStore.Encode(copy, size, png: true);
        }
        catch { return null; }
        finally { if (hbm != IntPtr.Zero) DeleteObject(hbm); }
    }
}
