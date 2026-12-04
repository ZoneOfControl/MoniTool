using System.Diagnostics;
using System.Security.Cryptography;
using System.Text.Json.Nodes;

namespace MoniTool.Agent;

/// <summary>
/// Self-update from GitHub Releases: checks a minute after start and then every 6 hours, downloads
/// MoniToolAgent.exe of a newer release (checking GitHub's SHA-256 of it) and swaps the running exe:
/// the downloaded copy is started with --apply-update, waits for this process to exit, copies itself
/// over the old exe and starts it again with --updated.
/// </summary>
public sealed class Updater : IDisposable
{
    public const string Repo = "ZoneOfControl/MoniTool";
    const string Asset = "MoniToolAgent.exe";

    public sealed record Release(string Version, string Notes, string Url, long Size, string? Sha256);

    static readonly HttpClient Http = new() { Timeout = TimeSpan.FromMinutes(10) };
    static Updater() => Http.DefaultRequestHeaders.UserAgent.ParseAdd("MoniTool-Agent");

    static string Dir => Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "MoniTool", "update");

    readonly Config _cfg;
    readonly CancellationTokenSource _cts = new();
    string? _announced;

    /// <summary>Raised (on a pool thread) once per new version found by the background check.</summary>
    public event Action<Release>? Available;

    public Updater(Config cfg)
    {
        _cfg = cfg;
        _ = Task.Run(Loop);
    }

    async Task Loop()
    {
        try
        {
            await Task.Delay(TimeSpan.FromMinutes(1), _cts.Token);
            CleanupOld();
            while (!_cts.IsCancellationRequested)
            {
                if (_cfg.CheckUpdates && await CheckAsync() is { } r && r.Version != _announced)
                {
                    _announced = r.Version;
                    Available?.Invoke(r);
                }
                await Task.Delay(TimeSpan.FromHours(6), _cts.Token);
            }
        }
        catch (OperationCanceledException) { }
    }

    /// <summary>The latest release if it is newer than this agent, otherwise null (also when offline).</summary>
    public static async Task<Release?> CheckAsync()
    {
        try
        {
            using var req = new HttpRequestMessage(HttpMethod.Get, $"https://api.github.com/repos/{Repo}/releases/latest");
            req.Headers.Accept.ParseAdd("application/vnd.github+json");
            using var cts = new CancellationTokenSource(TimeSpan.FromSeconds(15));
            using var resp = await Http.SendAsync(req, cts.Token);
            if (!resp.IsSuccessStatusCode) return null;
            var o = JsonNode.Parse(await resp.Content.ReadAsStringAsync(cts.Token))!;
            var version = o["tag_name"]!.GetValue<string>().TrimStart('v');
            if (!IsNewer(version, Program.Version)) return null;
            var a = o["assets"]!.AsArray().FirstOrDefault(x => x?["name"]?.GetValue<string>() == Asset);
            if (a == null) return null;
            var digest = a["digest"]?.GetValue<string>();
            return new Release(version, o["body"]?.GetValue<string>()?.Trim() ?? "",
                a["browser_download_url"]!.GetValue<string>(), a["size"]!.GetValue<long>(),
                digest != null && digest.StartsWith("sha256:") ? digest[7..] : null);
        }
        catch (Exception e)
        {
            Log.Write("update check: " + e.Message);
            return null;
        }
    }

    /// <summary>"1.10.0" &gt; "1.9.2"; a "-suffix" is ignored.</summary>
    public static bool IsNewer(string candidate, string current)
    {
        static int[] Parts(string v) => v.Split('-')[0].Split('.').Select(p => int.TryParse(p, out var n) ? n : 0).ToArray();
        var a = Parts(candidate); var b = Parts(current);
        for (var i = 0; i < Math.Max(a.Length, b.Length); i++)
        {
            var x = i < a.Length ? a[i] : 0; var y = i < b.Length ? b[i] : 0;
            if (x != y) return x > y;
        }
        return false;
    }

    /// <summary>Downloads the new exe into %LOCALAPPDATA%\MoniTool\update and verifies its hash.</summary>
    public static async Task<string> DownloadAsync(Release r, IProgress<double> progress, CancellationToken ct)
    {
        Directory.CreateDirectory(Dir);
        var file = Path.Combine(Dir, $"MoniToolAgent-{r.Version}.exe");
        var part = file + ".part";
        using (var resp = await Http.GetAsync(r.Url, HttpCompletionOption.ResponseHeadersRead, ct))
        {
            resp.EnsureSuccessStatusCode();
            var total = resp.Content.Headers.ContentLength ?? r.Size;
            await using var inp = await resp.Content.ReadAsStreamAsync(ct);
            await using var outp = File.Create(part);
            var buf = new byte[128 * 1024];
            long done = 0;
            int n;
            while ((n = await inp.ReadAsync(buf, ct)) > 0)
            {
                await outp.WriteAsync(buf.AsMemory(0, n), ct);
                done += n;
                if (total > 0) progress.Report((double)done / total);
            }
        }
        if (r.Sha256 != null)
        {
            string hash;
            await using (var s = File.OpenRead(part))
                hash = Convert.ToHexString(await SHA256.HashDataAsync(s, ct)).ToLowerInvariant();
            if (hash != r.Sha256.ToLowerInvariant())
            {
                File.Delete(part);
                throw new InvalidDataException("файл пошкоджений (хеш не збігається)");
            }
        }
        File.Move(part, file, true);
        return file;
    }

    /// <summary>Starts the downloaded exe as the installer and exits this agent.</summary>
    public static void Apply(string newExe)
    {
        var target = Program.ExePath;
        var elevate = !CanWrite(Path.GetDirectoryName(target)!); // e.g. in Program Files without admin rights
        var psi = new ProcessStartInfo(newExe, $"--apply-update \"{target}\" {Environment.ProcessId}")
        {
            UseShellExecute = elevate, Verb = elevate ? "runas" : "",
        };
        Process.Start(psi);
        Log.Write("update: applying " + newExe);
        Application.Exit();
    }

    static bool CanWrite(string dir)
    {
        try
        {
            var probe = Path.Combine(dir, ".monitool-write-test");
            File.WriteAllText(probe, "");
            File.Delete(probe);
            return true;
        }
        catch { return false; }
    }

    /// <summary>
    /// The installer side, run from the downloaded exe: <c>--apply-update &lt;target exe&gt; &lt;old pid&gt;</c>.
    /// Returns true when this process was such an installer (and should exit).
    /// </summary>
    public static bool HandleApply(string[] args)
    {
        if (args.Length < 3 || args[0] != "--apply-update") return false;
        var target = args[1];
        try { Process.GetProcessById(int.Parse(args[2])).WaitForExit(20_000); }
        catch { /* already gone */ }

        Exception? last = null;
        for (var i = 0; i < 40; i++) // the old exe stays locked for a moment after its process ends
        {
            try
            {
                File.Copy(Program.ExePath, target, true);
                last = null;
                break;
            }
            catch (Exception e) { last = e; Thread.Sleep(500); }
        }
        if (last != null)
        {
            Log.Write("update: copy failed: " + last);
            MessageBox.Show($"Не вдалося замінити {target}:\n{last.Message}\n\nЗапускаю попередню версію.", "MoniTool — оновлення",
                MessageBoxButtons.OK, MessageBoxIcon.Warning);
        }
        Process.Start(new ProcessStartInfo(target, last == null ? "--updated" : "") { UseShellExecute = false });
        return true;
    }

    /// <summary>Removes the downloaded installer once the updated agent runs.</summary>
    static void CleanupOld()
    {
        try
        {
            if (!Directory.Exists(Dir)) return;
            foreach (var f in Directory.GetFiles(Dir)) try { File.Delete(f); } catch { /* still running */ }
        }
        catch { }
    }

    public void Dispose() => _cts.Cancel();
}
