import { err, ok } from "@/lib/api";
import { currentUserId, roleForChild } from "@/lib/auth";
import { query } from "@/lib/db";

// GET /api/v1/children/[id] — карточка ребёнка: состояние, устройство, настройки (viewer+).
export async function GET(_req: Request, ctx: { params: Promise<{ id: string }> }) {
  const uid = await currentUserId();
  if (!uid) return err("Не авторизован", 401);

  const { id: childId } = await ctx.params;
  const role = await roleForChild(uid, childId);
  if (!role) return err("Нет доступа", 403);

  const { rows } = await query(
    `SELECT c.id, c.nickname, c.birth_year, c.family_id,
            s.reward_min, s.daily_cap_min, s.blocked_packages, s.disciplines,
            s.updated_at AS settings_updated_at,
            cs.balance_sec, cs.streak, cs.day_marker,
            cs.earned_today_sec, cs.spent_today_sec,
            cs.total_correct, cs.total_wrong, cs.updated_at AS state_updated_at,
            d.device_name, d.app_version, d.last_seen_at
       FROM children c
       LEFT JOIN settings s ON s.child_id = c.id
       LEFT JOIN child_state cs ON cs.child_id = c.id
       LEFT JOIN LATERAL (
         SELECT device_name, app_version, last_seen_at FROM devices
          WHERE child_id = c.id ORDER BY linked_at DESC LIMIT 1
       ) d ON TRUE
      WHERE c.id = $1`,
    [childId]
  );
  if (rows.length === 0) return err("Ребёнок не найден", 404);

  const r = rows[0] as Record<string, unknown>;
  return ok({
    child: {
      id: r.id, nickname: r.nickname, birthYear: r.birth_year, familyId: r.family_id,
    },
    myRole: role,
    settings: r.reward_min !== null ? {
      rewardMin: r.reward_min,
      dailyCapMin: r.daily_cap_min,
      blockedPackages: r.blocked_packages,
      disciplines: r.disciplines,
      updatedAt: r.settings_updated_at,
    } : null,
    state: r.balance_sec !== null ? {
      balanceSec: r.balance_sec,
      streak: r.streak,
      dayMarker: r.day_marker,
      earnedTodaySec: r.earned_today_sec,
      spentTodaySec: r.spent_today_sec,
      totalCorrect: r.total_correct,
      totalWrong: r.total_wrong,
      updatedAt: r.state_updated_at,
    } : null,
    device: r.device_name ? {
      name: r.device_name, appVersion: r.app_version, lastSeenAt: r.last_seen_at,
    } : null,
  });
}
