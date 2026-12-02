import { createReadStream } from "fs";
import { stat, readFile } from "fs/promises";
import path from "path";
import { NextResponse } from "next/server";
import { err } from "@/lib/api";
import { findDeviceByToken } from "@/lib/auth";

const RELEASES_DIR = "/app/releases";

// GET /api/v1/app/download — скачивание APK последнего релиза.
// Авторизация: Bearer <deviceToken> (привязанное устройство ребёнка).
export async function GET(req: Request) {
  const authHeader = req.headers.get("authorization") ?? "";
  const token = authHeader.replace(/^Bearer\s+/i, "").trim();
  if (!token) return err("Нет токена устройства", 401);

  const device = await findDeviceByToken(token);
  if (!device) return err("Устройство не найдено", 401);

  let fileName: string;
  try {
    const info = JSON.parse(await readFile(path.join(RELEASES_DIR, "latest.json"), "utf-8"));
    fileName = String(info.file ?? "");
  } catch {
    return err("Релизы ещё не опубликованы", 404);
  }

  // Защита от path traversal: только имя файла внутри каталога релизов
  if (!/^[A-Za-z0-9._-]+\.apk$/.test(fileName)) {
    return err("Некорректный файл релиза", 500);
  }
  const filePath = path.join(RELEASES_DIR, fileName);

  let size = 0;
  try {
    size = (await stat(filePath)).size;
  } catch {
    return err("Файл релиза не найден", 404);
  }

  const stream = createReadStream(filePath);
  return new NextResponse(stream as unknown as ReadableStream, {
    headers: {
      "Content-Type": "application/vnd.android.package-archive",
      "Content-Length": String(size),
      "Content-Disposition": `attachment; filename="${fileName}"`,
    },
  });
}
