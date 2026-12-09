using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Net;
using System.Text;
using System.Threading;
using System.Web.Script.Serialization;

namespace StudyTimeWin
{
    /// <summary>
    /// Синхронизация с сервером StudyTime — зеркало Android-версии.
    /// Устройство шлёт состояние и события, получает настройки и бонусы.
    /// Исключение: список блокируемых приложений на Windows локальный
    /// (у процессов другие имена, чем у Android-пакетов) — серверный
    /// blockedPackages здесь не применяется.
    /// </summary>
    public static class SyncManager
    {
        private const int MinIntervalMs = 15000;
        private const int EventQueueMax = 500;
        private static long _lastAttempt;
        private static bool _syncing;
        private static readonly object LockObj = new object();
        private static readonly JavaScriptSerializer Js = new JavaScriptSerializer();

        public static bool IsPaired { get { return Config.DeviceToken.Length > 0; } }

        // ---------- HTTP ----------

        private static string Post(string url, string jsonBody, string token)
        {
            ServicePointManager.SecurityProtocol |= SecurityProtocolType.Tls12 | SecurityProtocolType.Tls13;
            var req = (HttpWebRequest)WebRequest.Create(url);
            req.Method = "POST";
            req.ContentType = "application/json; charset=utf-8";
            req.Accept = "application/json";
            req.Timeout = 20000;
            if (!string.IsNullOrEmpty(token))
                req.Headers["Authorization"] = "Bearer " + token;
            var bytes = Encoding.UTF8.GetBytes(jsonBody);
            req.ContentLength = bytes.Length;
            using (var s = req.GetRequestStream()) s.Write(bytes, 0, bytes.Length);
            try
            {
                using (var resp = (HttpWebResponse)req.GetResponse())
                using (var sr = new StreamReader(resp.GetResponseStream(), Encoding.UTF8))
                    return sr.ReadToEnd();
            }
            catch (WebException ex)
            {
                var resp = ex.Response as HttpWebResponse;
                if (resp != null)
                {
                    using (var sr = new StreamReader(resp.GetResponseStream(), Encoding.UTF8))
                    {
                        var text = sr.ReadToEnd();
                        try
                        {
                            var d = Js.Deserialize<Dictionary<string, object>>(text);
                            if (d.ContainsKey("error")) throw new ApiException((int)resp.StatusCode, d["error"].ToString());
                        }
                        catch (ApiException) { throw; }
                        catch { }
                        throw new ApiException((int)resp.StatusCode, "HTTP " + (int)resp.StatusCode);
                    }
                }
                throw;
            }
        }

        public class ApiException : Exception
        {
            public int Code;
            public ApiException(int code, string message) : base(message) { Code = code; }
        }

        // ---------- Привязка ----------

        public static void Pair(string code, Action<bool, string> callback)
        {
            var t = new Thread(() =>
            {
                try
                {
                    var body = Js.Serialize(new Dictionary<string, object>
                    {
                        { "code", (code ?? "").Trim().ToUpperInvariant() },
                        { "deviceName", Environment.MachineName + " (Windows)" },
                        { "appVersion", AppInfo.Version }
                    });
                    var resp = Post(Config.ServerUrl + "/api/v1/device/pair", body, null);
                    var data = Js.Deserialize<Dictionary<string, object>>(resp);
                    var inner = (Dictionary<string, object>)data["data"];
                    Config.DeviceToken = inner["deviceToken"].ToString();
                    Config.ChildId = inner["childId"].ToString();
                    Config.LastSyncError = "";
                    callback(true, "Устройство привязано");
                }
                catch (ApiException ex) { callback(false, ex.Message); }
                catch (Exception) { callback(false, "Нет связи с сервером"); }
            });
            t.IsBackground = true;
            t.Start();
        }

        // ---------- Очередь событий ----------

        public static void EnqueueEvent(string type, Dictionary<string, object> payload)
        {
            lock (LockObj)
            {
                var ev = Js.Serialize(new Dictionary<string, object>
                {
                    { "clientId", Guid.NewGuid().ToString() },
                    { "ts", DateTime.UtcNow.ToString("yyyy-MM-dd'T'HH:mm:ss.fff'Z'", CultureInfo.InvariantCulture) },
                    { "type", type },
                    { "payload", payload }
                });
                var lines = Config.EventQueueRaw.Split('\n')
                    .Where(l => !string.IsNullOrWhiteSpace(l)).ToList();
                lines.Add(ev);
                while (lines.Count > EventQueueMax) lines.RemoveAt(0);
                Config.EventQueueRaw = string.Join("\n", lines);
            }
        }

        public static void EnqueueAnswerEvent(Task task, bool correct, int rewardSec)
        {
            try
            {
                EnqueueEvent("task_answer", new Dictionary<string, object>
                {
                    { "discipline", task != null ? task.DisciplineTitle : "" },
                    { "question", task != null ? task.Question : "" },
                    { "correct", correct },
                    { "rewardSec", rewardSec },
                    { "streak", Config.Streak }
                });
                RequestSync(false);
            }
            catch { }
        }

        // ---------- Синхронизация ----------

        public static void RequestSync(bool force)
        {
            if (!IsPaired) return;
            lock (LockObj)
            {
                if (_syncing) return;
                var now = DateTime.UtcNow.Ticks / TimeSpan.TicksPerMillisecond;
                if (!force && now - _lastAttempt < MinIntervalMs) return;
                _lastAttempt = now;
                _syncing = true;
            }
            var t = new Thread(() =>
            {
                try { DoSync(); }
                finally { lock (LockObj) _syncing = false; }
            });
            t.IsBackground = true;
            t.Start();
        }

        private static void DoSync()
        {
            List<string> eventsSnapshot;
            List<int> bonusIdsSnapshot;
            lock (LockObj)
            {
                eventsSnapshot = Config.EventQueueRaw.Split('\n')
                    .Where(l => !string.IsNullOrWhiteSpace(l)).ToList();
                bonusIdsSnapshot = Config.PendingBonusIds
                    .Select(s => { int v; return int.TryParse(s, out v) ? v : 0; })
                    .Where(v => v > 0).ToList();
            }

            var state = new Dictionary<string, object>
            {
                { "balanceSec", Config.BalanceSec },
                { "streak", Config.Streak },
                { "dayMarker", Config.DayMarker },
                { "earnedTodaySec", Config.EarnedTodaySec },
                { "spentTodaySec", Config.SpentTodaySec },
                { "totalCorrect", Config.TotalCorrect },
                { "totalWrong", Config.TotalWrong }
            };

            var body = new Dictionary<string, object>
            {
                { "deviceName", Environment.MachineName + " (Windows)" },
                { "appVersion", AppInfo.Version },
                { "state", state }
            };
            if (eventsSnapshot.Count > 0)
            {
                var arr = eventsSnapshot
                    .Select(l => { try { return Js.Deserialize<Dictionary<string, object>>(l); } catch { return null; } })
                    .Where(o => o != null).ToArray();
                body["events"] = arr;
            }
            if (bonusIdsSnapshot.Count > 0) body["appliedBonusIds"] = bonusIdsSnapshot.ToArray();

            try
            {
                var resp = Post(Config.ServerUrl + "/api/v1/device/sync", Js.Serialize(body), Config.DeviceToken);
                var data = Js.Deserialize<Dictionary<string, object>>(resp);
                var inner = (Dictionary<string, object>)data["data"];

                lock (LockObj)
                {
                    var remaining = Config.EventQueueRaw.Split('\n')
                        .Where(l => !string.IsNullOrWhiteSpace(l)).Skip(eventsSnapshot.Count);
                    Config.EventQueueRaw = string.Join("\n", remaining);
                    if (bonusIdsSnapshot.Count > 0)
                        Config.PendingBonusIds = new HashSet<string>(
                            Config.PendingBonusIds.Except(bonusIdsSnapshot.Select(i => i.ToString())));
                }

                if (inner.ContainsKey("settings"))
                    ApplySettings(inner["settings"] as Dictionary<string, object>);
                if (inner.ContainsKey("bonuses"))
                    ApplyBonuses(inner["bonuses"] as object[]);

                Config.LastSyncAt = DateTime.UtcNow.Ticks / TimeSpan.TicksPerMillisecond;
                Config.LastSyncError = "";
            }
            catch (ApiException ex)
            {
                Config.LastSyncError = ex.Code == 401
                    ? "Привязка недействительна: " + ex.Message
                    : ex.Message;
            }
            catch (Exception)
            {
                Config.LastSyncError = "Нет связи с сервером";
            }
        }

        private static void ApplySettings(Dictionary<string, object> settings)
        {
            if (settings == null) return;
            var updatedAt = settings.ContainsKey("updatedAt") ? (settings["updatedAt"] ?? "").ToString() : "";
            if (updatedAt == "" || updatedAt == Config.SettingsAppliedAt) return;

            if (settings.ContainsKey("rewardMin") && settings["rewardMin"] != null)
                Config.RewardMin = Convert.ToInt32(settings["rewardMin"]);
            if (settings.ContainsKey("dailyCapMin") && settings["dailyCapMin"] != null)
                Config.DailyCapMin = Convert.ToInt32(settings["dailyCapMin"]);

            // blockedPackages с сервера НЕ применяем: на Windows локальный список процессов

            var discs = settings.ContainsKey("disciplines")
                ? settings["disciplines"] as Dictionary<string, object> : null;
            if (discs != null)
            {
                foreach (var disc in TaskEngine.Disciplines)
                {
                    if (!discs.ContainsKey(disc.Id)) continue;
                    var d = discs[disc.Id] as Dictionary<string, object>;
                    if (d == null) continue;
                    if (d.ContainsKey("enabled"))
                        Config.SetDiscEnabled(disc.Id, (bool)d["enabled"]);
                    if (d.ContainsKey("level"))
                        Config.SetDiscLevel(disc.Id,
                            Math.Max(1, Math.Min(disc.LevelTitles.Length, Convert.ToInt32(d["level"]))));
                }
            }

            Config.SettingsAppliedAt = updatedAt;
        }

        private static void ApplyBonuses(object[] bonuses)
        {
            if (bonuses == null || bonuses.Length == 0) return;
            var applied = new List<int>();
            foreach (var bObj in bonuses)
            {
                var b = bObj as Dictionary<string, object>;
                if (b == null) continue;
                int id = Convert.ToInt32(b["id"]);
                int addSec = Convert.ToInt32(b["addSec"]);
                if (id <= 0 || addSec <= 0) continue;
                Config.BalanceSec = Config.BalanceSec + addSec;
                TaskEngine.RolloverDayIfNeeded();
                var comment = b.ContainsKey("comment") ? (b["comment"] ?? "").ToString() : "";
                Config.AppendJournal(DateTime.Now.ToString("dd.MM HH:mm") + "\t🎁\tБонус от родителя\t+"
                    + (addSec / 60) + " мин" + (comment.Length > 0 ? " (" + comment + ")" : ""));
                EnqueueEvent("bonus_applied", new Dictionary<string, object>
                {
                    { "bonusId", id }, { "addSec", addSec }, { "comment", comment }
                });
                applied.Add(id);
            }
            if (applied.Count > 0)
            {
                lock (LockObj)
                    Config.PendingBonusIds = new HashSet<string>(
                        Config.PendingBonusIds.Union(applied.Select(i => i.ToString())));
            }
        }
    }

    public static class AppInfo
    {
        public const string Version = "0.1.0";
        public const int VersionCode = 1;
    }
}
