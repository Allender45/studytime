import { ok, err } from "@/lib/api";
import { query } from "@/lib/db";

// GET /api/v1/health — проверка живости (и БД) для мониторинга/NPM.
export async function GET() {
  try {
    await query("SELECT 1");
    return ok({ status: "up", db: "ok", time: new Date().toISOString() });
  } catch (e) {
    return err(`db: ${e instanceof Error ? e.message : "unknown"}`, 503);
  }
}
