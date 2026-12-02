import { err, ok, readJson } from "@/lib/api";
import { currentUserId, roleAtLeast, type Role } from "@/lib/auth";
import { query } from "@/lib/db";

interface CreateChildBody {
  familyId?: string;
  nickname?: string;
  birthYear?: number;
}

// POST /api/v1/children — добавить ребёнка в семью (editor+).
export async function POST(req: Request) {
  const uid = await currentUserId();
  if (!uid) return err("Не авторизован", 401);

  const body = await readJson<CreateChildBody>(req);
  const familyId = body?.familyId ?? "";
  const nickname = (body?.nickname ?? "").trim().slice(0, 50);
  const birthYear = body?.birthYear ?? null;

  if (!familyId) return err("Не указана семья");
  if (!nickname) return err("Укажите имя ребёнка");

  const { rows: roleRows } = await query<{ role: Role }>(
    "SELECT role FROM family_members WHERE family_id = $1 AND user_id = $2",
    [familyId, uid]
  );
  const role = roleRows[0]?.role;
  if (!role || !roleAtLeast(role, "editor")) return err("Нет прав на изменение", 403);

  const { rows } = await query<{ id: string }>(
    "INSERT INTO children (family_id, nickname, birth_year) VALUES ($1, $2, $3) RETURNING id",
    [familyId, nickname, birthYear]
  );
  const childId = rows[0].id;

  // Сразу создаём настройки и состояние по умолчанию
  await query("INSERT INTO settings (child_id) VALUES ($1) ON CONFLICT DO NOTHING", [childId]);
  await query("INSERT INTO child_state (child_id) VALUES ($1) ON CONFLICT DO NOTHING", [childId]);

  return ok({ childId, nickname });
}
