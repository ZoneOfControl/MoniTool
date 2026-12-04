namespace MoniTool.Agent;

/// <summary>
/// The signed-in user's AppData folders. An elevated process can get a different profile than the user who
/// started it (Windows "Administrator protection", or approving UAC with another account), and then it would
/// lose the paired phones, the log, the taskbar pins and the update cache. So when the agent restarts itself
/// elevated or updated it passes the user's folders along: <c>--user-dirs "&lt;Roaming&gt;" "&lt;Local&gt;"</c>.
/// </summary>
public static class UserDirs
{
    public static string Roaming { get; private set; } = Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData);
    public static string Local { get; private set; } = Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);

    /// <summary>Call first thing in Main, before anything reads a path.</summary>
    public static void Init(string[] args)
    {
        var i = Array.IndexOf(args, "--user-dirs");
        if (i >= 0 && i + 2 < args.Length && Directory.Exists(args[i + 1]) && Directory.Exists(args[i + 2]))
        {
            Roaming = args[i + 1];
            Local = args[i + 2];
        }
    }

    /// <summary>Command-line arguments that hand these folders to a restarted agent.</summary>
    public static string Args => $"--user-dirs \"{Path.TrimEndingDirectorySeparator(Roaming)}\" \"{Path.TrimEndingDirectorySeparator(Local)}\"";
}
