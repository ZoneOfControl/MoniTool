using System.Security.Cryptography;
using System.Text.Json;

namespace MoniTool.Agent;

public sealed class PairedDevice
{
    public string Token { get; set; } = "";
    public string Device { get; set; } = "";
    public DateTime Added { get; set; }
    public DateTime LastSeen { get; set; }
}

/// <summary>Persistent agent settings in %APPDATA%\MoniTool\config.json.</summary>
public sealed class Config
{
    public string Id { get; set; } = Guid.NewGuid().ToString("N");
    public string Name { get; set; } = Environment.MachineName;
    public int Port { get; set; } = 47800;
    public string PingTarget { get; set; } = "1.1.1.1";
    public string PairCode { get; set; } = NewCode();
    public bool FirewallRuleAdded { get; set; }
    /// <summary>Paired phones may control this PC (media, volume, mouse, keyboard, taskbar apps, power).</summary>
    public bool AllowControl { get; set; } = true;
    /// <summary>Check GitHub Releases for a newer agent and offer to install it.</summary>
    public bool CheckUpdates { get; set; } = true;
    /// <summary>First-run setup (admin rights, firewall, autostart) was offered once.</summary>
    public bool SetupDone { get; set; }
    public List<PairedDevice> Devices { get; set; } = new();

    static readonly string Dir = Path.Combine(UserDirs.Roaming, "MoniTool");
    static readonly string FilePath = Path.Combine(Dir, "config.json");
    static readonly JsonSerializerOptions Opts = new() { WriteIndented = true };
    readonly object _lock = new();

    public static Config Load()
    {
        try
        {
            if (File.Exists(FilePath))
                return JsonSerializer.Deserialize<Config>(File.ReadAllText(FilePath)) ?? new Config();
        }
        catch { /* corrupted file → start fresh */ }
        var c = new Config();
        c.Save();
        return c;
    }

    public void Save()
    {
        lock (_lock)
        {
            Directory.CreateDirectory(Dir);
            var tmp = FilePath + ".tmp";
            File.WriteAllText(tmp, JsonSerializer.Serialize(this, Opts));
            File.Move(tmp, FilePath, true);
        }
    }

    public static string NewCode() => RandomNumberGenerator.GetInt32(0, 1_000_000).ToString("D6");

    public PairedDevice? FindToken(string token)
    {
        lock (_lock)
            return Devices.FirstOrDefault(d => CryptographicOperations.FixedTimeEquals(
                System.Text.Encoding.UTF8.GetBytes(d.Token), System.Text.Encoding.UTF8.GetBytes(token)));
    }

    public PairedDevice AddDevice(string device)
    {
        var d = new PairedDevice
        {
            Token = Convert.ToHexString(RandomNumberGenerator.GetBytes(32)).ToLowerInvariant(),
            Device = string.IsNullOrWhiteSpace(device) ? "Телефон" : device[..Math.Min(device.Length, 60)],
            Added = DateTime.Now,
            LastSeen = DateTime.Now,
        };
        lock (_lock)
        {
            Devices.Add(d);
            PairCode = NewCode(); // one code = one phone
        }
        Save();
        return d;
    }

    public void ForgetAll()
    {
        lock (_lock) { Devices.Clear(); PairCode = NewCode(); }
        Save();
    }
}
