"use client";

import { useState } from "react";
import { useRouter } from "next/navigation";
import PhoneInput from "@/components/PhoneInput";

export default function LoginPage() {
  const router = useRouter();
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
    const res = await fetch("/api/v1/auth/login", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ phone, password }),
    });
    const data = await res.json();
    setBusy(false);
    if (data.ok) {
      router.push("/dashboard");
    } else {
      setError(data.error || "Ошибка входа");
    }
  }

  return (
    <div className="page" style={{ maxWidth: 400, marginTop: 60 }}>
      <div className="card">
        <h1>StudyTime</h1>
        <h2>Вход для родителей</h2>
        <form onSubmit={submit}>
          <PhoneInput
            value={phone}
            onChange={setPhone}
            required
          />
          <input
            type="password"
            placeholder="Пароль"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            required
          />
          {error && <div className="error">{error}</div>}
          <button type="submit" disabled={busy}>
            {busy ? "Входим..." : "Войти"}
          </button>
        </form>
        <p className="muted">
          Нет аккаунта? <a href="/register">Зарегистрироваться</a>
        </p>
      </div>
    </div>
  );
}
