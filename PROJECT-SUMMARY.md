# Саммари проекта: StudyTime — учебное приложение с родительским контролем

Дата обновления: 2026-12-22. Статус: Android 0.6.1 опубликован, сервер работает, FCM-push настроен, Windows-клиент 0.1.0 собран (не тестирован вживую).

## 1. Цель

Приложение-блокировщик: ребёнок зарабатывает минуты экранного времени, решая учебные задачи (математика, позже русский/английский). Родитель управляет через веб-кабинет на собственном сервере: настройки задач, блокируемые приложения, бонусы, статистика, доступ другим родителям.

## 2. Архитектура

```
Телефон ребёнка (Android, Kotlin) ──┐
Windows 10 ПК (WinForms, .NET 4.x) ─┼── HTTPS ──> Сервер (Next.js 15 + PostgreSQL 17, Docker)
                                    │            https://109.195.134.181.sslip.io
Веб-кабинет родителя (браузер) ─────┘            push: FCM data-сигнал "sync"
```

- Устройство — источник истины по состоянию (баланс, статистика); сервер — по настройкам.
- Синхронизация: при старте, после ответа на задачу, раз в 5 мин + мгновенно по FCM-push (data-only `{action:"sync"}`, опрос остаётся страховкой).
- Офлайн-очередь событий на устройстве (до 500), идемпотентность по clientId.
- Самообновление: сервер отдаёт `releases/latest.json` + APK; приложение качает через DownloadManager и ставит системным установщиком.

## 3. Рабочая папка и git

- **Вся работа в `D:\Projects\Учебное приложение\`** (требование пользователя, старые workspace-папки не использовать).
- Репозиторий: `https://github.com/Allender45/studytime.git`, ветка main, пушить после каждого шага (разрешено автоматически).
- `tools/` — в `.gitignore` (там доступы и приватный ключ Firebase Admin SDK). `google-services.json` — в репо, это не секрет (он внутри каждого APK).
- `builds/` — готовые APK/exe (`*.apk` в .gitignore, exe трекается).

### Структура
```
app/       — Android (Kotlin, без AndroidX-UI, всё на View)
windows/   — Windows-клиент (C# WinForms, сборка build.bat через встроенный csc.exe)
server/    — Next.js 15 App Router + PostgreSQL (node-pg), миграции migrations/*.sql
deploy/    — docker-compose.yml (app + db)
builds/    — релизы
tools/     — скрипты деплоя (paramiko SSH), НЕ в git
```

## 4. Android-приложение (текущая 0.6.1, versionCode 9)

- Package `ru.studytime.app`, minSdk 26, target 36. Сборка: `gradlew.bat :app:assembleDebug`, JAVA_HOME = jbr Android Studio. В gradle.properties `android.overridePathCheck=true` (кириллица в пути).
- Детская часть (по умолчанию): баланс времени, «Решать задачи», серия 🔥, подпись активных опций.
- Родительская часть (по PIN, хеш SHA-256 `studytime_salt_v1:pin`): разрешения (usage stats, overlay, accessibility), сервис блокировки, привязка к серверу кодом, проверка обновлений, статистика, журнал, блокируемые приложения, локальные опции задач.
- Движок задач (TaskEngine): **опционная модель** — у каждой операции (add/sub/mul/div) свой набор диапазонов (1-9, 1-99, 1-999). Генератор: случайная операция → случайный её диапазон. Вычитание неотрицательное, деление нацело, умножение/деление — таблица до 9/12/20 по диапазону.
- Награды: `rewardMin` за ответ (дефолт 2), дневной потолок `dailyCapMin` (дефолт 60), серия: каждые 5 верных подряд +60 сек.
- FCM: Push.kt (PushManager + FcmService); без google-services.json собирается и работает без push (плагин применяется условно). Токен уходит на сервер в теле sync.

## 5. Сервер

- Next.js 15 App Router, Node 22, pg + jose (JWT-сессии, FCM OAuth). Куки-сессии родителей.
- API v1 (`src/app/api/v1/`): auth register/login/logout, families (+members), children (+settings/events/bonus/pairing-code), device pair/sync, app version/download, health.
- Ответы: `{ok:true,data}` / `{ok:false,error}`.
- Телефоны пользователей: 10 цифр без +7; маска `+7 (___) ___-__-__` (PhoneInput.tsx, lib/phone.ts).
- Роли в семье: owner / editor / viewer (owner выдаёт доступ по телефону).
- FCM (`src/lib/fcm.ts`): HTTP v1 без firebase-admin — JWT RS256 (jose) → OAuth2 → `messages:send`. Сервисный аккаунт из env `FCM_SERVICE_ACCOUNT` (JSON одной строкой в .env). Триггеры: PUT settings, POST bonus → `pushSyncToChild(childId)`. Протухшие токены (UNREGISTERED) чистятся в БД. Без env — молча пропускается.
- Миграции: 001 init, 002 телефоны, 003 `devices.fcm_token`, 004 опции задач (общие диапазоны), 005 **диапазоны на каждую операцию**. Применяются при старте контейнера (scripts/migrate.mjs).

### Схема настроек задач (settings.disciplines, JSONB)
```json
{"math": {"enabled": true, "operations": {"add": ["1-9", "1-99"], "sub": ["1-9"], "mul": [], "div": []}}}
```
Операция включена = есть хотя бы один диапазон. Дефолт: `{"add": ["1-9"]}`.

## 6. Инфраструктура (подробности — D:\Projects\Сайты\PROJECT-SUMMARY.md)

- ВМ `38.217.66.20` (SSH master / пароль в tools/), стек в `/srv/sites/studytime/`: compose (app+db), `.env` (DB_PASSWORD, JWT_SECRET, FCM_SERVICE_ACCOUNT), `releases/` (latest.json + APK, монтируется ro в app).
- Nginx Proxy Manager на той же ВМ → `studytime-app:3000`, force SSL, LE-сертификат на `109.195.134.181.sslip.io`.
- Hairpin NAT на MikroTik отсутствует: проверки из LAN только через `--resolve 109.195.134.181.sslip.io:443:38.217.66.20` или DNS-записи роутера; снаружи — check-host.net.
- Деплой: скрипты `tools/deploy_*.py` (точечная заливка файлов + `docker compose build app && up -d`), `tools/release_apk.py` (публикация APK + latest.json), `tools/deploy_fcm_env.py` (запись ключа Firebase).

## 7. Firebase

- Проект `studytime-c73da`, Android-приложение `ru.studytime.app` зарегистрировано.
- `google-services.json` — в `app/` (в git, не секрет).
- Приватный ключ сервисного аккаунта — `tools/studytime-c73da-firebase-adminsdk-fbsvc-*.json` (НЕ в git), копия в `.env` на ВМ.

## 8. Windows-клиент (0.1.0, builds/StudyTimeWin-0.1.0.exe)

- WinForms на встроенном в Windows csc.exe (.NET 4.x), зеркало Android-логики: блокировка процессов, задачи, синхронизация, офлайн-очередь.
- Список блокируемых процессов — локальный (не синхронизируется, осознанное решение).
- Самообновления нет. Живой тест UI и синхронизации НЕ проведён.

## 9. Текущие задачи / открытые вопросы

- [ ] Тест на телефоне: обновление до 0.6.1, проверка FCM-push и опций задач.
- [ ] Windows: живой тест UI + синхронизации.
- [ ] Когда-нибудь: русский/английский язык (движок готов к расширению), бонус сложности, домен вместо sslip.io.

## 10. Правила работы (от пользователя)

- Русский, на «ты», вопросы списком в конце сообщения.
- Работать максимально автономно, не плодить копии файлов, не тратить токены на workspace-копии.
- Роутер MikroTik — смотреть можно, НИЧЕГО не трогать.
