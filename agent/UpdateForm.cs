namespace MoniTool.Agent;

/// <summary>«Доступна нова версія»: release notes, then download progress, then the agent restarts updated.</summary>
public sealed class UpdateForm : Form
{
    readonly Updater.Release _r;
    readonly bool _quiet;
    readonly Button _go, _later;
    readonly ProgressBar _bar;
    readonly Label _status;
    CancellationTokenSource? _cts;

    static readonly Color Accent = Color.FromArgb(62, 230, 196), Dim = Color.FromArgb(170, 255, 255, 255);

    public UpdateForm(Updater.Release r, bool quiet)
    {
        _r = r;
        _quiet = quiet;
        Text = "MoniTool — оновлення";
        StartPosition = FormStartPosition.CenterScreen;
        FormBorderStyle = FormBorderStyle.FixedDialog;
        MaximizeBox = MinimizeBox = false;
        ShowInTaskbar = true;
        ClientSize = new Size(460, 340);
        BackColor = Color.FromArgb(24, 18, 32);
        ForeColor = Color.White;
        Font = new Font("Segoe UI", 10f);

        var title = new Label
        {
            Text = "Доступна нова версія", Font = new Font("Segoe UI Semibold", 15f),
            AutoSize = false, Bounds = new Rectangle(24, 18, 412, 32),
        };
        var ver = new Label
        {
            Text = $"{Program.Version}  →  {r.Version}", ForeColor = Accent, Font = new Font("Segoe UI", 12f),
            AutoSize = false, Bounds = new Rectangle(24, 52, 412, 26),
        };
        var notes = new TextBox
        {
            Multiline = true, ReadOnly = true, ScrollBars = ScrollBars.Vertical, BorderStyle = BorderStyle.None,
            BackColor = Color.FromArgb(34, 27, 44), ForeColor = Dim, Bounds = new Rectangle(24, 88, 412, 140),
            Text = string.Join("\r\n", r.Notes.Split('\n').Select(l => l.TrimEnd('\r')).Where(l => !l.StartsWith("Co-Authored-By"))).Trim(),
        };
        if (notes.Text.Length == 0) notes.Text = "Нова версія MoniTool Agent.";
        _bar = new ProgressBar { Bounds = new Rectangle(24, 240, 412, 8), Visible = false, Maximum = 1000 };
        _status = new Label
        {
            Text = $"{r.Size / 1_048_576} МБ з GitHub. Агент перезапуститься, телефони підключаться самі.",
            ForeColor = Dim, Font = new Font("Segoe UI", 9f), AutoSize = false, Bounds = new Rectangle(24, 254, 412, 36),
        };
        _go = new Button
        {
            Text = "Оновити", Bounds = new Rectangle(236, 292, 200, 36), FlatStyle = FlatStyle.Flat,
            BackColor = Accent, ForeColor = Color.Black, Font = new Font("Segoe UI Semibold", 10.5f),
        };
        _go.FlatAppearance.BorderSize = 0;
        _later = new Button
        {
            Text = "Пізніше", Bounds = new Rectangle(24, 292, 140, 36), FlatStyle = FlatStyle.Flat,
            BackColor = Color.FromArgb(44, 36, 56), ForeColor = Color.White,
        };
        _later.FlatAppearance.BorderSize = 0;
        _go.Click += async (_, _) => await Go();
        _later.Click += (_, _) => Close();
        Controls.AddRange([title, ver, notes, _bar, _status, _go, _later]);
        AcceptButton = _go;
        CancelButton = _later;
    }

    /// <summary>Found by the background check: appear without stealing focus from a game or the user's typing.</summary>
    protected override bool ShowWithoutActivation => _quiet;

    async Task Go()
    {
        _go.Enabled = false;
        _go.Text = "Завантаження…";
        _later.Text = "Скасувати";
        _bar.Visible = true;
        _cts = new CancellationTokenSource();
        try
        {
            var file = await Updater.DownloadAsync(_r, new Progress<double>(p =>
            {
                _bar.Value = (int)(p * 1000);
                _status.Text = $"Завантажено {(int)(p * 100)}% з {_r.Size / 1_048_576} МБ";
            }), _cts.Token);
            _status.Text = "Встановлюю, агент перезапуститься…";
            Updater.Apply(file);
        }
        catch (OperationCanceledException) { }
        catch (Exception e)
        {
            Log.Write("update download: " + e);
            _status.Text = "Не вдалося: " + e.Message;
            _status.ForeColor = Color.FromArgb(255, 107, 91);
            _go.Text = "Ще раз";
            _go.Enabled = true;
            _later.Text = "Пізніше";
            _bar.Visible = false;
        }
    }

    protected override void OnFormClosing(FormClosingEventArgs e)
    {
        _cts?.Cancel();
        base.OnFormClosing(e);
    }
}
