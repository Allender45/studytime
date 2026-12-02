import { err, ok } from "@/lib/api";
import { currentUserId } from "@/lib/auth";
import { query } from "@/lib/db";

// GET /api/v1/me/families — мои семьи с детьми, устройствами и состоянием (дашборд).
export async function GET() {
  const uid = await currentUserId();
  if (!uid) return err("Не авторизован", 401);

  const { rows: userRows } = await query<{ name: string; phone: string }>(
    "SELECT name, phone FROM users WHERE id = $1",
    [uid]
  );

  const { rows: families } = await query<{
    family_id: string;
    family_name: string;
    role: string;
    child_id: string | null;
    nickname: string | null;
    birth_year: number | null;
    device_name: string | null;
    app_version: string | null;
    last_seen_at: string | null;
    balance_sec: number | null;
    streak: number | null;
    earned_today_sec: number | null;
    spent_today_sec: number | null;
    total_correct: number | null;
    total_wrong: number | null;
    state_updated_at: string | null;
  }>(
    `SELECT f.id AS family_id, f.name AS family_name, fm.role,
            c.id AS child_id, c.nickname, c.birth_year,
            d.device_name, d.app_version, d.last_seen_at,
            cs.balance_sec, cs.streak, cs.earned_today_sec, cs.spent_today_sec,
            cs.total_correct, cs.total_wrong, cs.updated_at AS state_updated_at
       FROM family_members fm
       JOIN families f ON f.id = fm.family_id
       LEFT JOIN children c ON c.family_id = f.id
       LEFT JOIN LATERAL (
         SELECT device_name, app_version, last_seen_at FROM devices
          WHERE child_id = c.id ORDER BY linked_at DESC LIMIT 1
       ) d ON TRUE
       LEFT JOIN child_state cs ON cs.child_id = c.id
      WHERE fm.user_id = $1
      ORDER BY f.created_at, c.created_at`,
    [uid]
  );

  // Группируем: семья → дети
  const map = new Map<string, {
    familyId: string; name: string; role: string;
    children: Record<string, unknown>[];
  }>();

  for (const r of families) {
    if (!map.has(r.family_id)) {
      map.set(r.family_id, {
        familyId: r.family_id, name: r.family_name, role: r.role, children: [],
      });
    }
    if (r.child_id) {
      map.get(r.family_id)!.children.push({
        childId: r.child_id,
        nickname: r.nickname,
        birthYear: r.birth_year,
        device: r.device_name
          ? { name: r.device_name, appVersion: r.app_version, lastSeenAt: r.last_seen_at }
          : null,
        state: r.balance_sec !== null
          ? {
              balanceSec: r.balance_sec,
              streak: r.streak,
              earnedTodaySec: r.earned_today_sec,
              spentTodaySec: r.spent_today_sec,
              totalCorrect: r.total_correct,
              totalWrong: r.total_wrong,
              updatedAt: r.state_updated_at,
            }
          : null,
      });
    }
  }

  return ok({
    user: userRows[0] ?? null,
    families: [...map.values()],
  });
}
