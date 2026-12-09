"use client";

import { extractPhoneDigits, formatPhone } from "@/lib/phone";

interface Props {
  /** Цифры без кода страны (до 10). */
  value: string;
  onChange: (digits: string) => void;
  required?: boolean;
  style?: React.CSSProperties;
}

/**
 * Поле ввода телефона с маской: префикс +7 стоит всегда,
 * пользователь вводит только 10 цифр номера.
 * В state уходит строка из цифр без +7 (формат хранения в БД).
 */
export default function PhoneInput({ value, onChange, required, style }: Props) {
  function handleChange(e: React.ChangeEvent<HTMLInputElement>) {
    onChange(extractPhoneDigits(e.target.value));
  }

  return (
    <input
      inputMode="tel"
      autoComplete="tel-national"
      style={style}
      value={formatPhone(value)}
      onChange={handleChange}
      required={required}
    />
  );
}
