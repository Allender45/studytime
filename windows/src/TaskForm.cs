using System;
using System.Drawing;
using System.Windows.Forms;

namespace StudyTimeWin
{
    /// <summary>
    /// Окно задачи. Два режима:
    ///  - блокировка (blockMode): полноэкранное, поверх всех окон, без ответа не закрыть;
    ///  - тренировка: обычное окно из детской части.
    /// </summary>
    public class TaskForm : Form
    {
        private readonly string _disciplineId;
        private readonly bool _blockMode;
        private readonly MainForm _main;

        private Task _task;
        private Label _questionLabel;
        private Label _feedbackLabel;
        private Label _rewardLabel;
        private TextBox _answerBox;
        private Button _okBtn;
        private int _earnedThisSession;

        public TaskForm(MainForm main, string disciplineId, bool blockMode)
        {
            _main = main;
            _disciplineId = disciplineId;
            _blockMode = blockMode;

            if (blockMode)
            {
                FormBorderStyle = FormBorderStyle.None;
                WindowState = FormWindowState.Maximized;
                TopMost = true;
                BackColor = Color.FromArgb(21, 101, 192);
            }
            else
            {
                Text = "StudyTime — задачка";
                ClientSize = new Size(420, 260);
                StartPosition = FormStartPosition.CenterParent;
                FormBorderStyle = FormBorderStyle.FixedDialog;
                MaximizeBox = false;
            }

            var fg = blockMode ? Color.White : Color.Black;

            var title = new Label
            {
                Text = blockMode ? "Время вышло! Реши задачу, чтобы продолжить"
                                 : "Реши задачку",
                Font = new Font(Font.FontFamily, 14, FontStyle.Bold),
                ForeColor = fg, AutoSize = true, Left = 30, Top = blockMode ? 120 : 20
            };
            Controls.Add(title);

            _questionLabel = new Label
            {
                Font = new Font(Font.FontFamily, 28, FontStyle.Bold),
                ForeColor = fg, AutoSize = true,
                Left = 30, Top = blockMode ? 180 : 65
            };
            Controls.Add(_questionLabel);

            _answerBox = new TextBox
            {
                Font = new Font(Font.FontFamily, 20),
                Width = 150, Left = 30, Top = blockMode ? 250 : 115
            };
            _answerBox.KeyDown += (s, e) =>
            {
                if (e.KeyCode == Keys.Enter) { CheckAnswer(); e.SuppressKeyPress = true; }
            };
            Controls.Add(_answerBox);

            _okBtn = new Button
            {
                Text = "Ответить",
                Font = new Font(Font.FontFamily, 14),
                Width = 180, Height = 45,
                Left = 200, Top = blockMode ? 248 : 113
            };
            _okBtn.Click += (s, e) => CheckAnswer();
            Controls.Add(_okBtn);

            _feedbackLabel = new Label
            {
                Font = new Font(Font.FontFamily, 12, FontStyle.Bold),
                ForeColor = fg, AutoSize = true,
                Left = 30, Top = blockMode ? 320 : 170
            };
            Controls.Add(_feedbackLabel);

            _rewardLabel = new Label
            {
                Text = "",
                ForeColor = fg, AutoSize = true,
                Left = 30, Top = blockMode ? 355 : 200
            };
            Controls.Add(_rewardLabel);

            if (blockMode)
            {
                // Родительский выход: закрыть без ответа по PIN
                var parentLink = new Label
                {
                    Text = "Закрыть (для родителя)",
                    ForeColor = Color.WhiteSmoke,
                    Font = new Font(Font.FontFamily, 9, FontStyle.Underline),
                    AutoSize = true, Left = 30, Top = blockMode ? 400 : 230
                };
                parentLink.Click += (s, e) =>
                {
                    var pin = new PinForm();
                    if (pin.ShowDialog(this) == DialogResult.OK) Close();
                };
                Controls.Add(parentLink);
            }

            NewTask();
        }

        private void NewTask()
        {
            _task = _disciplineId != null
                ? TaskEngine.GenerateFor(_disciplineId)
                : TaskEngine.Generate();
            _questionLabel.Text = _task.Question;
            _answerBox.Text = "";
            _answerBox.Focus();
        }

        private void CheckAnswer()
        {
            int answer;
            if (!int.TryParse(_answerBox.Text.Trim(), out answer))
            {
                _feedbackLabel.Text = "Введи число";
                return;
            }

            if (answer == _task.Answer)
            {
                var res = TaskEngine.OnCorrect(_task);
                _earnedThisSession += res.GrantedSec;
                if (res.Capped)
                {
                    _feedbackLabel.Text = "✅ Верно! Дневной лимит заработка исчерпан.";
                }
                else
                {
                    _feedbackLabel.Text = "✅ Верно! +" + (res.GrantedSec / 60) + " мин" +
                        (res.StreakBonusSec > 0 ? " (включая бонус за серию)" : "");
                }
                _rewardLabel.Text = "За эту серию заработано: " +
                    TaskEngine.FormatTime(_earnedThisSession);
                _main.UpdateBalanceSafe();

                if (_blockMode)
                {
                    // В режиме блокировки правильный ответ — освобождение
                    Close();
                    return;
                }
            }
            else
            {
                TaskEngine.OnWrong(_task);
                _feedbackLabel.Text = "❌ Неверно. Попробуй ещё!";
                _main.UpdateBalanceSafe();
            }
            NewTask();
        }
    }
}
