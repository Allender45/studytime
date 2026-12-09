using System;
using System.Diagnostics;
using System.Drawing;
using System.Linq;
using System.Windows.Forms;
using Microsoft.Win32;

namespace StudyTimeWin
{
    /// <summary>
    /// РОДИТЕЛЬСКАЯ ЧАСТЬ (вход по PIN): слежение, правила заработка,
    /// дисциплины, синхронизация, статистика, журнал, блокируемые приложения.
    /// </summary>
    public class ParentForm : Form
    {
        private const string RunKey = @"Software\Microsoft\Windows\CurrentVersion\Run";
        private const string AppName = "StudyTime";

        private readonly MainForm _main;
        private Button _watchBtn;
        private Label _watchStatus;
        private CheckBox _autostartCb;
        private Label _syncStatus;
        private Timer _refresh;

        public ParentForm(MainForm main)
        {
            _main = main;
            Text = "Родительская панель";
            ClientSize = new Size(560, 700);
            StartPosition = FormStartPosition.CenterParent;

            var panel = new Panel
            {
                Dock = DockStyle.Fill,
                AutoScroll = true
            };
            Controls.Add(panel);
            int y = 10;

            // --- Слежение ---
            AddLabel(panel, ref y, "Слежение:", true);
            _watchStatus = AddLabel(panel, ref y, "");
            _watchBtn = new Button { Text = "", Width = 240 };
            _watchBtn.Click += (s, e) =>
            {
                if (Blocker.Watching) Blocker.Stop();
                else Blocker.Start(_main);
                RefreshWatchStatus();
            };
            AddControl(panel, ref y, _watchBtn);

            _autostartCb = new CheckBox { Text = "Запускать с Windows", AutoSize = true };
            _autostartCb.Checked = IsAutostartEnabled();
            _autostartCb.CheckedChanged += (s, e) => SetAutostart(_autostartCb.Checked);
            AddControl(panel, ref y, _autostartCb);

            var add5 = new Button { Text = "＋ Добавить 5 минут (тест)", Width = 240 };
            add5.Click += (s, e) =>
            {
                Config.BalanceSec = Config.BalanceSec + 300;
                _main.UpdateBalanceSafe();
            };
            AddControl(panel, ref y, add5);
            AddSpacer(ref y);

            // --- Правила заработка ---
            AddLabel(panel, ref y, "Правила заработка:", true);
            AddNumberRow(panel, ref y, "Минут за правильный ответ:", Config.RewardMin,
                v => Config.RewardMin = v);
            AddNumberRow(panel, ref y, "Дневной потолок заработка (мин):", Config.DailyCapMin,
                v => Config.DailyCapMin = v);
            AddSpacer(ref y);

            // --- Дисциплины ---
            AddLabel(panel, ref y, "Дисциплины:", true);
            foreach (var disc in TaskEngine.Disciplines)
            {
                var cb = new CheckBox
                {
                    Text = disc.Title,
                    AutoSize = true,
                    Checked = Config.DiscEnabled(disc.Id, true)
                };
                cb.CheckedChanged += (s, e) =>
                {
                    Config.SetDiscEnabled(disc.Id, cb.Checked);
                    _main.RefreshDisciplines();
                };
                AddControl(panel, ref y, cb);

                var lvl = new NumericUpDown
                {
                    Minimum = 1,
                    Maximum = disc.LevelTitles.Length,
                    Value = Config.DiscLevel(disc.Id)
                        .Clamp(1, disc.LevelTitles.Length),
                    Width = 60
                };
                var lvlLabel = new Label { AutoSize = true };
                Action updateLvlLabel = () =>
                    lvlLabel.Text = "Уровень: " + disc.LevelTitles[(int)lvl.Value - 1];
                lvl.ValueChanged += (s, e) =>
                {
                    Config.SetDiscLevel(disc.Id, (int)lvl.Value);
                    updateLvlLabel();
                };
                updateLvlLabel();
                var row = new FlowLayoutPanel { AutoSize = true, WrapContents = false };
                row.Controls.Add(lvl);
                row.Controls.Add(lvlLabel);
                AddControl(panel, ref y, row);
            }
            AddSpacer(ref y);

            // --- Синхронизация ---
            AddLabel(panel, ref y, "Синхронизация с сервером:", true);
            _syncStatus = AddLabel(panel, ref y, "", false, Color.DarkSlateGray);

            AddLabel(panel, ref y, "Адрес сервера:");
            var serverBox = new TextBox { Text = Config.ServerUrl, Width = 520 };
            serverBox.TextChanged += (s, e) => { };
            serverBox.Leave += (s, e) =>
            {
                if (serverBox.Text.Trim().Length > 0) Config.ServerUrl = serverBox.Text;
            };
            AddControl(panel, ref y, serverBox);

            AddLabel(panel, ref y, "Код привязки из веб-кабинета:");
            var codeBox = new TextBox { Width = 520 };
            AddControl(panel, ref y, codeBox);

            var pairBtn = new Button { Text = "Привязать устройство", Width = 240 };
            pairBtn.Click += (s, e) =>
            {
                Config.ServerUrl = serverBox.Text;
                var code = codeBox.Text.Trim();
                if (code.Length == 0) return;
                pairBtn.Enabled = false;
                pairBtn.Text = "Привязка…";
                SyncManager.Pair(code, (ok, msg) =>
                {
                    BeginInvoke(new Action(() =>
                    {
                        pairBtn.Enabled = true;
                        pairBtn.Text = "Привязать устройство";
                        if (ok) codeBox.Text = "";
                        MessageBox.Show(msg, ok ? "Готово" : "Ошибка");
                        RefreshSyncStatus();
                    }));
                });
            };
            AddControl(panel, ref y, pairBtn);

            var syncRow = new FlowLayoutPanel { AutoSize = true, WrapContents = false };
            var syncBtn = new Button { Text = "⟳ Синхронизировать", Width = 240 };
            syncBtn.Click += (s, e) =>
            {
                SyncManager.RequestSync(true);
                RefreshSyncStatus();
            };
            var unpairBtn = new Button { Text = "Отвязать", Width = 240 };
            unpairBtn.Click += (s, e) =>
            {
                Config.ClearPairing();
                RefreshSyncStatus();
            };
            syncRow.Controls.Add(syncBtn);
            syncRow.Controls.Add(unpairBtn);
            AddControl(panel, ref y, syncRow);
            AddSpacer(ref y);

            // --- Статистика ---
            AddLabel(panel, ref y, "Статистика:", true);
            var stats = AddLabel(panel, ref y, BuildStats());
            AddSpacer(ref y);

            // --- Журнал ---
            AddLabel(panel, ref y, "Журнал ответов (последние 30):", true);
            var journalBox = new TextBox
            {
                Multiline = true, ReadOnly = true, Width = 520, Height = 140,
                ScrollBars = ScrollBars.Vertical,
                Text = string.Join(Environment.NewLine,
                    Config.Journal().Take(30))
            };
            AddControl(panel, ref y, journalBox);
            AddSpacer(ref y);

            // --- Блокируемые приложения ---
            AddLabel(panel, ref y, "Блокируемые приложения (имя процесса):", true);
            AddLabel(panel, ref y, "Указано сейчас: " +
                (Config.BlockedApps.Count > 0
                    ? string.Join(", ", Config.BlockedApps)
                    : "—"), false, Color.Gray);

            var addRow = new FlowLayoutPanel { AutoSize = true, WrapContents = false };
            var procBox = new TextBox { Width = 300, Text = "" };
            var addProcBtn = new Button { Text = "Добавить", Width = 100 };
            addProcBtn.Click += (s, e) => AddBlocked(procBox);
            procBox.KeyDown += (s, e) =>
            {
                if (e.KeyCode == Keys.Enter) { AddBlocked(procBox); e.SuppressKeyPress = true; }
            };
            addRow.Controls.Add(procBox);
            addRow.Controls.Add(addProcBtn);
            AddControl(panel, ref y, addRow);

            // Запущенные процессы с окнами — кандидаты на блокировку
            AddLabel(panel, ref y, "Запущенные приложения:", false, Color.Gray);
            var procPanel = new FlowLayoutPanel
            {
                Width = 520, Height = 150,
                AutoScroll = true,
                FlowDirection = FlowDirection.TopDown,
                WrapContents = false
            };
            foreach (var name in RunningProcessNames())
            {
                var pcb = new CheckBox
                {
                    Text = name,
                    AutoSize = true,
                    Checked = Config.BlockedApps.Contains(name)
                };
                pcb.CheckedChanged += (s, e) =>
                {
                    var set = Config.BlockedApps;
                    if (pcb.Checked) set.Add(name);
                    else set.Remove(name);
                    Config.BlockedApps = set;
                };
                procPanel.Controls.Add(pcb);
            }
            AddControl(panel, ref y, procPanel);

            RefreshWatchStatus();
            RefreshSyncStatus();

            // Периодическое обновление статусов
            _refresh = new Timer { Interval = 1000 };
            _refresh.Tick += (s, e) => { RefreshWatchStatus(); RefreshSyncStatus(); };
            _refresh.Start();
            FormClosed += (s, e) => _refresh.Stop();
        }

        private void AddBlocked(TextBox box)
        {
            var name = box.Text.Trim().ToLowerInvariant();
            if (name.Length == 0) return;
            if (name.EndsWith(".exe")) name = name.Substring(0, name.Length - 4);
            var set = Config.BlockedApps;
            set.Add(name);
            Config.BlockedApps = set;
            box.Text = "";
            MessageBox.Show("Добавлено: " + name, "Список обновлён");
        }

        private string[] RunningProcessNames()
        {
            try
            {
                return Process.GetProcesses()
                    .Where(p =>
                    {
                        try { return p.MainWindowHandle != IntPtr.Zero; }
                        catch { return false; }
                    })
                    .Select(p => p.ProcessName.ToLowerInvariant())
                    .Where(n => n != Process.GetCurrentProcess().ProcessName.ToLowerInvariant())
                    .Distinct().OrderBy(n => n).ToArray();
            }
            catch { return new string[0]; }
        }

        private void RefreshWatchStatus()
        {
            _watchStatus.Text = Blocker.Watching
                ? "✅ Слежение включено (баланс: " + TaskEngine.FormatTime(Config.BalanceSec) + ")"
                : "⛔ Слежение выключено";
            _watchBtn.Text = Blocker.Watching ? "⏹ Остановить слежение" : "▶ Запустить слежение";
        }

        private void RefreshSyncStatus()
        {
            if (!SyncManager.IsPaired)
            {
                _syncStatus.Text = "⚠️ Не привязано. Создайте код привязки в веб-кабинете.";
                return;
            }
            var last = Config.LastSyncAt > 0
                ? DateTimeOffset.FromUnixTimeMilliseconds(Config.LastSyncAt).LocalDateTime
                    .ToString("dd.MM HH:mm:ss")
                : "ещё не было";
            var text = "✅ Привязано (ребёнок: " + Config.ChildId.Substring(0,
                Math.Min(8, Config.ChildId.Length)) + "…)\nПоследняя синхронизация: " + last;
            if (Config.LastSyncError.Length > 0) text += "\n⚠️ " + Config.LastSyncError;
            _syncStatus.Text = text;
        }

        private string BuildStats()
        {
            TaskEngine.RolloverDayIfNeeded();
            var total = Config.TotalCorrect + Config.TotalWrong;
            var accuracy = total > 0
                ? (Config.TotalCorrect * 100 / total).ToString() + "%" : "—";
            return "Сегодня заработано: " + (Config.EarnedTodaySec / 60) +
                " мин, потрачено: " + (Config.SpentTodaySec / 60) + " мин\n" +
                "Всего заработано: " + (Config.TotalEarnedSec / 60) +
                " мин, потрачено: " + (Config.TotalSpentSec / 60) + " мин\n" +
                "Ответов: " + total + " (✅ " + Config.TotalCorrect + " / ❌ " +
                Config.TotalWrong + "), точность: " + accuracy + "\n" +
                "Текущая серия: " + Config.Streak;
        }

        // --- Автозапуск ---

        private bool IsAutostartEnabled()
        {
            using (var key = Registry.CurrentUser.OpenSubKey(RunKey, false))
                return key != null && key.GetValue(AppName) != null;
        }

        private void SetAutostart(bool enabled)
        {
            using (var key = Registry.CurrentUser.OpenSubKey(RunKey, true))
            {
                if (key == null) return;
                if (enabled)
                    key.SetValue(AppName, Application.ExecutablePath);
                else
                    key.DeleteValue(AppName, false);
            }
            Config.Autostart = enabled;
        }

        // --- Утилиты разметки ---

        private void AddSpacer(ref int y) { y += 10; }

        private Label AddLabel(Panel panel, ref int y, string text,
            bool bold = false, Color? color = null)
        {
            var label = new Label
            {
                Text = text,
                AutoSize = true,
                Left = 10, Top = y,
                ForeColor = color ?? Color.Black
            };
            if (bold) label.Font = new Font(label.Font, FontStyle.Bold);
            panel.Controls.Add(label);
            y += label.Height + 6;
            return label;
        }

        private void AddControl(Panel panel, ref int y, Control c)
        {
            c.Left = 10; c.Top = y;
            panel.Controls.Add(c);
            y += c.Height + 8;
        }

        private void AddNumberRow(Panel panel, ref int y, string title, int initial,
            Action<int> onChange)
        {
            var row = new FlowLayoutPanel { AutoSize = true, WrapContents = false };
            var label = new Label { Text = title, AutoSize = true, TextAlign = ContentAlignment.MiddleLeft };
            var num = new NumericUpDown
            {
                Minimum = 1, Maximum = 600, Value = initial, Width = 70
            };
            num.ValueChanged += (s, e) => onChange((int)num.Value);
            row.Controls.Add(label);
            row.Controls.Add(num);
            AddControl(panel, ref y, row);
        }
    }

    /// <summary>Мелкие расширения.</summary>
    public static class UiExtensions
    {
        public static int Clamp(this int value, int min, int max)
        {
            return Math.Max(min, Math.Min(max, value));
        }
    }
}
