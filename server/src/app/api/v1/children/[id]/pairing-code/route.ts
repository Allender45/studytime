import { err, ok } from "@/lib/api";
import { currentUserId, generatePairingCode, roleAtLeast, roleForChild } from "@/lib/auth";
import { query } from "@/lib/db";

// POST /api/v1/children/[id]/pairing-code — сгенерировать код привязки (editor+).
// Код живёт 15 минут, одноразовый.
export async function POST(_req: Request, ctx: { params: Promise<{ id: string }> }) {
  const uid = await currentUserId();
  if (!uid) return err("Не авторизован", 401);

  const { id: childId } = await ctx.params;

  const role = await roleForChild(uid, childId);
  if (!role || !roleAtLeast(role, "editor")) return err("Нет прав", 403);

  const code = generatePairingCode();
  await query(
    `INSERT INTO pairing_codes (code, child_id, created_by, expires_at)
     VALUES ($1, $2, $3, now() + interval '15 minutes')`,
    [code, childId, uid]
  );

  return ok({ code, expiresInSec: 900 });
}
