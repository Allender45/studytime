using System;
using System.Drawing;
using System.Linq;
using System.Windows.Forms;

namespace StudyTimeWin
{
    /// <summary>
    /// ДЕТСКАЯ ЧАСТЬ: баланс времени, серия, выбор дисциплины и тренировка.
    /// В родительскую часть — через PIN (кнопка «Родителям»).
    /// При закрытии окна приложение прячется в трей и продолжает слежение.
    /// </summary>
    public class MainForm : Form
    {
        private Label _balanceLabel;
        private Label _streakLabel;
        private Label _statusLabel;
        private ComboBox _discCombo;
        private Button _trainBtn;
        private Button _parentBtn;
        private NotifyIcon _tray;

        public MainForm()
        {
            Text = "StudyTime";
            StartPosition = FormStartPosition.CenterScreen;
            ClientSize = new Size(420, 300);
            FormBorderStyle = FormBorderStyle.FixedSingle;
            MaximizeBox = false;

            var title = new Label
            {
                Text = "StudyTime — учись и играй",
                Font = new Font(Font.FontFamily, 14, FontStyle.Bold),
                AutoSize = true, Left = 20, Top = 16
            };
            Controls.Add(title);

            _balanceLabel = new Label
            {
                Font = new Font(Font.FontFamily, 22, FontStyle.Bold),
                ForeColor = Color.DarkGreen,
                AutoSize = true, Left = 20, Top = 55
            };
            Controls.Add(_balanceLabel);

            _streakLabel = new Label { AutoSize = true, Left = 20, Top = 105 };
            Controls.Add(_streakLabel);

            _statusLabel = new Label
            {
                AutoSize = true, Left = 20, Top = 130, ForeColor = Color.Gray,
                Font = new Font(Font.FontFamily, 8)
            };
            Controls.Add(_statusLabel);

            var discLabel = new Label { Text = "Дисциплина:", AutoSize = true, Left = 20, Top = 165 };
            Controls.Add(discLabel);

            _discCombo = new ComboBox
            {
                Left = 100, Top = 162, Width = 250,
                DropDownStyle = ComboBoxStyle.DropDownList
            };
            _discCombo.SelectedIndexChanged += (s, e) =>
            {
                var d = SelectedDiscipline();
                if (d != null) Config.ChildDiscipline = d.Id;
            };
            Controls.Add(_discCombo);

            _trainBtn = new Button
            {
                Text = "🎯 Решать задачки",
                Left = 20, Top = 200, Width = 330, Height = 36
            };
            _trainBtn.Click += (s, e) =>
            {
                var d = SelectedDiscipline() ?? TaskEngine.Disciplines[0];
                new TaskForm(this, d.Id, false).ShowDialog(this);
            };
            Controls.Add(_trainBtn);

            _parentBtn = new Button
            {
                Text = "Родителям",
                Left = 20, Top = 245, Width = 330
            };
            _parentBtn.Click += (s, e) =>
            {
                var pin = new PinForm();
                if (pin.ShowDialog(this) == DialogResult.OK)
                    new ParentForm(this).ShowDialog(this);
            };
            Controls.Add(_parentBtn);

            // Трей
            _tray = new NotifyIcon
            {
                Icon = SystemIcons.Application,
                Text = "StudyTime",
                Visible = true,
                ContextMenu = new ContextMenu(new[]
                {
                    new MenuItem("Открыть", (s, e) => RestoreFromTray()),
                    new MenuItem("Выход", (s, e) => RealExit())
                })
            };
            _tray.DoubleClick += (s, e) => RestoreFromTray();

            RefreshDisciplines();
            UpdateBalanceSafe();
        }

        private IDiscipline SelectedDiscipline()
        {
            if (_discCombo.SelectedIndex < 0) return null;
            return TaskEngine.EnabledDisciplines().ElementAtOrDefault(_discCombo.SelectedIndex);
        }

        public void RefreshDisciplines()
        {
            var enabled = TaskEngine.EnabledDisciplines();
            _discCombo.Items.Clear();
            foreach (var d in enabled) _discCombo.Items.Add(d.Title);
            var saved = Config.ChildDiscipline;
            var idx = enabled.FindIndex(d => d.Id == saved);
            _discCombo.SelectedIndex = idx >= 0 ? idx : (enabled.Count > 0 ? 0 : -1);
            _trainBtn.Enabled = enabled.Count > 0;
        }

        /// <summary>Обновить баланс/статус (вызывается из фоновых потоков тоже).</summary>
        public void UpdateBalanceSafe()
        {
            if (InvokeRequired)
            {
                BeginInvoke(new Action(UpdateBalanceSafe));
                return;
            }
            TaskEngine.RolloverDayIfNeeded();
            _balanceLabel.Text = "⏱ " + TaskEngine.FormatTime(Config.BalanceSec);
            _streakLabel.Text = "🔥 Серия: " + Config.Streak +
                "   Сегодня заработано: " + TaskEngine.FormatTime(Config.EarnedTodaySec);
            _statusLabel.Text =
                (Blocker.Watching ? "Слежение: вкл" : "Слежение: выкл") +
                "   " + (SyncManager.IsPaired ? "Связь с сервером: привязана" : "Сервер: не привязан");
        }

        /// <summary>Показать окно блокировки с задачей (вызывается Blocker'ом).</summary>
        public void ShowBlockTask()
        {
            new TaskForm(this, null, true).ShowDialog(this);
            UpdateBalanceSafe();
        }

        protected override void OnFormClosing(FormClosingEventArgs e)
        {
            // Закрытие окна — не выход, а свернуть в трей (слежение продолжается)
            if (e.CloseReason == CloseReason.UserClosing)
            {
                e.Cancel = true;
                Hide();
                _tray.ShowBalloonTip(3000, "StudyTime",
                    "Приложение работает в трее", ToolTipIcon.Info);
                return;
            }
            _tray.Visible = false;
            base.OnFormClosing(e);
        }

        private void RestoreFromTray()
        {
            Show();
            WindowState = FormWindowState.Normal;
            Activate();
            UpdateBalanceSafe();
        }

        private void RealExit()
        {
            _tray.Visible = false;
            Application.Exit();
        }
    }
}
