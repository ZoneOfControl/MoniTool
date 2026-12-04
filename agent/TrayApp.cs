using Microsoft.Win32;

namespace MoniTool.Agent;

/// <summary>Tray icon + menu. The agent has no main window.</summary>
public sealed class TrayApp : ApplicationContext
{
    readonly Config _cfg;
    readonly Server _server;
    readonly NotifyIcon _icon;
    readonly ToolStripMenuItem _clientsItem, _autoItem;
    PairForm? _pairForm;
    readonly SynchronizationContext _ui;

    const string TaskName = "MoniTool Agent";
    const string RunKey = @"Software\Microsoft\Windows\CurrentVersion\Run";

    public TrayApp(Config cfg, Server server, Sampler sampler, bool showPairing)
    {
        _cfg = cfg;
        _server = server;
        _ui = SynchronizationContext.Current ?? new WindowsFormsSynchronizationContext();

        var menu = new ContextMenuStrip();
        menu.Items.Add(new ToolStripMenuItem($"MoniTool Agent {Program.Version}") { Enabled = false });
        menu.Items.Add("Підключити телефон…", null, (_, _) => ShowPairing());
        _clientsItem = new ToolStripMenuItem("Підключено: 0") { Enabled = false };
        menu.Items.Add(_clientsItem);
        menu.Items.Add(new ToolStripSeparator());
        if (!sampler.IsAdmin)
            menu.Items.Add("Перезапустити від адміністратора (температури)", null, (_, _) => Program.RestartElevated());
        _autoItem = new ToolStripMenuItem("Запускати разом з Windows") { Checked = IsAutostart(), CheckOnClick = true };
        _autoItem.CheckedChanged += (_, _) => SetAutostart(_autoItem.Checked, sampler.IsAdmin);
        menu.Items.Add(_autoItem);
        var control = new ToolStripMenuItem("Дозволити керування з телефона") { Checked = cfg.AllowControl, CheckOnClick = true };
        control.CheckedChanged += (_, _) => { _cfg.AllowControl = control.Checked; _cfg.Save(); };
        menu.Items.Add(control);
        menu.Items.Add("Відʼєднати всі телефони", null, (_, _) =>
        {
            if (MessageBox.Show("Усі телефони доведеться підключити заново з кодом. Продовжити?", "MoniTool",
                    MessageBoxButtons.YesNo) == DialogResult.Yes) _cfg.ForgetAll();
        });
        menu.Items.Add(new ToolStripSeparator());
        menu.Items.Add("Вийти", null, (_, _) => ExitThread());

        _icon = new NotifyIcon
        {
            Icon = LoadIcon(),
            Text = "MoniTool Agent",
            ContextMenuStrip = menu,
            Visible = true,
        };
        _icon.DoubleClick += (_, _) => ShowPairing();

        _server.ClientsChanged += () => _ui.Post(_ => UpdateClients(), null);
        _server.Paired += dev => _ui.Post(_ =>
        {
            _pairForm?.Close();
            _icon.ShowBalloonTip(3000, "MoniTool", $"Підключено: {dev}", ToolTipIcon.Info);
        }, null);

        if (!sampler.IsAdmin)
            _icon.ShowBalloonTip(5000, "MoniTool Agent працює",
                "Без прав адміністратора частина температур недоступна. Меню в треї → «Перезапустити від адміністратора».", ToolTipIcon.Info);
        if (showPairing) _ui.Post(_ => ShowPairing(), null);
    }

    static Icon LoadIcon()
    {
        using var s = typeof(TrayApp).Assembly.GetManifestResourceStream("MoniTool.Agent.icon.ico");
        return s != null ? new Icon(s) : SystemIcons.Application;
    }

    void UpdateClients()
    {
        var list = _server.ConnectedDevices;
        _clientsItem.Text = list.Count == 0 ? "Підключено: 0" : "Підключено: " + string.Join(", ", list);
        _icon.Text = ("MoniTool · телефонів: " + list.Count)[..Math.Min(63, ("MoniTool · телефонів: " + list.Count).Length)];
    }

    void ShowPairing()
    {
        if (_pairForm is { IsDisposed: false }) { _pairForm.Activate(); return; }
        _pairForm = new PairForm(_cfg);
        _pairForm.Show();
    }

    /* ---- autostart: Task Scheduler (elevated, no UAC prompt at logon) or HKCU Run ---- */

    static bool IsAutostart()
    {
        using var k = Registry.CurrentUser.OpenSubKey(RunKey);
        return k?.GetValue("MoniToolAgent") != null || Program.Run("schtasks", $"/Query /TN \"{TaskName}\"") == 0;
    }

    static void SetAutostart(bool on, bool admin)
    {
        using var k = Registry.CurrentUser.OpenSubKey(RunKey, true)!;
        k.DeleteValue("MoniToolAgent", false);
        Program.Run("schtasks", $"/Delete /TN \"{TaskName}\" /F");
        if (!on) return;
        if (admin)
            Program.Run("schtasks", $"/Create /TN \"{TaskName}\" /TR \"\\\"{Program.ExePath}\\\"\" /SC ONLOGON /RL HIGHEST /F");
        else
            k.SetValue("MoniToolAgent", $"\"{Program.ExePath}\"");
    }

    protected override void ExitThreadCore()
    {
        _icon.Visible = false;
        _icon.Dispose();
        base.ExitThreadCore();
    }
}

/// <summary>Shows the 6-digit pairing code and the PC's addresses.</summary>
public sealed class PairForm : Form
{
    public PairForm(Config cfg)
    {
        Text = "MoniTool — підключення телефону";
        StartPosition = FormStartPosition.CenterScreen;
        FormBorderStyle = FormBorderStyle.FixedDialog;
        MaximizeBox = MinimizeBox = false;
        ClientSize = new Size(440, 300);
        BackColor = Color.FromArgb(24, 18, 32);
        ForeColor = Color.White;
        Font = new Font("Segoe UI", 10f);
        TopMost = true;

        var steps = new Label
        {
            Text = "1. Відкрийте MoniTool на телефоні (та сама Wi-Fi мережа).\n2. Виберіть цей ПК у списку і введіть код:",
            AutoSize = false, Bounds = new Rectangle(24, 20, 400, 48), ForeColor = Color.FromArgb(200, 255, 255, 255),
        };
        var code = new Label
        {
            Text = cfg.PairCode[..3] + " " + cfg.PairCode[3..],
            Font = new Font("Segoe UI Light", 44f), ForeColor = Color.FromArgb(62, 230, 196),
            AutoSize = false, TextAlign = ContentAlignment.MiddleCenter, Bounds = new Rectangle(20, 74, 400, 90),
        };
        var ips = Program.LocalIps();
        var addr = new Label
        {
            Text = $"{cfg.Name}\n" + (ips.Count > 0 ? string.Join("  ·  ", ips) : "немає мережі") + $"   порт {cfg.Port}",
            AutoSize = false, TextAlign = ContentAlignment.MiddleCenter, Bounds = new Rectangle(20, 172, 400, 48),
            ForeColor = Color.FromArgb(160, 255, 255, 255),
        };
        var newCode = new Button
        {
            Text = "Новий код", Bounds = new Rectangle(24, 240, 120, 36), FlatStyle = FlatStyle.Flat, ForeColor = Color.White,
        };
        newCode.Click += (_, _) =>
        {
            cfg.PairCode = Config.NewCode();
            cfg.Save();
            code.Text = cfg.PairCode[..3] + " " + cfg.PairCode[3..];
        };
        var close = new Button
        {
            Text = "Закрити", Bounds = new Rectangle(296, 240, 120, 36), FlatStyle = FlatStyle.Flat, ForeColor = Color.White,
        };
        close.Click += (_, _) => Close();
        Controls.AddRange(new Control[] { steps, code, addr, newCode, close });
    }
}
