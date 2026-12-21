"use client";

import { useEffect, useState } from "react";
import { useParams, useRouter } from "next/navigation";
import PhoneInput from "@/components/PhoneInput";

interface Settings {
  rewardMin: number;
  dailyCapMin: number;
  blockedPackages: string[];
  disciplines: {
    math?: {
      enabled?: boolean;
      // новый формат: { add: ["1-9"], ... }; старый: ["add"] + ranges: [...]
      operations?: Record<string, string[]> | string[];
      ranges?: string[];
    };
  } & Record<string, unknown>;
  updatedAt: string;
}

// Опции задач по математике (должны совпадать с TaskEngine в приложении)
const MATH_OPERATIONS: [string, string][] = [
  ["add", "Сложение"],
  ["sub", "Вычитание"],
  ["mul", "Умножение"],
  ["div", "Деление"],
];
const MATH_RANGES: [string, string][] = [
  ["1-9", "Числа от 1 до 9"],
  ["1-99", "Числа от 1 до 99"],
  ["1-999", "Числа от 1 до 999"],
];

interface ChildData {
  child: { id: string; nickname: string; birthYear: number | null; familyId: string };
  myRole: string;
  settings: Settings | null;
  state: {
    balanceSec: number;
    streak: number;
    earnedTodaySec: number;
    spentTodaySec: number;
    totalCorrect: number;
    totalWrong: number;
    updatedAt: string;
  } | null;
  device: { name: string; appVersion: string; lastSeenAt: string | null } | null;
}

interface EventRow {
  id: number;
  ts: string;
  type: string;
  payload: Record<string, unknown>;
}

const EVENT_LABELS: Record<string, string> = {
  answer_correct: "✅ Верный ответ",
  answer_wrong: "❌ Неверный ответ",
  bonus_applied: "🎁 Бонус применён",
};

function fmtMin(sec: number | null | undefined): string {
  if (sec === null || sec === undefined) return "—";
  return `${Math.floor(sec / 60)} мин`;
}

export default function ChildPage() {
  const params = useParams<{ id: string }>();
  const router = useRouter();
  const childId = params.id;

  const [data, setData] = useState<ChildData | null>(null);
  const [events, setEvents] = useState<EventRow[]>([]);
  const [error, setError] = useState("");

  // Редактируемые поля
  const [rewardMin, setRewardMin] = useState("");
  const [dailyCapMin, setDailyCapMin] = useState("");
  const [blocked, setBlocked] = useState("");
  const [mathEnabled, setMathEnabled] = useState(true);
  // Для каждой операции — свой набор диапазонов
  const [mathOpRanges, setMathOpRanges] = useState<Record<string, string[]>>({ add: ["1-9"] });
  const [bonusMin, setBonusMin] = useState("15");
  const [bonusComment, setBonusComment] = useState("");
  const [memberPhone, setMemberPhone] = useState("");
  const [memberRole, setMemberRole] = useState("viewer");
  const [message, setMessage] = useState("");

  async function load() {
    const res = await fetch(`/api/v1/children/${childId}`);
    if (res.status === 401) { router.push("/login"); return; }
    const json = await res.json();
    if (!json.ok) { setError(json.error || "Ошибка"); return; }
    setData(json.data);
    if (json.data.settings) {
      setRewardMin(String(json.data.settings.rewardMin));
      setDailyCapMin(String(json.data.settings.dailyCapMin));
      setBlocked((json.data.settings.blockedPackages as string[]).join("\n"));
      const math = json.data.settings.disciplines?.math;
      if (math) {
        setMathEnabled(math.enabled !== false);
        const validOps = MATH_OPERATIONS.map(([id]) => id);
        const validRanges = MATH_RANGES.map(([id]) => id);
        if (Array.isArray(math.operations)) {
          // Старый формат: общий список диапазонов всем операциям
          const ranges = (math.ranges ?? ["1-9"]).filter((r: string) => validRanges.includes(r));
          const converted: Record<string, string[]> = {};
          for (const op of math.operations) {
            if (validOps.includes(op)) converted[op] = ranges.length > 0 ? ranges : ["1-9"];
          }
          if (Object.keys(converted).length > 0) setMathOpRanges(converted);
        } else if (math.operations && typeof math.operations === "object") {
          const parsed: Record<string, string[]> = {};
          for (const op of validOps) {
            const ranges = math.operations[op];
            if (Array.isArray(ranges)) {
              parsed[op] = ranges.filter((r: string) => validRanges.includes(r));
            }
          }
          setMathOpRanges(parsed);
        }
      }
    }
    const ev = await fetch(`/api/v1/children/${childId}/events?limit=50`);
    const evJson = await ev.json();
    if (evJson.ok) setEvents(evJson.data.events);
  }

  useEffect(() => {
    load();
    const t = setInterval(load, 30000);
    return () => clearInterval(t);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [childId]);

  const canEdit = data?.myRole === "owner" || data?.myRole === "editor";
  const isOwner = data?.myRole === "owner";

  async function saveSettings() {
    setMessage("");
    // Оставляем только операции с выбранными диапазонами
    const operations: Record<string, string[]> = {};
    for (const [op, ranges] of Object.entries(mathOpRanges)) {
      if (ranges.length > 0) operations[op] = ranges;
    }
    if (mathEnabled && Object.keys(operations).length === 0) {
      setMessage("Выберите хотя бы один диапазон хотя бы для одной операции (или выключите математику).");
      return;
    }
    const res = await fetch(`/api/v1/children/${childId}/settings`, {
      method: "PUT",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        rewardMin: Number(rewardMin),
        dailyCapMin: Number(dailyCapMin),
        blockedPackages: blocked.split("\n").map((s) => s.trim()).filter(Boolean),
        disciplines: {
          math: {
            enabled: mathEnabled,
            operations,
          },
        },
      }),
    });
    const json = await res.json();
    setMessage(json.ok ? "Настройки сохранены. Устройство получит их при синхронизации." : json.error);
  }

  function toggleOpRange(op: string, range: string) {
    const current = mathOpRanges[op] ?? [];
    const next = current.includes(range)
      ? current.filter((r) => r !== range)
      : [...current, range];
    setMathOpRanges({ ...mathOpRanges, [op]: next });
  }

  async function sendBonus() {
    setMessage("");
    const res = await fetch(`/api/v1/children/${childId}/bonus`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ addMin: Number(bonusMin), comment: bonusComment }),
    });
    const json = await res.json();
    setMessage(json.ok ? `Бонус +${bonusMin} мин отправлен на устройство.` : json.error);
    setBonusComment("");
  }

  async function addMember() {
    setMessage("");
    if (!data) return;
    const res = await fetch(`/api/v1/families/${data.child.familyId}/members`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ phone: memberPhone, role: memberRole }),
    });
    const json = await res.json();
    setMessage(json.ok ? `Доступ выдан: ${json.data.name} (${json.data.role})` : json.error);
    setMemberPhone("");
  }

  if (error) return <div className="page"><div className="error">{error}</div></div>;
  if (!data) return <div className="page"><p className="muted">Загрузка...</p></div>;

  const st = data.state;
  const total = (st?.totalCorrect ?? 0) + (st?.totalWrong ?? 0);
  const accuracy = total > 0 ? Math.round(((st?.totalCorrect ?? 0) * 100) / total) : null;

  return (
    <div className="page">
      <div className="header">
        <h1>{data.child.nickname}</h1>
        <a href="/dashboard">← К списку</a>
      </div>

      <div className="card">
        <h2>Состояние</h2>
        {st ? (
          <>
            <div className="stat">⏱ Баланс: <b>{fmtMin(st.balanceSec)}</b> · 🔥 Серия: <b>{st.streak}</b></div>
            <div className="stat">Сегодня: заработано <b>{fmtMin(st.earnedTodaySec)}</b>, потрачено <b>{fmtMin(st.spentTodaySec)}</b></div>
            <div className="stat">Всего ответов: <b>{total}</b>{accuracy !== null && <> · точность <b>{accuracy}%</b></>}</div>
            <div className="muted">Обновлено: {new Date(st.updatedAt).toLocaleString("ru-RU")}</div>
          </>
        ) : (
          <p className="muted">Устройство ещё не синхронизировалось.</p>
        )}
        {data.device && (
          <div className="muted">
            📱 {data.device.name} · v{data.device.appVersion}
            {data.device.lastSeenAt && <> · на связи: {new Date(data.device.lastSeenAt).toLocaleString("ru-RU")}</>}
          </div>
        )}
      </div>

      {canEdit && (
        <div className="card">
          <h2>Выдать бонус</h2>
          <div className="row">
            <input style={{ width: 100 }} inputMode="numeric" value={bonusMin}
              onChange={(e) => setBonusMin(e.target.value)} />
            <span>мин</span>
            <input style={{ flex: 1 }} placeholder="За что? (необязательно)" value={bonusComment}
              onChange={(e) => setBonusComment(e.target.value)} />
            <button onClick={sendBonus}>Отправить</button>
          </div>
        </div>
      )}

      {canEdit && data.settings && (
        <div className="card">
          <h2>Настройки</h2>
          <div className="row">
            <label style={{ flex: 1 }}>
              Минут за правильный ответ
              <input inputMode="numeric" value={rewardMin}
                onChange={(e) => setRewardMin(e.target.value)} />
            </label>
            <label style={{ flex: 1 }}>
              Дневной потолок (мин)
              <input inputMode="numeric" value={dailyCapMin}
                onChange={(e) => setDailyCapMin(e.target.value)} />
            </label>
          </div>
          <label>
            Блокируемые приложения (package name, по одному на строку)
            <textarea rows={4} value={blocked} onChange={(e) => setBlocked(e.target.value)}
              style={{ fontFamily: "monospace", fontSize: 13 }} />
          </label>
          <div>
            <label style={{ display: "flex", gap: 8, alignItems: "center", fontWeight: 600 }}>
              <input type="checkbox" checked={mathEnabled}
                onChange={(e) => setMathEnabled(e.target.checked)} />
              Математика
            </label>
            {mathEnabled && (
              <div style={{ paddingLeft: 24, marginTop: 8 }}>
                <div className="muted" style={{ marginBottom: 4 }}>
                  Для каждой операции отметьте диапазоны чисел:
                </div>
                {MATH_OPERATIONS.map(([op, opTitle]) => (
                  <div key={op} style={{ display: "flex", gap: 16, alignItems: "center", flexWrap: "wrap", marginTop: 4 }}>
                    <span style={{ width: 110 }}>{opTitle}</span>
                    {MATH_RANGES.map(([rangeId, rangeTitle]) => (
                      <label key={rangeId} style={{ display: "flex", gap: 6, alignItems: "center" }}>
                        <input type="checkbox"
                          checked={(mathOpRanges[op] ?? []).includes(rangeId)}
                          onChange={() => toggleOpRange(op, rangeId)} />
                        {rangeTitle.replace("Числа от ", "")}
                      </label>
                    ))}
                  </div>
                ))}
              </div>
            )}
          </div>
          <button onClick={saveSettings}>Сохранить настройки</button>
        </div>
      )}

      {isOwner && (
        <div className="card">
          <h2>Доступ для других родителей</h2>
          <div className="row">
            <PhoneInput value={memberPhone} onChange={setMemberPhone}
              style={{ width: 200 }} />
            <select value={memberRole} onChange={(e) => setMemberRole(e.target.value)}
              style={{ width: 160 }}>
              <option value="viewer">Только просмотр</option>
              <option value="editor">Редактирование</option>
            </select>
            <button onClick={addMember}>Выдать доступ</button>
          </div>
          <p className="muted">Пользователь должен быть уже зарегистрирован в StudyTime.</p>
        </div>
      )}

      {message && <div className="card muted">{message}</div>}

      <div className="card">
        <h2>Журнал событий</h2>
        {events.length === 0 ? (
          <p className="muted">Пока пусто.</p>
        ) : (
          <table>
            <thead>
              <tr><th>Время</th><th>Событие</th><th>Детали</th></tr>
            </thead>
            <tbody>
              {events.map((ev) => (
                <tr key={ev.id}>
                  <td>{new Date(ev.ts).toLocaleString("ru-RU")}</td>
                  <td>{EVENT_LABELS[ev.type] ?? ev.type}</td>
                  <td className="muted">
                    {typeof ev.payload?.question === "string" ? ev.payload.question : ""}
                    {typeof ev.payload?.discipline === "string" ? ` (${ev.payload.discipline})` : ""}
                    {typeof ev.payload?.addSec === "number" ? `+${Number(ev.payload.addSec) / 60} мин` : ""}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>
    </div>
  );
}
