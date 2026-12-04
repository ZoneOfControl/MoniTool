using System.Diagnostics;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Security.Principal;

namespace MoniTool.Agent;

public static class Program
{
    /// <summary>From &lt;Version&gt; in the .csproj, the only place to bump it.</summary>
    public static readonly string Version = typeof(Program).Assembly.GetName().Version!.ToString(3);

    [STAThread]
    static void Main(string[] args)
    {
        UserDirs.Init(args);
        if (Updater.HandleApply(args)) return; // this process is a downloaded update installing itself

        using var mutex = new Mutex(true, @"Global\MoniToolAgent", out var first);
        if (!first)
        {
            if (!args.Contains("--elevated-restart") && !args.Contains("--updated"))
            {
                MessageBox.Show("MoniTool Agent вже працює (значок у треї біля годинника).", "MoniTool");
                return;
            }
            // elevated restart or update: wait for the old instance to exit
            try { if (!mutex.WaitOne(TimeSpan.FromSeconds(10))) return; }
            catch (AbandonedMutexException) { /* old instance exited: we own it now */ }
        }

        ApplicationConfiguration.Initialize();
        var cfg = Config.Load();
        // First run on a new PC: the exe moves out of Downloads into its own folder, then one UAC prompt so
        // temperatures and fans work, the firewall opens without asking and the agent starts with Windows
        // (elevated, via Task Scheduler). Saying "No" keeps it running without admin rights.
        if (!cfg.SetupDone && cfg.Devices.Count == 0)
        {
            if (!IsAdmin() && !args.Contains("--elevated-restart"))
            {
                var exe = Install();
                if (StartElevated(exe) || (exe != ExePath && StartPlain(exe)))
                {
                    mutex.ReleaseMutex();
                    return;
                }
            }
            cfg.SetupDone = true;
            cfg.Save();
            TrayApp.SetAutostart(true, IsAdmin());
        }
        if (IsAdmin()) EnsureFirewall(cfg);

        using var sampler = new Sampler(cfg);
        using var deck = new Deck(cfg);
        using var updater = new Updater(cfg);
        var server = new Server(cfg, sampler, deck);
        try { server.StartAsync().GetAwaiter().GetResult(); }
        catch (Exception e)
        {
            Log.Write("server start: " + e);
            MessageBox.Show($"Не вдалося відкрити порт {cfg.Port}: {e.Message}", "MoniTool Agent", MessageBoxButtons.OK, MessageBoxIcon.Error);
            return;
        }

        using var tray = new TrayApp(cfg, server, sampler, updater, showPairing: args.Contains("--pair") || cfg.Devices.Count == 0,
            justUpdated: args.Contains("--updated"));
        Application.Run(tray);
        server.DisposeAsync().AsTask().Wait(2000);
    }

    public static bool IsAdmin()
    {
        using var id = WindowsIdentity.GetCurrent();
        return new WindowsPrincipal(id).IsInRole(WindowsBuiltInRole.Administrator);
    }

    public static string ExePath => Environment.ProcessPath!;

    /// <summary>Local IPv4 addresses of active, non-virtual adapters (Wi-Fi/Ethernet first).</summary>
    public static List<string> LocalIps() => NetworkInterface.GetAllNetworkInterfaces()
        .Where(n => n.OperationalStatus == OperationalStatus.Up
                    && n.NetworkInterfaceType is not (NetworkInterfaceType.Loopback or NetworkInterfaceType.Tunnel)
                    && !n.Description.Contains("Virtual", StringComparison.OrdinalIgnoreCase)
                    && n.GetIPProperties().GatewayAddresses.Any(g => !g.Address.Equals(IPAddress.Any)))
        .SelectMany(n => n.GetIPProperties().UnicastAddresses)
        .Where(a => a.Address.AddressFamily == AddressFamily.InterNetwork)
        .Select(a => a.Address.ToString())
        .ToList();

    public static void RestartElevated()
    {
        if (StartElevated()) Application.Exit();
    }

    /// <summary>Starts an elevated copy of the agent; false when the user pressed "No" on UAC.</summary>
    static bool StartElevated(string? exe = null)
    {
        try
        {
            Process.Start(new ProcessStartInfo(exe ?? ExePath, "--elevated-restart " + UserDirs.Args) { UseShellExecute = true, Verb = "runas" });
            return true;
        }
        catch { return false; }
    }

    static bool StartPlain(string exe)
    {
        try { Process.Start(new ProcessStartInfo(exe, "--elevated-restart " + UserDirs.Args) { UseShellExecute = false }); return true; }
        catch { return false; }
    }

    /// <summary>
    /// Copies the agent to %LOCALAPPDATA%\Programs\MoniTool (where autostart and updates expect it to stay)
    /// and returns that path; the current path when it already runs from there or the copy fails.
    /// </summary>
    static string Install()
    {
        try
        {
            var dir = Path.Combine(UserDirs.Local, "Programs", "MoniTool");
            var target = Path.Combine(dir, "MoniToolAgent.exe");
            if (string.Equals(Path.GetFullPath(ExePath), Path.GetFullPath(target), StringComparison.OrdinalIgnoreCase)) return ExePath;
            Directory.CreateDirectory(dir);
            File.Copy(ExePath, target, true);
            Log.Write("installed to " + target);
            return target;
        }
        catch (Exception e)
        {
            Log.Write("install: " + e.Message);
            return ExePath;
        }
    }

    /// <summary>Allows inbound TCP/UDP for this exe on private networks (needs admin, done once).</summary>
    static void EnsureFirewall(Config cfg)
    {
        if (cfg.FirewallRuleAdded) return;
        foreach (var proto in new[] { "TCP", "UDP" })
        {
            Run("netsh", $"advfirewall firewall delete rule name=\"MoniTool Agent {proto}\"");
            Run("netsh", $"advfirewall firewall add rule name=\"MoniTool Agent {proto}\" dir=in action=allow " +
                         $"program=\"{ExePath}\" protocol={proto} profile=private,domain");
        }
        cfg.FirewallRuleAdded = true;
        cfg.Save();
    }

    public static int Run(string exe, string args)
    {
        try
        {
            using var p = Process.Start(new ProcessStartInfo(exe, args) { CreateNoWindow = true, UseShellExecute = false })!;
            p.WaitForExit(10_000);
            return p.ExitCode;
        }
        catch { return -1; }
    }
}
