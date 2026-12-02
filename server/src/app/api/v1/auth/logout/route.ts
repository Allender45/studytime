import { ok } from "@/lib/api";
import { clearSessionCookie } from "@/lib/auth";

// POST /api/v1/auth/logout
export async function POST() {
  await clearSessionCookie();
  return ok({});
}
