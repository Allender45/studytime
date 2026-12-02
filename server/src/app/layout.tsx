import type { Metadata } from "next";
import "./globals.css";

export const metadata: Metadata = {
  title: "StudyTime — родительский кабинет",
  description: "Управление экранным временем через учебные задачи",
};

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="ru">
      <body>{children}</body>
    </html>
  );
}
