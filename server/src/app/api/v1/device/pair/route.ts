import { err, ok, readJson } from "@/lib/api";
import { randomToken, sha256 } from "@/lib/auth";
import { query } from "@/lib/db";

interface PairBody {
  code?: string;
  deviceName?: string;
  appVersion?: string;
}

// POST /api/v1/device/pair — привязка устройства ребёнка по коду.
// Вызывается с телефона ребёнка после подтверждения родительским PIN.
// Возвращает токен устройства (показывается один раз).
export async function POST(req: Request) {
  const body = await readJson<PairBody>(req);
  if (!body) return err("Некорректный JSON");

  const code = (body.code ?? "").trim().toUpperCase();
  if (!code) return err("Укажите код привязки");

  const { rows } = await query<{ child_id: string }>(
    `UPDATE pairing_codes
        SET used_at = now()
      WHERE code = $1 AND used_at IS NULL AND expires_at > now()
      RETURNING child_id`,
    [code]
  );
  if (rows.length === 0) return err("Код недействителен или истёк", 404);

  const childId = rows[0].child_id;
  const token = randomToken();

  await query(
    `INSERT INTO devices (child_id, device_name, app_version, token_hash, last_seen_at)
     VALUES ($1, $2, $3, $4, now())`,
    [childId, (body.deviceName ?? "").slice(0, 100), (body.appVersion ?? "").slice(0, 30), sha256(token)]
  );

  return ok({ childId, deviceToken: token });
}
