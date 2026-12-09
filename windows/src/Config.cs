using System;
using System.IO;
using System.Linq;
using System.Collections.Generic;
using System.Security.Cryptography;
using System.Text;
using System.Web.Script.Serialization;

namespace StudyTimeWin
{
    /// <summary>
    /// Хранилище настроек, баланса, статистики и данных синхронизации.
    /// Файл: %AppData%\StudyTime\config.json (словарь ключ-значение).
    /// </summary>
    public static class Config
    {
        private static readonly string DirPath = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "StudyTime");
        private static readonly string FilePath = Path.Combine(DirPath, "config.json");

        private static Dictionary<string, string> _data = null;
        private static readonly object LockObj = new object();
        private static readonly JavaScriptSerializer Js = new JavaScriptSerializer();

        private static Dictionary<string, string> Data
        {
            get
            {
                if (_data == null)
                {
                    lock (LockObj)
                    {
                        if (_data == null)
                        {
                            try
                            {
                                if (File.Exists(FilePath))
                                    _data = Js.Deserialize<Dictionary<string, string>>(File.ReadAllText(FilePath));
                            }
                            catch { }
                            if (_data == null) _data = new Dictionary<string, string>();
                        }
                    }
                }
                return _data;
            }
        }

        private static string Get(string key, string def = "")
        {
            string v;
            return Data.TryGetValue(key, out v) ? v : def;
        }

        private static void Set(string key, string value)
        {
            lock (LockObj)
            {
                Data[key] = value;
                Save();
            }
        }

        private static void Save()
        {
            try
            {
                Directory.CreateDirectory(DirPath);
                File.WriteAllText(FilePath, Js.Serialize(Data));
            }
            catch { }
        }

        private static int GetInt(string key, int def = 0)
        {
            int v;
            return int.TryParse(Get(key), out v) ? v : def;
        }

        // --- Баланс и правила ---

        public static int BalanceSec
        {
            get { return GetInt("balance_sec"); }
            set { Set("balance_sec", Math.Max(0, value).ToString()); }
        }

        public static HashSet<string> BlockedApps
        {
            get
            {
                return new HashSet<string>(
                    Get("blocked").Split(new[] { '\n' }, StringSplitOptions.RemoveEmptyEntries)
                        .Select(s => s.Trim().ToLowerInvariant()));
            }
            set { Set("blocked", string.Join("\n", value)); }
        }

        public static bool ServiceEnabled
        {
            get { return Get("service_enabled") == "1"; }
            set { Set("service_enabled", value ? "1" : "0"); }
        }

        public static bool Autostart
        {
            get { return Get("autostart") == "1"; }
            set { Set("autostart", value ? "1" : "0"); }
        }

        public static int RewardMin
        {
            get { return Math.Max(1, GetInt("reward_min", 2)); }
            set { Set("reward_min", Math.Max(1, Math.Min(60, value)).ToString()); }
        }

        public static int DailyCapMin
        {
            get { return Math.Max(5, GetInt("daily_cap_min", 60)); }
            set { Set("daily_cap_min", Math.Max(5, Math.Min(600, value)).ToString()); }
        }

        public static int Streak
        {
            get { return GetInt("streak"); }
            set { Set("streak", value.ToString()); }
        }

        public static string DayMarker
        {
            get { return Get("day_marker"); }
            set { Set("day_marker", value); }
        }

        public static int EarnedTodaySec
        {
            get { return GetInt("earned_today_sec"); }
            set { Set("earned_today_sec", value.ToString()); }
        }

        public static int SpentTodaySec
        {
            get { return GetInt("spent_today_sec"); }
            set { Set("spent_today_sec", value.ToString()); }
        }

        public static int TotalCorrect
        {
            get { return GetInt("total_correct"); }
            set { Set("total_correct", value.ToString()); }
        }

        public static int TotalWrong
        {
            get { return GetInt("total_wrong"); }
            set { Set("total_wrong", value.ToString()); }
        }

        public static int TotalEarnedSec
        {
            get { return GetInt("total_earned_sec"); }
            set { Set("total_earned_sec", value.ToString()); }
        }

        public static int TotalSpentSec
        {
            get { return GetInt("total_spent_sec"); }
            set { Set("total_spent_sec", value.ToString()); }
        }

        public static string ChildDiscipline
        {
            get { return Get("child_discipline"); }
            set { Set("child_discipline", value); }
        }

        // --- Дисциплины ---

        public static bool DiscEnabled(string id, bool def = false)
        {
            var v = Get("disc_" + id + "_enabled");
            return v == "" ? def : v == "1";
        }

        public static void SetDiscEnabled(string id, bool enabled)
        {
            Set("disc_" + id + "_enabled", enabled ? "1" : "0");
        }

        public static int DiscLevel(string id, int def = 1)
        {
            return GetInt("disc_" + id + "_level", def);
        }

        public static void SetDiscLevel(string id, int level)
        {
            Set("disc_" + id + "_level", level.ToString());
        }

        // --- Журнал (TSV-строки, новые сверху) ---

        public static void AppendJournal(string line)
        {
            var lines = (new List<string> { line })
                .Concat(Get("journal").Split('\n').Where(l => !string.IsNullOrWhiteSpace(l)))
                .Take(300);
            Set("journal", string.Join("\n", lines));
        }

        public static List<string> Journal()
        {
            return Get("journal").Split('\n').Where(l => !string.IsNullOrWhiteSpace(l)).ToList();
        }

        // --- Родительский PIN (тот же алгоритм, что на Android) ---

        public static string PinHash
        {
            get { return Get("pin_hash", null); }
            set { Set("pin_hash", value ?? ""); }
        }

        public static string HashPin(string pin)
        {
            using (var sha = SHA256.Create())
            {
                var bytes = sha.ComputeHash(Encoding.UTF8.GetBytes("studytime_salt_v1:" + pin));
                return string.Concat(bytes.Select(b => b.ToString("x2")));
            }
        }

        public static bool CheckPin(string pin)
        {
            var h = PinHash;
            return h != null && h == HashPin(pin);
        }

        // --- Синхронизация ---

        public const string DefaultServerUrl = "https://109.195.134.181.sslip.io";

        public static string ServerUrl
        {
            get { return Get("server_url", DefaultServerUrl); }
            set { Set("server_url", (value ?? "").Trim().TrimEnd('/')); }
        }

        public static string DeviceToken
        {
            get { return Get("device_token"); }
            set { Set("device_token", value ?? ""); }
        }

        public static string ChildId
        {
            get { return Get("child_id"); }
            set { Set("child_id", value ?? ""); }
        }

        public static string SettingsAppliedAt
        {
            get { return Get("settings_applied_at"); }
            set { Set("settings_applied_at", value ?? ""); }
        }

        public static HashSet<string> PendingBonusIds
        {
            get
            {
                return new HashSet<string>(
                    Get("pending_bonus").Split(new[] { ',' }, StringSplitOptions.RemoveEmptyEntries));
            }
            set { Set("pending_bonus", string.Join(",", value)); }
        }

        public static string EventQueueRaw
        {
            get { return Get("event_queue"); }
            set { Set("event_queue", value ?? ""); }
        }

        public static long LastSyncAt
        {
            get { long v; return long.TryParse(Get("last_sync_at"), out v) ? v : 0; }
            set { Set("last_sync_at", value.ToString()); }
        }

        public static string LastSyncError
        {
            get { return Get("last_sync_error"); }
            set { Set("last_sync_error", value ?? ""); }
        }

        public static void ClearPairing()
        {
            Set("device_token", "");
            Set("child_id", "");
            Set("settings_applied_at", "");
            Set("pending_bonus", "");
            Set("event_queue", "");
            Set("last_sync_at", "0");
            Set("last_sync_error", "");
        }
    }
}
