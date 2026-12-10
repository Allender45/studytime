import { SignJWT, importPKCS8 } from "jose";
import { query } from "./db";

/**
 * Отправка data-push через FCM HTTP v1 API без firebase-admin.
 * Сервисный аккаунт читается из env FCM_SERVICE_ACCOUNT (JSON-строка).
 * Push — только сигнал "sync": приложение получает его и само забирает данные.
 */

interface ServiceAccount {
  client_email: string;
  private_key: string;
  project_id: string;
}

let cachedToken: { token: string; expiresAt: number } | null = null;

function serviceAccount(): ServiceAccount | null {
  const raw = process.env.FCM_SERVICE_ACCOUNT;
  if (!raw) return null;
  try {
    return JSON.parse(raw) as ServiceAccount;
  } catch {
    console.error("FCM_SERVICE_ACCOUNT: некорректный JSON");
    return null;
  }
}

async function accessToken(sa: ServiceAccount): Promise<string> {
  const now = Math.floor(Date.now() / 1000);
  if (cachedToken && cachedToken.expiresAt > now + 60) return cachedToken.token;

  const key = await importPKCS8(sa.private_key, "RS256");
  const jwt = await new SignJWT({
    scope: "https://www.googleapis.com/auth/firebase.messaging",
  })
    .setProtectedHeader({ alg: "RS256", typ: "JWT" })
    .setIssuer(sa.client_email)
    .setAudience("https://oauth2.googleapis.com/token")
    .setIssuedAt(now)
    .setExpirationTime(now + 3600)
    .sign(key);

  const res = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion: jwt,
    }),
  });
  const data = (await res.json()) as { access_token?: string; expires_in?: number };
  if (!res.ok || !data.access_token) {
    throw new Error("FCM OAuth: не удалось получить access_token");
  }
  cachedToken = {
    token: data.access_token,
    expiresAt: now + (data.expires_in ?? 3600),
  };
  return data.access_token;
}

async function sendToToken(projectId: string, oauthToken: string, fcmToken: string) {
  const res = await fetch(
    `https://fcm.googleapis.com/v1/projects/${projectId}/messages:send`,
    {
      method: "POST",
      headers: {
        Authorization: `Bearer ${oauthToken}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        message: {
          token: fcmToken,
          // data-only: без notification, приложение решает само
          data: { action: "sync" },
          android: { priority: "HIGH" },
        },
      }),
    }
  );
  if (!res.ok) {
    const text = await res.text();
    // 404/UNREGISTERED — токен протух, чистим
    if (res.status === 404 || text.includes("UNREGISTERED")) {
      await query("UPDATE devices SET fcm_token = NULL WHERE fcm_token = $1", [fcmToken]);
    }
    console.error("FCM send failed:", res.status, text.slice(0, 200));
  }
}

/** Разбудить все устройства ребёнка (вызов после изменения настроек/бонуса). */
export async function pushSyncToChild(childId: string): Promise<void> {
  const sa = serviceAccount();
  if (!sa) return; // FCM не настроен — молча пропускаем, опрос остаётся страховкой

  const { rows } = await query<{ fcm_token: string }>(
    "SELECT fcm_token FROM devices WHERE child_id = $1 AND fcm_token IS NOT NULL",
    [childId]
  );
  if (rows.length === 0) return;

  try {
    const token = await accessToken(sa);
    await Promise.allSettled(
      rows.map((r) => sendToToken(sa.project_id, token, r.fcm_token))
    );
  } catch (e) {
    console.error("FCM push error:", e);
  }
}
