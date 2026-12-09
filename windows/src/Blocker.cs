using System;
using System.Diagnostics;
using System.Runtime.InteropServices;
using System.Threading;

namespace StudyTimeWin
{
    /// <summary>
    /// Слежение за активным окном. Раз в секунду проверяет процесс на переднем плане.
    /// Если он в списке блокируемых:
    ///  - баланс > 0 → списываем секунды;
    ///  - баланс = 0 → закрываем приложение и показываем окно с задачей.
    /// </summary>
    public static class Blocker
    {
        private static Timer _timer;
        private static int _tickCount;
        private static bool _enforcing;
        private static MainForm _main;

        public static bool Watching { get; private set; }

        /// <summary>Имя нашего процесса — исключаем из блокировки.</summary>
        private static readonly string SelfProc =
            Process.GetCurrentProcess().ProcessName.ToLowerInvariant();

        [DllImport("user32.dll")] private static extern IntPtr GetForegroundWindow();
        [DllImport("user32.dll")] private static extern uint GetWindowThreadProcessId(
            IntPtr hWnd, out uint processId);

        public static void Start(MainForm main)
        {
            _main = main;
            if (_timer == null)
                _timer = new Timer(Tick, null, 1000, 1000);
            Watching = true;
            Config.ServiceEnabled = true;
            SyncManager.RequestSync(true);
        }

        public static void Stop()
        {
            if (_timer != null) _timer.Dispose();
            _timer = null;
            Watching = false;
            Config.ServiceEnabled = false;
        }

        public static string ForegroundProcessName()
        {
            try
            {
                var hwnd = GetForegroundWindow();
                if (hwnd == IntPtr.Zero) return null;
                uint pid;
                GetWindowThreadProcessId(hwnd, out pid);
                if (pid == 0) return null;
                using (var p = Process.GetProcessById((int)pid))
                    return p.ProcessName;
            }
            catch { return null; }
        }

        private static void Tick(object state)
        {
            _tickCount++;
            if (_tickCount % 300 == 0) SyncManager.RequestSync(false);
            if (_enforcing) return;

            var blocked = Config.BlockedApps;
            if (blocked.Count == 0) return;

            var proc = ForegroundProcessName();
            if (proc == null) return;
            proc = proc.ToLowerInvariant();
            if (proc == SelfProc || !blocked.Contains(proc)) return;

            if (Config.BalanceSec > 0)
            {
                Config.BalanceSec = Config.BalanceSec - 1;
                TaskEngine.RolloverDayIfNeeded();
                Config.SpentTodaySec = Config.SpentTodaySec + 1;
                Config.TotalSpentSec = Config.TotalSpentSec + 1;
                _main.UpdateBalanceSafe();
                if (Config.BalanceSec <= 0) Enforce(proc);
            }
            else
            {
                Enforce(proc);
            }
        }

        /// <summary>Баланс ноль: закрыть приложение и показать задачу.</summary>
        private static void Enforce(string procName)
        {
            _enforcing = true;
            try
            {
                // Сначала мягко — шлём «закрыть окно»...
                foreach (var p in Process.GetProcessesByName(procName))
                {
                    try { p.CloseMainWindow(); } catch { }
                }
                Thread.Sleep(2000);
                // ...не закрылось — завершаем принудительно
                foreach (var p in Process.GetProcessesByName(procName))
                {
                    try { p.Kill(); } catch { }
                }
            }
            catch { }

            try
            {
                _main.BeginInvoke(new Action(() =>
                {
                    _main.ShowBlockTask();
                    _enforcing = false;
                }));
            }
            catch { _enforcing = false; }
        }
    }
}
