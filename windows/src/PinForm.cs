using System;
using System.Drawing;
using System.Windows.Forms;

namespace StudyTimeWin
{
    /// <summary>
    /// Ввод родительского PIN. При первом запуске (PIN не задан) — создание.
    /// Тот же алгоритм хеширования, что на Android (studytime_salt_v1 + SHA-256).
    /// </summary>
    public class PinForm : Form
    {
        private TextBox _pin1;
        private TextBox _pin2;
        private Label _hint;
        private readonly bool _createMode;

        public PinForm()
        {
            _createMode = Config.PinHash == null || Config.PinHash.Length == 0;

            Text = _createMode ? "Создание PIN" : "Введите PIN";
            ClientSize = new Size(300, _createMode ? 180 : 120);
            StartPosition = FormStartPosition.CenterParent;
            FormBorderStyle = FormBorderStyle.FixedDialog;
            MaximizeBox = false; MinimizeBox = false;

            _hint = new Label
            {
                Text = _createMode
                    ? "Придумайте родительский PIN (4+ цифры)"
                    : "Родительский PIN:",
                AutoSize = true, Left = 20, Top = 15
            };
            Controls.Add(_hint);

            _pin1 = new TextBox
            {
                Left = 20, Top = 40, Width = 260,
                PasswordChar = '●'
            };
            Controls.Add(_pin1);

            if (_createMode)
            {
                _pin2 = new TextBox
                {
                    Left = 20, Top = 70, Width = 260,
                    PasswordChar = '●'
                };
                Controls.Add(_pin2);
                var hint2 = new Label
                {
                    Text = "Повторите PIN",
                    AutoSize = true, Left = 20, Top = 100, ForeColor = Color.Gray
                };
                Controls.Add(hint2);
            }

            var ok = new Button
            {
                Text = _createMode ? "Создать" : "Войти",
                Left = 20, Top = _createMode ? 130 : 70, Width = 260
            };
            ok.Click += OkClick;
            Controls.Add(ok);

            AcceptButton = ok;
        }

        private void OkClick(object sender, EventArgs e)
        {
            if (_createMode)
            {
                var p1 = _pin1.Text.Trim();
                if (p1.Length < 4)
                {
                    MessageBox.Show("PIN — минимум 4 символа", "Ошибка");
                    return;
                }
                if (p1 != _pin2.Text.Trim())
                {
                    MessageBox.Show("PIN-коды не совпадают", "Ошибка");
                    return;
                }
                Config.PinHash = Config.HashPin(p1);
                DialogResult = DialogResult.OK;
                Close();
                return;
            }

            if (Config.CheckPin(_pin1.Text.Trim()))
            {
                DialogResult = DialogResult.OK;
                Close();
            }
            else
            {
                MessageBox.Show("Неверный PIN", "Ошибка");
                _pin1.Text = "";
                _pin1.Focus();
            }
        }
    }
}
