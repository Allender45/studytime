// Работа с телефонными номерами (клиент + сервер, без node-зависимостей).
// Формат хранения в БД: 10 цифр без кода страны, например 9630040555.

/** Извлекает цифры номера из любого ввода (+7…, 8…, с маской и без). Возвращает до 10 цифр без кода страны. */
export function extractPhoneDigits(raw: string): string {
  let digits = raw.replace(/\D/g, "");
  // Ведущая "7" или "8" — это префикс из маски/вставки, его отрезаем всегда
  // (в RU-номерах первая значащая цифра не бывает 7/8).
  if (digits.startsWith("7") || digits.startsWith("8")) {
    digits = digits.slice(1);
  }
  return digits.slice(0, 10);
}

/** Форматирует цифры в маску +7 (963) 004-05-55. Незаполненное — просто "+7". */
export function formatPhone(digits: string): string {
  const d = digits.replace(/\D/g, "").slice(0, 10);
  const p1 = d.slice(0, 3);
  const p2 = d.slice(3, 6);
  const p3 = d.slice(6, 8);
  const p4 = d.slice(8, 10);
  let out = "+7";
  if (p1) out += ` (${p1}`;
  if (p1.length === 3) out += ")";
  if (p2) out += ` ${p2}`;
  if (p3) out += `-${p3}`;
  if (p4) out += `-${p4}`;
  return out;
}

/** Отображение номера из БД (10 цифр) в маске. */
export function phoneToDisplay(stored: string): string {
  return formatPhone(extractPhoneDigits(stored));
}
