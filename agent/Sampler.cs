using System.Diagnostics;
using System.Net.NetworkInformation;
using System.Runtime.InteropServices;
using System.Text.Json;
using System.Text.Json.Serialization;
using LibreHardwareMonitor.Hardware;

namespace MoniTool.Agent;

/// <summary>
/// Reads every sensor LibreHardwareMonitor exposes plus OS counters, and keeps the latest
/// snapshot serialized (with and without the full sensor list) for the WebSocket clients.
/// </summary>
public sealed class Sampler : IDisposable
{
    readonly Config _cfg;
    readonly Computer _pc;
    readonly Thread _thread;
    readonly PingMonitor _ping;
    readonly ProcessMonitor _procs = new();
    readonly VisualsWatcher _visuals;
    double? _lastGpuLoad;
    volatile bool _stop;

    public volatile int IntervalMs = 1000;
    public byte[] Latest { get; private set; } = "{}"u8.ToArray();
    public byte[] LatestWithSensors { get; private set; } = "{}"u8.ToArray();
    public long Version { get; private set; }
    public event Action? Updated;
    public bool IsAdmin { get; } = Program.IsAdmin();
    readonly LenovoFans _lenovo;
    public string FanSource => $"lhm {_lhmFans}, lenovo {_lenovo.Status}";
    int _lhmFans;

    long _rx, _tx; long _netTicks;

    static readonly JsonSerializerOptions Json = new()
    {
        PropertyNamingPolicy = JsonNamingPolicy.CamelCase,
        DefaultIgnoreCondition = JsonIgnoreCondition.WhenWritingNull,
        NumberHandling = JsonNumberHandling.AllowNamedFloatingPointLiterals,
    };

    public Sampler(Config cfg)
    {
        _cfg = cfg;
        _pc = new Computer
        {
            IsCpuEnabled = true, IsGpuEnabled = true, IsMemoryEnabled = true, IsMotherboardEnabled = true,
            IsStorageEnabled = true, IsControllerEnabled = true, IsBatteryEnabled = true,
            IsNetworkEnabled = false, IsPsuEnabled = true,
        };
        try { _pc.Open(); } catch (Exception e) { Log.Write("LHM open failed: " + e.Message); }
        _lenovo = new LenovoFans(IsAdmin);
        _ping = new PingMonitor(cfg.PingTarget);
        _visuals = new VisualsWatcher(() => _lastGpuLoad);
        _thread = new Thread(Loop) { IsBackground = true, Name = "sampler" };
        _thread.Start();
    }

    void Loop()
    {
        while (!_stop)
        {
            var sw = Stopwatch.StartNew();
            try { Sample(); } catch (Exception e) { Log.Write("sample: " + e); }
            var wait = IntervalMs - (int)sw.ElapsedMilliseconds;
            if (wait > 0) Thread.Sleep(wait);
        }
    }

    /// <summary>Motherboard fans from LHM; on Lenovo gaming laptops (EC fans LHM can't see) from GameZone WMI.</summary>
    List<FanInfo> ReadFans(List<IHardware> all)
    {
        var fans = all.SelectMany(h => h.Sensors)
            .Where(s => s.SensorType == SensorType.Fan && s.Value is > 0 && s.Hardware.HardwareType is not (HardwareType.GpuNvidia or HardwareType.GpuAmd or HardwareType.GpuIntel))
            .Select(s => new FanInfo(s.Name, R(s.Value)!.Value)).ToList();
        _lhmFans = fans.Count;
        return fans.Count > 0 ? fans : _lenovo.Read().Select(f => new FanInfo(f.Name, f.Rpm)).ToList();
    }

    void Sample()
    {
        foreach (var hw in _pc.Hardware) UpdateDeep(hw);
        var all = _pc.Hardware.SelectMany(Flatten).ToList();

        var snap = new Snap
        {
            Ts = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds(),
            Sys = new SysInfo(Environment.MachineName, OsName(), Environment.TickCount64 / 1000,
                _procs.Count, IsAdmin),
            Cpu = ReadCpu(all),
            Gpus = ReadGpus(all),
            Ram = ReadRam(),
            Disks = ReadDisks(all),
            Volumes = ReadVolumes(),
            Net = ReadNet(),
            Fans = ReadFans(all),
            Battery = ReadBattery(all),
            Top = _procs.Top(8),
            Wall = _visuals.WallpaperId,
            Fg = _visuals.Current,
        };
        _lastGpuLoad = snap.Gpus?.FirstOrDefault()?.Load;

        Latest = JsonSerializer.SerializeToUtf8Bytes(snap, Json);
        snap.Sensors = all.SelectMany(h => h.Sensors.Select(s => new SensorInfo(
            h.Name, s.SensorType.ToString(), s.Name, R(s.Value), R(s.Min), R(s.Max)))).ToList();
        LatestWithSensors = JsonSerializer.SerializeToUtf8Bytes(snap, Json);
        Version++;
        Updated?.Invoke();
    }

    static void UpdateDeep(IHardware h)
    {
        try { h.Update(); } catch { }
        foreach (var s in h.SubHardware) UpdateDeep(s);
    }

    static IEnumerable<IHardware> Flatten(IHardware h) => new[] { h }.Concat(h.SubHardware.SelectMany(Flatten));

    static double? R(float? v) => v is null || float.IsNaN(v.Value) || float.IsInfinity(v.Value) ? null : Math.Round(v.Value, 2);

    static ISensor? Find(IHardware h, SensorType t, params string[] names)
    {
        foreach (var n in names)
        {
            var s = h.Sensors.FirstOrDefault(x => x.SensorType == t && x.Name.Equals(n, StringComparison.OrdinalIgnoreCase) && x.Value != null);
            if (s != null) return s;
        }
        return null;
    }

    /* ---------------- CPU ---------------- */

    CpuInfo? ReadCpu(List<IHardware> all)
    {
        var cpu = all.FirstOrDefault(h => h.HardwareType == HardwareType.Cpu);
        if (cpu == null) return null;
        var temps = cpu.Sensors.Where(s => s.SensorType == SensorType.Temperature && s.Value != null).ToList();
        var temp = Find(cpu, SensorType.Temperature, "Core (Tctl/Tdie)", "CPU Package", "Core (Tctl)", "Core Max", "Core Average")
                   ?? temps.OrderByDescending(s => s.Value).FirstOrDefault();
        var coreClocks = cpu.Sensors.Where(s => s.SensorType == SensorType.Clock && s.Name.Contains("Core #") && s.Value > 0).Select(s => (double)s.Value!).ToList();
        var coreLoads = cpu.Sensors.Where(s => s.SensorType == SensorType.Load && s.Name.StartsWith("CPU Core #") && s.Value != null)
            .OrderBy(s => s.Index).Select(s => R(s.Value) ?? 0).ToList();
        var coreTemps = temps.Where(s => s.Name.Contains("Core #") && !s.Name.Contains("Distance"))
            .OrderBy(s => s.Index).Select(s => R(s.Value) ?? 0).ToList();
        return new CpuInfo(
            cpu.Name,
            R(Find(cpu, SensorType.Load, "CPU Total")?.Value),
            R(temp?.Value),
            coreClocks.Count > 0 ? Math.Round(coreClocks.Average()) : null,
            R(Find(cpu, SensorType.Power, "CPU Package", "Package")?.Value),
            R(Find(cpu, SensorType.Voltage, "CPU Core", "Core (SVI2 TFN)", "Core (SVI3 TFN)", "Core #1")?.Value),
            coreLoads, coreTemps);
    }

    /* ---------------- GPU ---------------- */

    List<GpuInfo> ReadGpus(List<IHardware> all) => all
        .Where(h => h.HardwareType is HardwareType.GpuNvidia or HardwareType.GpuAmd or HardwareType.GpuIntel)
        .OrderBy(h => h.HardwareType == HardwareType.GpuIntel ? 1 : 0) // discrete first
        .Select(g => new GpuInfo(
            g.Name,
            R(Find(g, SensorType.Load, "GPU Core", "D3D 3D")?.Value),
            R(Find(g, SensorType.Temperature, "GPU Core", "GPU VR SoC")?.Value),
            R(Find(g, SensorType.Temperature, "GPU Hot Spot", "GPU Hotspot")?.Value),
            R(Find(g, SensorType.SmallData, "GPU Memory Used", "D3D Dedicated Memory Used")?.Value),
            R(Find(g, SensorType.SmallData, "GPU Memory Total", "D3D Dedicated Memory Total")?.Value),
            R(Find(g, SensorType.Clock, "GPU Core")?.Value),
            R(Find(g, SensorType.Clock, "GPU Memory")?.Value),
            R(Find(g, SensorType.Power, "GPU Package", "GPU Power", "GPU Core")?.Value),
            R(Find(g, SensorType.Control, "GPU Fan", "GPU Fan 1")?.Value),
            R(Find(g, SensorType.Fan, "GPU Fan", "GPU Fan 1")?.Value)))
        .ToList();

    /* ---------------- RAM ---------------- */

    [StructLayout(LayoutKind.Sequential)]
    struct MEMORYSTATUSEX
    {
        public uint dwLength, dwMemoryLoad;
        public ulong ullTotalPhys, ullAvailPhys, ullTotalPageFile, ullAvailPageFile, ullTotalVirtual, ullAvailVirtual, ullAvailExtendedVirtual;
    }

    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool GlobalMemoryStatusEx(ref MEMORYSTATUSEX m);

    static RamInfo? ReadRam()
    {
        var m = new MEMORYSTATUSEX { dwLength = (uint)Marshal.SizeOf<MEMORYSTATUSEX>() };
        if (!GlobalMemoryStatusEx(ref m)) return null;
        var used = m.ullTotalPhys - m.ullAvailPhys;
        return new RamInfo(used, m.ullTotalPhys, Math.Round(100.0 * used / m.ullTotalPhys, 1));
    }

    /* ---------------- disks ---------------- */

    static List<DiskInfo> ReadDisks(List<IHardware> all) => all
        .Where(h => h.HardwareType == HardwareType.Storage)
        .Select(d => new DiskInfo(
            d.Name,
            R(Find(d, SensorType.Temperature, "Temperature", "Composite Temperature")?.Value
              ?? d.Sensors.FirstOrDefault(s => s.SensorType == SensorType.Temperature && s.Value != null)?.Value),
            R(Find(d, SensorType.Throughput, "Read Rate")?.Value) ?? 0,
            R(Find(d, SensorType.Throughput, "Write Rate")?.Value) ?? 0,
            R(Find(d, SensorType.Load, "Total Activity")?.Value),
            R(Find(d, SensorType.Load, "Used Space")?.Value)))
        .ToList();

    static List<VolumeInfo> ReadVolumes()
    {
        var sys = Path.GetPathRoot(Environment.SystemDirectory);
        return DriveInfo.GetDrives()
            .Where(d => d.DriveType == DriveType.Fixed && d.IsReady)
            .OrderBy(d => d.Name == sys ? 0 : 1)
            .Select(d => new VolumeInfo(d.Name.TrimEnd('\\'), d.TotalSize - d.TotalFreeSpace, d.TotalSize))
            .ToList();
    }

    /* ---------------- network ---------------- */

    NetInfo ReadNet()
    {
        long rx = 0, tx = 0;
        foreach (var n in NetworkInterface.GetAllNetworkInterfaces())
        {
            if (n.OperationalStatus != OperationalStatus.Up || n.NetworkInterfaceType is NetworkInterfaceType.Loopback or NetworkInterfaceType.Tunnel) continue;
            if (n.Description.Contains("Virtual", StringComparison.OrdinalIgnoreCase) || n.Description.Contains("Hyper-V", StringComparison.OrdinalIgnoreCase)) continue;
            try { var s = n.GetIPStatistics(); rx += s.BytesReceived; tx += s.BytesSent; } catch { }
        }
        var now = Stopwatch.GetTimestamp();
        double down = 0, up = 0;
        if (_netTicks != 0)
        {
            var dt = (now - _netTicks) / (double)Stopwatch.Frequency;
            if (dt > 0) { down = Math.Max(0, (rx - _rx) / dt); up = Math.Max(0, (tx - _tx) / dt); }
        }
        _rx = rx; _tx = tx; _netTicks = now;
        var (ping, jitter, loss) = _ping.Stats();
        return new NetInfo(Math.Round(down), Math.Round(up), ping, jitter, loss, _cfg.PingTarget);
    }

    /* ---------------- battery ---------------- */

    static BatteryInfo? ReadBattery(List<IHardware> all)
    {
        var ps = System.Windows.Forms.SystemInformation.PowerStatus;
        if (ps.BatteryChargeStatus.HasFlag(BatteryChargeStatus.NoSystemBattery) || ps.BatteryLifePercent > 1) return null;
        var bat = all.FirstOrDefault(h => h.HardwareType == HardwareType.Battery);
        var rate = bat == null ? null : R(Find(bat, SensorType.Power, "Charge/Discharge Rate", "Discharge Rate", "Charge Rate")?.Value);
        return new BatteryInfo(Math.Round(ps.BatteryLifePercent * 100), ps.PowerLineStatus == PowerLineStatus.Online, rate);
    }

    static string? _os;
    static string OsName()
    {
        if (_os != null) return _os;
        var b = Environment.OSVersion.Version.Build;
        return _os = (b >= 22000 ? "Windows 11" : "Windows 10") + $" ({b})";
    }

    public void Dispose()
    {
        _stop = true;
        _ping.Dispose();
        _visuals.Dispose();
        try { _pc.Close(); } catch { }
    }

    /* ---------------- DTOs ---------------- */

    sealed class Snap
    {
        public string T => "snap";
        public long Ts { get; set; }
        public SysInfo? Sys { get; set; }
        public CpuInfo? Cpu { get; set; }
        public List<GpuInfo>? Gpus { get; set; }
        public RamInfo? Ram { get; set; }
        public List<DiskInfo>? Disks { get; set; }
        public List<VolumeInfo>? Volumes { get; set; }
        public NetInfo? Net { get; set; }
        public List<FanInfo>? Fans { get; set; }
        public BatteryInfo? Battery { get; set; }
        public List<ProcessMonitor.ProcInfo>? Top { get; set; }
        public List<SensorInfo>? Sensors { get; set; }
        public string? Wall { get; set; }
        public Foreground? Fg { get; set; }
    }

    record SysInfo(string Host, string Os, long Uptime, int Procs, bool Admin);
    record CpuInfo(string Name, double? Load, double? Temp, double? Clock, double? Power, double? Voltage, List<double> Cores, List<double> CoreTemps);
    record GpuInfo(string Name, double? Load, double? Temp, double? Hotspot, double? MemUsed, double? MemTotal, double? Clock, double? MemClock, double? Power, double? Fan, double? FanRpm);
    record RamInfo(ulong Used, ulong Total, double Load);
    record DiskInfo(string Name, double? Temp, double Read, double Write, double? Activity, double? UsedPct);
    record VolumeInfo(string Name, long Used, long Total);
    record NetInfo(double Down, double Up, double? Ping, double? Jitter, double? Loss, string Target);
    record FanInfo(string Name, double Rpm);
    record BatteryInfo(double Percent, bool Plugged, double? Rate);
    record SensorInfo(string Hw, string Type, string Name, double? Value, double? Min, double? Max);
}
