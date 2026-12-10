import { err, ok, readJson } from "@/lib/api";
import { currentUserId, roleAtLeast, roleForChild } from "@/lib/auth";
import { query } from "@/lib/db";
import { pushSyncToChild } from "@/lib/fcm";

// POST /api/v1/children/[id]/bonus — выдать бонусные минуты (editor+).
// Устройство применит бонус при ближайшей синхронизации.
export async function POST(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const uid = await currentUserId();
  if (!uid) return err("Не авторизован", 401);

  const { id: childId } = await ctx.params;
  const role = await roleForChild(uid, childId);
  if (!role || !roleAtLeast(role, "editor")) return err("Нет прав", 403);

  const body = await readJson<{ addMin?: number; comment?: string }>(req);
  const addMin = Math.round(Number(body?.addMin));
  const comment = (body?.comment ?? "").trim().slice(0, 200);

  if (!Number.isFinite(addMin) || addMin < 1 || addMin > 600) {
    return err("Бонус: от 1 до 600 минут");
  }

  const { rows } = await query<{ id: number }>(
    "INSERT INTO bonus_commands (child_id, add_sec, comment, created_by) VALUES ($1, $2, $3, $4) RETURNING id",
    [childId, addMin * 60, comment, uid]
  );
  // Будим устройство, чтобы бонус применился сразу
  void pushSyncToChild(childId);
  return ok({ bonusId: rows[0].id, addMin });
}
