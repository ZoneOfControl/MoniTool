using System.Diagnostics;
using System.Net.NetworkInformation;

namespace MoniTool.Agent;

/// <summary>Pings a host once per second; reports average latency, jitter and packet loss.</summary>
public sealed class PingMonitor : IDisposable
{
    readonly string _host;
    readonly Queue<double?> _hist = new(); // null = lost
    readonly CancellationTokenSource _cts = new();
    readonly object _lock = new();

    public PingMonitor(string host)
    {
        _host = host;
        _ = Task.Run(LoopAsync);
    }

    async Task LoopAsync()
    {
        using var p = new Ping();
        while (!_cts.IsCancellationRequested)
        {
            double? rtt = null;
            try
            {
                var r = await p.SendPingAsync(_host, 1000);
                if (r.Status == IPStatus.Success) rtt = r.RoundtripTime;
            }
            catch { }
            lock (_lock)
            {
                _hist.Enqueue(rtt);
                while (_hist.Count > 30) _hist.Dequeue();
            }
            try { await Task.Delay(1000, _cts.Token); } catch { }
        }
    }

    public (double? ping, double? jitter, double? loss) Stats()
    {
        lock (_lock)
        {
            if (_hist.Count == 0) return (null, null, null);
            var ok = _hist.Where(x => x.HasValue).Select(x => x!.Value).ToList();
            var loss = Math.Round(100.0 * (_hist.Count - ok.Count) / _hist.Count, 1);
            if (ok.Count == 0) return (null, null, loss);
            var recent = ok.TakeLast(5).ToList();
            double? jitter = ok.Count > 1 ? Math.Round(ok.Zip(ok.Skip(1), (a, b) => Math.Abs(a - b)).Average(), 1) : null;
            return (Math.Round(recent.Average(), 1), jitter, loss);
        }
    }

    public void Dispose() => _cts.Cancel();
}

/// <summary>Top processes by CPU, grouped by executable name, refreshed every 2 s.</summary>
public sealed class ProcessMonitor
{
    public record ProcInfo(string Name, double Cpu, long Mem);

    readonly Dictionary<int, (TimeSpan cpu, string name)> _prev = new();
    long _prevTicks;
    List<ProcInfo> _top = new();
    long _nextRefresh;
    public int Count { get; private set; }

    public List<ProcInfo> Top(int n)
    {
        var now = Stopwatch.GetTimestamp();
        if (now >= _nextRefresh)
        {
            Refresh(now);
            _nextRefresh = now + Stopwatch.Frequency * 2;
        }
        return _top.Take(n).ToList();
    }

    void Refresh(long now)
    {
        var procs = Process.GetProcesses();
        Count = procs.Length;
        var dt = _prevTicks == 0 ? 0 : (now - _prevTicks) / (double)Stopwatch.Frequency;
        var cores = Environment.ProcessorCount;
        var groups = new Dictionary<string, (double cpu, long mem)>();
        var seen = new Dictionary<int, (TimeSpan, string)>();
        foreach (var p in procs)
        {
            try
            {
                if (p.Id == 0) continue; // Idle
                var name = p.ProcessName;
                var mem = p.WorkingSet64;
                double cpu = 0;
                try
                {
                    var t = p.TotalProcessorTime;
                    seen[p.Id] = (t, name);
                    if (dt > 0 && _prev.TryGetValue(p.Id, out var old) && old.name == name)
                        cpu = (t - old.cpu).TotalSeconds / dt / cores * 100;
                }
                catch { /* access denied for protected processes */ }
                groups[name] = groups.TryGetValue(name, out var g) ? (g.cpu + cpu, g.mem + mem) : (cpu, mem);
            }
            catch { }
            finally { p.Dispose(); }
        }
        _prev.Clear();
        foreach (var kv in seen) _prev[kv.Key] = kv.Value;
        _prevTicks = now;
        _top = groups.Select(kv => new ProcInfo(kv.Key, Math.Round(Math.Max(0, kv.Value.cpu), 1), kv.Value.mem))
            .OrderByDescending(x => x.Cpu).ThenByDescending(x => x.Mem).ToList();
    }
}

public static class Log
{
    static readonly string FilePath = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "MoniTool", "agent.log");

    public static void Write(string msg)
    {
        try
        {
            Directory.CreateDirectory(Path.GetDirectoryName(FilePath)!);
            if (File.Exists(FilePath) && new FileInfo(FilePath).Length > 1_000_000) File.Delete(FilePath);
            File.AppendAllText(FilePath, $"{DateTime.Now:yyyy-MM-dd HH:mm:ss} {msg}{Environment.NewLine}");
        }
        catch { }
    }
}
