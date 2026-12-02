import { err, ok, readJson } from "@/lib/api";
import { normalizePhone, setSessionCookie, verifyPassword } from "@/lib/auth";
import { query } from "@/lib/db";

interface LoginBody {
  phone?: string;
  password?: string;
}

// POST /api/v1/auth/login — вход родителя.
export async function POST(req: Request) {
  const body = await readJson<LoginBody>(req);
  if (!body) return err("Некорректный JSON");

  const phone = normalizePhone(body.phone ?? "");
  const password = body.password ?? "";

  const { rows } = await query<{ id: string; password_hash: string; name: string }>(
    "SELECT id, password_hash, name FROM users WHERE phone = $1",
    [phone]
  );
  if (rows.length === 0) return err("Неверный телефон или пароль", 401);

  const valid = await verifyPassword(password, rows[0].password_hash);
  if (!valid) return err("Неверный телефон или пароль", 401);

  await setSessionCookie(rows[0].id);
  return ok({ userId: rows[0].id, phone, name: rows[0].name });
}
