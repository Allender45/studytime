using System;
using System.Collections.Generic;
using System.Linq;

namespace StudyTimeWin
{
    /// <summary>Задача для ребёнка.</summary>
    public class Task
    {
        public string Question;
        public int Answer;
        public string DisciplineTitle;
    }

    public interface IDiscipline
    {
        string Id { get; }
        string Title { get; }
        string[] LevelTitles { get; }
        Task Generate(int level);
    }

    /// <summary>Математика: сложение простых чисел.</summary>
    public class MathAdditionDiscipline : IDiscipline
    {
        private static readonly Random Rnd = new Random();

        public string Id { get { return "math_add"; } }
        public string Title { get { return "Математика: сложение"; } }
        public string[] LevelTitles
        {
            get { return new[] { "Числа от 1 до 9", "Числа до 50", "Двузначные числа" }; }
        }

        public Task Generate(int level)
        {
            int a, b;
            switch (Math.Max(1, Math.Min(3, level)))
            {
                case 1: a = Rnd.Next(1, 10); b = Rnd.Next(1, 10); break;
                case 2: a = Rnd.Next(5, 50); b = Rnd.Next(5, 50); break;
                default: a = Rnd.Next(10, 100); b = Rnd.Next(10, 100); break;
            }
            return new Task { Question = a + " + " + b + " = ?", Answer = a + b, DisciplineTitle = Title };
        }
    }

    // Сюда позже добавляются новые дисциплины (русский, английский) —
    // зеркально Android-версии. ID совпадают, настройки сервера общие.

    public static class TaskEngine
    {
        public static readonly List<IDiscipline> Disciplines = new List<IDiscipline>
        {
            new MathAdditionDiscipline()
        };

        /// <summary>Бонус за серию: каждые N верных ответов подряд — +60 сек.</summary>
        public const int StreakEvery = 5;
        public const int StreakBonusSec = 60;

        public static void RolloverDayIfNeeded()
        {
            var t = DateTime.Now.ToString("yyyy-MM-dd");
            if (Config.DayMarker != t)
            {
                Config.DayMarker = t;
                Config.EarnedTodaySec = 0;
                Config.SpentTodaySec = 0;
            }
        }

        public static List<IDiscipline> EnabledDisciplines()
        {
            return Disciplines.Where(d => Config.DiscEnabled(d.Id)).ToList();
        }

        /// <summary>Случайная задача из включённых дисциплин (режим блокировки).</summary>
        public static Task Generate()
        {
            var pool = EnabledDisciplines();
            if (pool.Count == 0) pool = Disciplines.Take(1).ToList();
            var disc = pool[new Random().Next(pool.Count)];
            return disc.Generate(Config.DiscLevel(disc.Id));
        }

        /// <summary>Задача по конкретной дисциплине (режим тренировки).</summary>
        public static Task GenerateFor(string disciplineId)
        {
            var disc = Disciplines.FirstOrDefault(d => d.Id == disciplineId) ?? Disciplines[0];
            return disc.Generate(Config.DiscLevel(disc.Id));
        }

        public static bool IsCapped()
        {
            RolloverDayIfNeeded();
            return Config.EarnedTodaySec >= Config.DailyCapMin * 60;
        }

        public class EarnResult
        {
            public int GrantedSec;
            public int StreakBonusSec;
            public int NewStreak;
            public bool Capped;
        }

        /// <summary>Правильный ответ: награда, серия, потолок, статистика, журнал, событие.</summary>
        public static EarnResult OnCorrect(Task task)
        {
            RolloverDayIfNeeded();
            Config.TotalCorrect = Config.TotalCorrect + 1;
            Log(task, true);

            int capSec = Config.DailyCapMin * 60;
            int already = Config.EarnedTodaySec;
            if (already >= capSec)
                return new EarnResult { Capped = true, NewStreak = Config.Streak };

            Config.Streak = Config.Streak + 1;
            int bonus = Config.Streak % StreakEvery == 0 ? StreakBonusSec : 0;
            int grant = Math.Min(Config.RewardMin * 60 + bonus, capSec - already);

            Config.BalanceSec = Config.BalanceSec + grant;
            Config.EarnedTodaySec = already + grant;
            Config.TotalEarnedSec = Config.TotalEarnedSec + grant;

            SyncManager.EnqueueAnswerEvent(task, true, grant);
            return new EarnResult { GrantedSec = grant, StreakBonusSec = bonus, NewStreak = Config.Streak };
        }

        /// <summary>Неверный ответ: серия сгорает, статистика, журнал, событие.</summary>
        public static void OnWrong(Task task)
        {
            Config.Streak = 0;
            Config.TotalWrong = Config.TotalWrong + 1;
            Log(task, false);
            SyncManager.EnqueueAnswerEvent(task, false, 0);
        }

        private static void Log(Task task, bool correct)
        {
            var mark = correct ? "✅" : "❌";
            var disc = task != null ? task.DisciplineTitle : "?";
            var q = task != null ? task.Question.Replace("\t", " ") : "?";
            Config.AppendJournal(DateTime.Now.ToString("dd.MM HH:mm") + "\t" + mark + "\t" + disc + "\t" + q);
        }

        public static string FormatTime(int sec)
        {
            return string.Format("{0}:{1:D2}", sec / 60, sec % 60);
        }
    }
}
