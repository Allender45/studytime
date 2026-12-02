import { readFile } from "fs/promises";
import path from "path";
import { err, ok } from "@/lib/api";

const LATEST_PATH = path.join("/app/releases", "latest.json");

// GET /api/v1/app/version — публичная информация о последнем релизе APK.
// Отдаёт содержимое releases/latest.json: { versionCode, versionName, notes, size, sha256 }.
export async function GET() {
  try {
    const raw = await readFile(LATEST_PATH, "utf-8");
    const info = JSON.parse(raw);
    if (typeof info.versionCode !== "number" || !info.file) {
      return err("latest.json имеет некорректный формат", 500);
    }
    return ok({
      versionCode: info.versionCode,
      versionName: info.versionName ?? "",
      notes: info.notes ?? "",
      size: info.size ?? 0,
      sha256: info.sha256 ?? "",
    });
  } catch {
    return err("Релизы ещё не опубликованы", 404);
  }
}
