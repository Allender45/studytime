import { createHash, randomBytes } from "node:crypto";
import bcrypt from "bcryptjs";
import { SignJWT, jwtVerify } from "jose";
import { cookies } from "next/headers";
import { query } from "./db";

// ---------- Утилиты ----------

/** Нормализация телефона к формату хранения: 10 цифр без кода страны (9630040555). Принимает +7…, 8…, маску. */
export function normalizePhone(raw: string): string {
  let digits = raw.replace(/\D/g, "");
  if (digits.length >= 11 && (digits.startsWith("7") || digits.startsWith("8"))) {
    digits = digits.slice(1);
  }
  return digits;
}

export function sha256(text: string): string {
  return createHash("sha256").update(text).digest("hex");
}

export function randomToken(): string {
  return randomBytes(32).toString("hex");
}

/** Код привязки вида ABC-123, без похожих символов */
export function generatePairingCode(): string {
  const letters = "ABCDEFGHJKLMNPQRSTUVWXYZ";
  const digits = "23456789";
  const pick = (alphabet: string, n: number) =>
    Array.from({ length: n }, () => alphabet[randomBytes(1)[0] % alphabet.length]).join("");
  return `${pick(letters, 3)}-${pick(digits, 3)}`;
}

// ---------- Пароли ----------

export async function hashPassword(password: string): Promise<string> {
  return bcrypt.hash(password, 10);
}

export async function verifyPassword(password: string, hash: string): Promise<boolean> {
  return bcrypt.compare(password, hash);
}

// ---------- Сессии веб-кабинета (JWT в httpOnly cookie) ----------

const COOKIE_NAME = "st_session";

function jwtSecret(): Uint8Array {
  const s = process.env.JWT_SECRET;
  if (!s && process.env.NODE_ENV === "production") {
    throw new Error("JWT_SECRET не задан");
  }
  return new TextEncoder().encode(s || "dev-secret-change-me");
}

export async function createSessionToken(userId: string): Promise<string> {
  return new SignJWT({ uid: userId })
    .setProtectedHeader({ alg: "HS256" })
    .setIssuedAt()
    .setExpirationTime("30d")
    .sign(jwtSecret());
}

export async function setSessionCookie(userId: string): Promise<void> {
  const token = await createSessionToken(userId);
  const store = await cookies();
  store.set(COOKIE_NAME, token, {
    httpOnly: true,
    sameSite: "lax",
    secure: process.env.NODE_ENV === "production",
    maxAge: 60 * 60 * 24 * 30,
    path: "/",
  });
}

export async function clearSessionCookie(): Promise<void> {
  const store = await cookies();
  store.delete(COOKIE_NAME);
}

/** Текущий пользователь по cookie. null — не авторизован. */
export async function currentUserId(): Promise<string | null> {
  const store = await cookies();
  const token = store.get(COOKIE_NAME)?.value;
  if (!token) return null;
  try {
    const { payload } = await jwtVerify(token, jwtSecret());
    return typeof payload.uid === "string" ? payload.uid : null;
  } catch {
    return null;
  }
}

// ---------- Устройства (токен ребёнка) ----------

export async function findDeviceByToken(
  token: string
): Promise<{ deviceId: string; childId: string } | null> {
  const hash = sha256(token);
  const { rows } = await query<{ id: string; child_id: string }>(
    "SELECT id, child_id FROM devices WHERE token_hash = $1",
    [hash]
  );
  if (rows.length === 0) return null;
  await query("UPDATE devices SET last_seen_at = now() WHERE id = $1", [rows[0].id]);
  return { deviceId: rows[0].id, childId: rows[0].child_id };
}

// ---------- Роли ----------

export type Role = "owner" | "editor" | "viewer";
const ROLE_RANK: Record<Role, number> = { viewer: 1, editor: 2, owner: 3 };

export function roleAtLeast(role: Role, min: Role): boolean {
  return ROLE_RANK[role] >= ROLE_RANK[min];
}

/** Роль пользователя относительно ребёнка (через его семью). */
export async function roleForChild(userId: string, childId: string): Promise<Role | null> {
  const { rows } = await query<{ role: Role }>(
    `SELECT fm.role
       FROM children c
       JOIN family_members fm ON fm.family_id = c.family_id
      WHERE c.id = $1 AND fm.user_id = $2`,
    [childId, userId]
  );
  return rows[0]?.role ?? null;
}
