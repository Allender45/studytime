import { err, ok, readJson } from "@/lib/api";
import { currentUserId } from "@/lib/auth";
import { query } from "@/lib/db";

// POST /api/v1/families — создать семью (текущий пользователь становится owner).
export async function POST(req: Request) {
  const uid = await currentUserId();
  if (!uid) return err("Не авторизован", 401);

  const body = await readJson<{ name?: string }>(req);
  const name = (body?.name ?? "").trim().slice(0, 100) || "Моя семья";

  const { rows } = await query<{ id: string }>(
    "INSERT INTO families (name) VALUES ($1) RETURNING id",
    [name]
  );
  await query(
    "INSERT INTO family_members (user_id, family_id, role) VALUES ($1, $2, 'owner')",
    [uid, rows[0].id]
  );
  return ok({ familyId: rows[0].id, name });
}
