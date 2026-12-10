import { err, ok, readJson } from "@/lib/api";
import { findDeviceByToken } from "@/lib/auth";
import { query } from "@/lib/db";

interface SyncEvent {
  clientId?: string;
  ts?: string;         // ISO-8601, время по устройству
  type?: string;
  payload?: Record<string, unknown>;
}

interface SyncBody {
  state?: {
    balanceSec?: number;
    streak?: number;
    dayMarker?: string;
    earnedTodaySec?: number;
    spentTodaySec?: number;
    totalCorrect?: number;
    totalWrong?: number;
  };
  events?: SyncEvent[];
  appliedBonusIds?: number[];
  appVersion?: string;
  deviceName?: string;
  fcmToken?: string;
}

// POST /api/v1/device/sync — главная точка синхронизации устройства.
// Авторизация: Authorization: Bearer <deviceToken>.
// Устройство присылает своё состояние и события; в ответ получает настройки и бонусы.
export async function POST(req: Request) {
  const authHeader = req.headers.get("authorization") ?? "";
  const token = authHeader.replace(/^Bearer\s+/i, "").trim();
  if (!token) return err("Нет токена устройства", 401);

  const device = await findDeviceByToken(token);
  if (!device) return err("Устройство не найдено. Выполните привязку заново.", 401);

  const body = await readJson<SyncBody>(req);
  if (!body) return err("Некорректный JSON");

  const childId = device.childId;

  // Метаданные устройства + FCM-токен для push
  if (body.appVersion || body.deviceName || body.fcmToken) {
    await query(
      `UPDATE devices SET app_version = COALESCE($2, app_version),
                          device_name = COALESCE($3, device_name),
                          fcm_token = COALESCE($4, fcm_token),
                          last_seen_at = now()
        WHERE id = $1`,
      [device.deviceId, body.appVersion ?? null, (body.deviceName ?? "").slice(0, 100) || null,
       (body.fcmToken ?? "").slice(0, 500) || null]
    );
  }

  // Состояние (источник истины — устройство, пишем как есть)
  const s = body.state;
  if (s) {
    await query(
      `INSERT INTO child_state (child_id, balance_sec, streak, day_marker,
                                earned_today_sec, spent_today_sec, total_correct, total_wrong, updated_at)
       VALUES ($1, $2, $3, $4, $5, $6, $7, $8, now())
       ON CONFLICT (child_id) DO UPDATE SET
         balance_sec = EXCLUDED.balance_sec,
         streak = EXCLUDED.streak,
         day_marker = EXCLUDED.day_marker,
         earned_today_sec = EXCLUDED.earned_today_sec,
         spent_today_sec = EXCLUDED.spent_today_sec,
         total_correct = EXCLUDED.total_correct,
         total_wrong = EXCLUDED.total_wrong,
         updated_at = now()`,
      [
        childId,
        Math.max(0, s.balanceSec ?? 0),
        Math.max(0, s.streak ?? 0),
        (s.dayMarker ?? "").slice(0, 10),
        Math.max(0, s.earnedTodaySec ?? 0),
        Math.max(0, s.spentTodaySec ?? 0),
        Math.max(0, s.totalCorrect ?? 0),
        Math.max(0, s.totalWrong ?? 0),
      ]
    );
  }

  // События (идемпотентно: повторный client_id игнорируется)
  let acceptedEvents = 0;
  if (Array.isArray(body.events)) {
    for (const ev of body.events.slice(0, 500)) {
      if (!ev.clientId || !ev.type) continue;
      let ts: Date;
      try {
        ts = ev.ts ? new Date(ev.ts) : new Date();
        if (isNaN(ts.getTime())) ts = new Date();
      } catch {
        ts = new Date();
      }
      const res = await query(
        `INSERT INTO events (child_id, client_id, ts, type, payload)
         VALUES ($1, $2, $3, $4, $5)
         ON CONFLICT (child_id, client_id) DO NOTHING`,
        [childId, ev.clientId.slice(0, 64), ts.toISOString(), ev.type.slice(0, 40),
         JSON.stringify(ev.payload ?? {})]
      );
      if (res.rowCount && res.rowCount > 0) acceptedEvents++;
    }
  }

  // Отметить применённые бонусы
  if (Array.isArray(body.appliedBonusIds) && body.appliedBonusIds.length > 0) {
    const ids = body.appliedBonusIds.filter((n) => Number.isInteger(n) && n > 0).slice(0, 100);
    if (ids.length > 0) {
      await query(
        `UPDATE bonus_commands SET applied_at = now()
          WHERE child_id = $1 AND applied_at IS NULL AND id = ANY($2::int[])`,
        [childId, ids]
      );
    }
  }

  // Отдать настройки и ожидающие бонусы
  const { rows: settingsRows } = await query(
    `SELECT reward_min, daily_cap_min, blocked_packages, disciplines, updated_at
       FROM settings WHERE child_id = $1`,
    [childId]
  );
  const { rows: bonusRows } = await query(
    `SELECT id, add_sec, comment FROM bonus_commands
      WHERE child_id = $1 AND applied_at IS NULL ORDER BY id LIMIT 20`,
    [childId]
  );

  const st = settingsRows[0] as Record<string, unknown> | undefined;

  return ok({
    acceptedEvents,
    settings: st ? {
      rewardMin: st.reward_min,
      dailyCapMin: st.daily_cap_min,
      blockedPackages: st.blocked_packages,
      disciplines: st.disciplines,
      updatedAt: st.updated_at,
    } : null,
    bonuses: bonusRows.map((b: Record<string, unknown>) => ({
      id: b.id, addSec: b.add_sec, comment: b.comment,
    })),
    serverTime: new Date().toISOString(),
  });
}
