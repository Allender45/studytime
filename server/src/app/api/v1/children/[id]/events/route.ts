import { err, ok } from "@/lib/api";
import { currentUserId, roleForChild } from "@/lib/auth";
import { query } from "@/lib/db";

// GET /api/v1/children/[id]/events?limit=100 — журнал событий (viewer+).
export async function GET(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const uid = await currentUserId();
  if (!uid) return err("Не авторизован", 401);

  const { id: childId } = await ctx.params;
  const role = await roleForChild(uid, childId);
  if (!role) return err("Нет доступа", 403);

  const url = new URL(req.url);
  const limit = Math.min(500, Math.max(1, Number(url.searchParams.get("limit")) || 100));

  const { rows } = await query(
    `SELECT id, ts, type, payload FROM events
      WHERE child_id = $1 ORDER BY ts DESC LIMIT $2`,
    [childId, limit]
  );
  return ok({ events: rows });
}
