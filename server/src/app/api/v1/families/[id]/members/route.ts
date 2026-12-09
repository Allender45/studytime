import { err, ok, readJson } from "@/lib/api";
import { currentUserId, normalizePhone } from "@/lib/auth";
import { query } from "@/lib/db";

// POST /api/v1/families/[id]/members — owner выдаёт доступ другому родителю.
// Body: { phone, role: "editor" | "viewer" }
export async function POST(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const uid = await currentUserId();
  if (!uid) return err("Не авторизован", 401);

  const { id: familyId } = await ctx.params;

  const { rows: myRole } = await query<{ role: string }>(
    "SELECT role FROM family_members WHERE family_id = $1 AND user_id = $2",
    [familyId, uid]
  );
  if (myRole[0]?.role !== "owner") return err("Только владелец семьи управляет доступами", 403);

  const body = await readJson<{ phone?: string; role?: string }>(req);
  const phone = normalizePhone(body?.phone ?? "");
  const role = body?.role === "editor" ? "editor" : "viewer";

  if (phone.length !== 10) return err("Некорректный номер телефона");

  // Участник должен быть уже зарегистрирован
  const { rows: users } = await query<{ id: string; name: string }>(
    "SELECT id, name FROM users WHERE phone = $1",
    [phone]
  );
  if (users.length === 0) {
    return err("Пользователь с таким номером ещё не зарегистрирован. Пусть сначала создаст аккаунт.", 404);
  }
  if (users[0].id === uid) return err("Вы уже владелец семьи");

  await query(
    `INSERT INTO family_members (user_id, family_id, role) VALUES ($1, $2, $3)
     ON CONFLICT (user_id, family_id) DO UPDATE SET role = EXCLUDED.role`,
    [users[0].id, familyId, role]
  );

  return ok({ userId: users[0].id, name: users[0].name, role });
}

// GET /api/v1/families/[id]/members — список участников семьи.
export async function GET(_req: Request, ctx: { params: Promise<{ id: string }> }) {
  const uid = await currentUserId();
  if (!uid) return err("Не авторизован", 401);

  const { id: familyId } = await ctx.params;

  const { rows: myRole } = await query(
    "SELECT role FROM family_members WHERE family_id = $1 AND user_id = $2",
    [familyId, uid]
  );
  if (myRole.length === 0) return err("Нет доступа", 403);

  const { rows } = await query(
    `SELECT u.id AS user_id, u.name, u.phone, fm.role
       FROM family_members fm JOIN users u ON u.id = fm.user_id
      WHERE fm.family_id = $1 ORDER BY fm.created_at`,
    [familyId]
  );
  return ok({ members: rows });
}
