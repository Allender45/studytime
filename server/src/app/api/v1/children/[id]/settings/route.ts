import { err, ok, readJson } from "@/lib/api";
import { currentUserId, roleAtLeast, roleForChild } from "@/lib/auth";
import { query } from "@/lib/db";
import { pushSyncToChild } from "@/lib/fcm";

interface SettingsBody {
  rewardMin?: number;
  dailyCapMin?: number;
  blockedPackages?: string[];
  disciplines?: Record<string, { enabled: boolean; level: number }>;
}

// GET /api/v1/children/[id]/settings — текущие настройки (viewer+).
export async function GET(_req: Request, ctx: { params: Promise<{ id: string }> }) {
  const uid = await currentUserId();
  if (!uid) return err("Не авторизован", 401);

  const { id: childId } = await ctx.params;
  const role = await roleForChild(uid, childId);
  if (!role) return err("Нет доступа", 403);

  const { rows } = await query(
    "SELECT reward_min, daily_cap_min, blocked_packages, disciplines, updated_at FROM settings WHERE child_id = $1",
    [childId]
  );
  if (rows.length === 0) return err("Настройки не найдены", 404);
  return ok({ settings: rows[0] });
}

// PUT /api/v1/children/[id]/settings — обновить настройки (editor+).
export async function PUT(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const uid = await currentUserId();
  if (!uid) return err("Не авторизован", 401);

  const { id: childId } = await ctx.params;
  const role = await roleForChild(uid, childId);
  if (!role || !roleAtLeast(role, "editor")) return err("Нет прав на изменение", 403);

  const body = await readJson<SettingsBody>(req);
  if (!body) return err("Некорректный JSON");

  const sets: string[] = [];
  const params: unknown[] = [];
  let i = 1;

  if (typeof body.rewardMin === "number") {
    sets.push(`reward_min = $${i++}`);
    params.push(Math.min(60, Math.max(1, Math.round(body.rewardMin))));
  }
  if (typeof body.dailyCapMin === "number") {
    sets.push(`daily_cap_min = $${i++}`);
    params.push(Math.min(600, Math.max(5, Math.round(body.dailyCapMin))));
  }
  if (Array.isArray(body.blockedPackages)) {
    sets.push(`blocked_packages = $${i++}`);
    params.push(JSON.stringify(body.blockedPackages.slice(0, 200)));
  }
  if (body.disciplines && typeof body.disciplines === "object") {
    sets.push(`disciplines = $${i++}`);
    params.push(JSON.stringify(body.disciplines));
  }

  if (sets.length === 0) return err("Нечего обновлять");

  sets.push("updated_at = now()");
  sets.push(`updated_by = $${i++}`);
  params.push(uid);
  params.push(childId);

  await query(
    `UPDATE settings SET ${sets.join(", ")} WHERE child_id = $${i}`,
    params
  );
  // Будим устройство ребёнка, чтобы оно сразу забрало настройки
  void pushSyncToChild(childId);
  return ok({ updated: true });
}
