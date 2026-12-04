using System.Management;

namespace MoniTool.Agent;

/// <summary>
/// Fan speeds of Lenovo Legion / LOQ / IdeaPad Gaming laptops. Their fans hang off the embedded controller,
/// which LibreHardwareMonitor can't read, but the BIOS exposes them over WMI (what Lenovo Vantage uses):
/// <list type="bullet">
/// <item>newer models (Legion Gen 9, LOQ): root\WMI LENOVO_OTHER_METHOD.GetFeatureValue(0x04030001 / 0x04030002)</item>
/// <item>older ones: LENOVO_GAMEZONE_DATA.GetFan1Speed / GetFan2Speed</item>
/// </list>
/// Values are RPM. Windows only lets administrators call these, so without admin rights this stays silent.
/// </summary>
sealed class LenovoFans
{
    static readonly TimeSpan Every = TimeSpan.FromSeconds(2);
    const int CpuFanSpeed = 0x04030001, GpuFanSpeed = 0x04030002; // Lenovo capability IDs

    ManagementObject? _other, _gz;
    bool _useOther, _dead;
    DateTime _next;
    List<(string Name, double Rpm)> _last = [];

    /// <summary>What happened, for /diag.</summary>
    public string Status { get; private set; } = "not tried";

    public LenovoFans(bool admin)
    {
        if (!admin) { _dead = true; Status = "skipped: not admin"; return; }
        _other = First("LENOVO_OTHER_METHOD");
        _gz = First("LENOVO_GAMEZONE_DATA");
        if (_other != null)
        {
            // the method exists on older models too but only answers on the ones that support it
            try { Feature(CpuFanSpeed); _useOther = true; }
            catch (Exception e) { Status = "other method: " + e.Message; }
        }
        if (!_useOther && _gz == null)
        {
            _dead = true;
            Status = "not available on this PC";
        }
        Log.Write("Lenovo fans: " + (_dead ? Status : _useOther ? "LENOVO_OTHER_METHOD" : "LENOVO_GAMEZONE_DATA"));
    }

    static ManagementObject? First(string cls)
    {
        try
        {
            using var search = new ManagementObjectSearcher(@"root\WMI", $"SELECT * FROM {cls}");
            return search.Get().Cast<ManagementObject>().FirstOrDefault();
        }
        catch { return null; } // not a Lenovo gaming laptop
    }

    /// <summary>Current speeds, re-read at most every 2 s; empty when unsupported.</summary>
    public List<(string Name, double Rpm)> Read()
    {
        if (_dead || DateTime.UtcNow < _next) return _last;
        _next = DateTime.UtcNow + Every;
        try
        {
            int cpu, gpu;
            if (_useOther) { cpu = Feature(CpuFanSpeed); gpu = Feature(GpuFanSpeed); }
            else { cpu = GameZone("GetFan1Speed"); gpu = GameZone("GetFan2Speed"); }
            var fans = new List<(string, double)>();
            if (cpu is >= 0 and < 20_000) fans.Add(("Вентилятор CPU", cpu));
            if (gpu is >= 0 and < 20_000) fans.Add(("Вентилятор GPU", gpu));
            Status = $"{(_useOther ? "other" : "gamezone")}: cpu {cpu}, gpu {gpu}";
            _last = fans;
        }
        catch (Exception e)
        {
            _dead = true;
            _last = [];
            Status = "read failed: " + e.Message;
            Log.Write("Lenovo fans read failed, giving up: " + e.Message);
        }
        return _last;
    }

    int Feature(int id)
    {
        using var p = _other!.GetMethodParameters("GetFeatureValue");
        p["IDs"] = (uint)id;
        using var r = _other.InvokeMethod("GetFeatureValue", p, null);
        return Convert.ToInt32(r!["value"]);
    }

    int GameZone(string method)
    {
        using var r = _gz!.InvokeMethod(method, null, null);
        return Convert.ToInt32(r!["Data"]);
    }
}
