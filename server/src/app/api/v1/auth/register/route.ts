import { err, ok, readJson } from "@/lib/api";
import { hashPassword, normalizePhone, setSessionCookie } from "@/lib/auth";
import { query } from "@/lib/db";

interface RegisterBody {
  phone?: string;
  password?: string;
  name?: string;
}

// POST /api/v1/auth/register — регистрация родителя (телефон + пароль).
export async function POST(req: Request) {
  const body = await readJson<RegisterBody>(req);
  if (!body) return err("Некорректный JSON");

  const phone = normalizePhone(body.phone ?? "");
  const password = body.password ?? "";
  const name = (body.name ?? "").trim().slice(0, 100);

  if (phone.length !== 10) return err("Некорректный номер телефона");
  if (password.length < 8) return err("Пароль — минимум 8 символов");

  const existing = await query("SELECT id FROM users WHERE phone = $1", [phone]);
  if (existing.rows.length > 0) return err("Этот номер уже зарегистрирован", 409);

  const hash = await hashPassword(password);
  const { rows } = await query<{ id: string }>(
    "INSERT INTO users (phone, password_hash, name) VALUES ($1, $2, $3) RETURNING id",
    [phone, hash, name]
  );

  await setSessionCookie(rows[0].id);
  return ok({ userId: rows[0].id, phone, name });
}
