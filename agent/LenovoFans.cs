using System.Management;

namespace MoniTool.Agent;

/// <summary>
/// Fan speeds of Lenovo Legion / LOQ / IdeaPad Gaming laptops. Their fans hang off the embedded controller,
/// which LibreHardwareMonitor can't read, but the BIOS exposes them through the GameZone WMI interface
/// (the one Lenovo Vantage uses): root\WMI LENOVO_GAMEZONE_DATA.GetFan1Speed / GetFan2Speed, in RPM.
/// Windows only lets administrators call it, so without admin rights this stays silent.
/// </summary>
sealed class LenovoFans
{
    static readonly TimeSpan Every = TimeSpan.FromSeconds(2);

    ManagementObject? _gz;
    int _count;
    bool _dead;
    DateTime _next;
    List<(string Name, double Rpm)> _last = [];

    /// <summary>What happened, for /diag.</summary>
    public string Status { get; private set; } = "not tried";

    public LenovoFans(bool admin)
    {
        if (!admin) { _dead = true; Status = "skipped: not admin"; return; }
        try
        {
            using var search = new ManagementObjectSearcher(@"root\WMI", "SELECT * FROM LENOVO_GAMEZONE_DATA");
            _gz = search.Get().Cast<ManagementObject>().FirstOrDefault();
            if (_gz == null) { _dead = true; Status = "no instance"; Log.Write("Lenovo GameZone: no instance"); return; }
            _count = Math.Clamp(Call("GetFanCount") ?? 2, 1, 2);
            Status = $"{_count} fan(s)";
            Log.Write($"Lenovo GameZone: {_count} fan(s)");
        }
        catch (Exception e)
        {
            _dead = true;
            Status = "error: " + e.Message;
            Log.Write(e is ManagementException { ErrorCode: ManagementStatus.InvalidClass or ManagementStatus.InvalidNamespace }
                ? "Lenovo GameZone: not available on this PC" : "Lenovo GameZone: " + e.Message);
        }
    }

    /// <summary>Current speeds, re-read at most every 2 s; empty when unsupported.</summary>
    public List<(string Name, double Rpm)> Read()
    {
        if (_dead || DateTime.UtcNow < _next) return _last;
        _next = DateTime.UtcNow + Every;
        try
        {
            var fans = new List<(string, double)>();
            for (var i = 1; i <= _count; i++)
                if (Call($"GetFan{i}Speed") is { } rpm and >= 0 and < 20_000)
                    fans.Add((_count == 1 ? "Вентилятор" : i == 1 ? "Вентилятор CPU" : "Вентилятор GPU", rpm));
            if (_last.Count == 0 && fans.Count > 0) Log.Write("Lenovo GameZone fans: " + string.Join(", ", fans.Select(f => $"{f.Item1} {f.Item2}")));
            _last = fans;
            Status = $"{_count} fan(s): " + string.Join(", ", fans.Select(f => $"{f.Item2:0}"));
        }
        catch (Exception e)
        {
            _dead = true;
            _last = [];
            Status = "read failed: " + e.Message;
            Log.Write("Lenovo GameZone read failed, giving up: " + e.Message);
        }
        return _last;
    }

    int? Call(string method)
    {
        using var r = _gz!.InvokeMethod(method, null, null);
        return r?["Data"] is { } d ? Convert.ToInt32(d) : null;
    }
}
