"use client";

import { useEffect, useState } from "react";
import { useRouter } from "next/navigation";

interface ChildInfo {
  childId: string;
  nickname: string;
  birthYear: number | null;
  device: { name: string; appVersion: string; lastSeenAt: string | null } | null;
  state: {
    balanceSec: number;
    streak: number;
    earnedTodaySec: number;
    spentTodaySec: number;
    totalCorrect: number;
    totalWrong: number;
    updatedAt: string;
  } | null;
}

interface FamilyInfo {
  familyId: string;
  name: string;
  role: string;
  children: ChildInfo[];
}

function fmtMin(sec: number | null | undefined): string {
  if (sec === null || sec === undefined) return "—";
  return `${Math.floor(sec / 60)} мин`;
}

export default function DashboardPage() {
  const router = useRouter();
  const [families, setFamilies] = useState<FamilyInfo[]>([]);
  const [userName, setUserName] = useState("");
  const [error, setError] = useState("");
  const [newFamilyName, setNewFamilyName] = useState("");
  const [childForms, setChildForms] = useState<Record<string, string>>({});
  const [pairCodes, setPairCodes] = useState<Record<string, string>>({});

  async function load() {
    const res = await fetch("/api/v1/me/families");
    if (res.status === 401) {
      router.push("/login");
      return;
    }
    const data = await res.json();
    if (data.ok) {
      setFamilies(data.data.families);
      setUserName(data.data.user?.name ?? "");
    } else {
      setError(data.error || "Ошибка загрузки");
    }
  }

  useEffect(() => {
    load();
    const t = setInterval(load, 30000); // polling дашборда
    return () => clearInterval(t);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  async function createFamily(e: React.FormEvent) {
    e.preventDefault();
    await fetch("/api/v1/families", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ name: newFamilyName }),
    });
    setNewFamilyName("");
    load();
  }

  async function createChild(familyId: string) {
    const nickname = childForms[familyId] ?? "";
    if (!nickname.trim()) return;
    await fetch("/api/v1/children", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ familyId, nickname }),
    });
    setChildForms({ ...childForms, [familyId]: "" });
    load();
  }

  async function makePairCode(childId: string) {
    const res = await fetch(`/api/v1/children/${childId}/pairing-code`, { method: "POST" });
    const data = await res.json();
    if (data.ok) {
      setPairCodes({ ...pairCodes, [childId]: data.data.code });
    } else {
      alert(data.error || "Не удалось создать код");
    }
  }

  async function logout() {
    await fetch("/api/v1/auth/logout", { method: "POST" });
    router.push("/login");
  }

  const canEdit = (role: string) => role === "owner" || role === "editor";

  return (
    <div className="page">
      <div className="header">
        <h1>StudyTime</h1>
        <div>
          <span className="muted" style={{ marginRight: 12 }}>{userName}</span>
          <button className="secondary" onClick={logout}>Выйти</button>
        </div>
      </div>

      {error && <div className="error">{error}</div>}

      {families.map((f) => (
        <div className="card" key={f.familyId}>
          <h2>{f.name} <span className="muted">({f.role})</span></h2>

          {f.children.length === 0 && (
            <p className="muted">Пока нет детей. Добавьте первого:</p>
          )}

          {f.children.map((c) => (
            <div key={c.childId} style={{ borderTop: "1px solid #eee", padding: "10px 0" }}>
              <div className="row">
                <b style={{ fontSize: 16 }}>{c.nickname}</b>
                {c.device ? (
                  <span className="muted">
                    📱 {c.device.name || "устройство"} · v{c.device.appVersion} ·{" "}
                    {c.device.lastSeenAt
                      ? `на связи: ${new Date(c.device.lastSeenAt).toLocaleString("ru-RU")}`
                      : "ещё не синхронизировалось"}
                  </span>
                ) : (
                  <span className="muted">устройство не привязано</span>
                )}
              </div>

              {c.state && (
                <div className="row" style={{ marginTop: 6 }}>
                  <span className="stat">⏱ Баланс: <b>{fmtMin(c.state.balanceSec)}</b></span>
                  <span className="stat">🔥 Серия: <b>{c.state.streak}</b></span>
                  <span className="stat">Сегодня: заработано <b>{fmtMin(c.state.earnedTodaySec)}</b>,
                    потрачено <b>{fmtMin(c.state.spentTodaySec)}</b></span>
                </div>
              )}

              <div className="row" style={{ marginTop: 8 }}>
                <a href={`/child/${c.childId}`}>Открыть карточку →</a>
                {canEdit(f.role) && !c.device && (
                  <button className="secondary" onClick={() => makePairCode(c.childId)}>
                    Код привязки устройства
                  </button>
                )}
                {pairCodes[c.childId] && (
                  <b style={{ fontSize: 20, letterSpacing: 2 }}>{pairCodes[c.childId]}</b>
                )}
              </div>
            </div>
          ))}

          {canEdit(f.role) && (
            <div className="row" style={{ marginTop: 10 }}>
              <input
                style={{ width: 200 }}
                placeholder="Имя ребёнка"
                value={childForms[f.familyId] ?? ""}
                onChange={(e) =>
                  setChildForms({ ...childForms, [f.familyId]: e.target.value })
                }
              />
              <button onClick={() => createChild(f.familyId)}>Добавить ребёнка</button>
            </div>
          )}
        </div>
      ))}

      <div className="card">
        <h2>Новая семья</h2>
        <form onSubmit={createFamily} className="row">
          <input
            style={{ width: 240 }}
            placeholder="Название (например, Ивановы)"
            value={newFamilyName}
            onChange={(e) => setNewFamilyName(e.target.value)}
          />
          <button type="submit">Создать</button>
        </form>
      </div>
    </div>
  );
}
