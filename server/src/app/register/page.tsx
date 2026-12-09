"use client";

import { useState } from "react";
import { useRouter } from "next/navigation";
import PhoneInput from "@/components/PhoneInput";

export default function RegisterPage() {
  const router = useRouter();
  const [name, setName] = useState("");
  const [phone, setPhone] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    if (phone.length !== 10) {
      setError("Введите номер полностью (10 цифр)");
      return;
    }
    setBusy(true);
    setError("");
    const res = await fetch("/api/v1/auth/register", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ name, phone, password }),
    });
    const data = await res.json();
    setBusy(false);
    if (data.ok) {
      router.push("/dashboard");
    } else {
      setError(data.error || "Ошибка регистрации");
    }
  }

  return (
    <div className="page" style={{ maxWidth: 400, marginTop: 60 }}>
      <div className="card">
        <h1>StudyTime</h1>
        <h2>Регистрация родителя</h2>
        <form onSubmit={submit}>
          <input
            placeholder="Ваше имя"
            value={name}
            onChange={(e) => setName(e.target.value)}
            required
          />
          <PhoneInput
            value={phone}
            onChange={setPhone}
            required
          />
          <input
            type="password"
            placeholder="Пароль (минимум 8 символов)"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            minLength={8}
            required
          />
          {error && <div className="error">{error}</div>}
          <button type="submit" disabled={busy}>
            {busy ? "Создаём..." : "Создать аккаунт"}
          </button>
        </form>
        <p className="muted">
          Уже есть аккаунт? <a href="/login">Войти</a>
        </p>
      </div>
    </div>
  );
}
