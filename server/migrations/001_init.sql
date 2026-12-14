-- StudyTime: начальная схема БД (v1)
-- Все временные метки — UTC (timestamptz). Дневные счётчики считает устройство ребёнка.

BEGIN;

CREATE TABLE users (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    phone           TEXT NOT NULL UNIQUE,          -- только цифры, нормализованный номер
    password_hash   TEXT NOT NULL,
    name            TEXT NOT NULL DEFAULT '',
    phone_verified  BOOLEAN NOT NULL DEFAULT FALSE, -- крючок под будущую верификацию
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE families (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name        TEXT NOT NULL DEFAULT 'Моя семья',
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Роли: owner (всё + управление доступами), editor (настройки и бонусы), viewer (только просмотр)
CREATE TABLE family_members (
    user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    family_id   UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
    role        TEXT NOT NULL CHECK (role IN ('owner', 'editor', 'viewer')),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, family_id)
);

CREATE TABLE children (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    family_id   UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
    nickname    TEXT NOT NULL,
    birth_year  INT,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Устройство ребёнка. Токен устройства хранится как SHA-256 хеш.
CREATE TABLE devices (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    child_id     UUID NOT NULL REFERENCES children(id) ON DELETE CASCADE,
    device_name  TEXT NOT NULL DEFAULT '',
    app_version  TEXT NOT NULL DEFAULT '',
    token_hash   TEXT NOT NULL UNIQUE,
    linked_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_seen_at TIMESTAMPTZ
);

-- Одноразовые коды привязки устройства к ребёнку
CREATE TABLE pairing_codes (
    code       TEXT PRIMARY KEY,
    child_id   UUID NOT NULL REFERENCES children(id) ON DELETE CASCADE,
    created_by UUID NOT NULL REFERENCES users(id),
    expires_at TIMESTAMPTZ NOT NULL,
    used_at    TIMESTAMPTZ
);

-- Настройки ребёнка. Пишет ТОЛЬКО родитель (editor+). Устройство только читает.
CREATE TABLE settings (
    child_id         UUID PRIMARY KEY REFERENCES children(id) ON DELETE CASCADE,
    reward_min       INT NOT NULL DEFAULT 2,
    daily_cap_min    INT NOT NULL DEFAULT 60,
    blocked_packages JSONB NOT NULL DEFAULT '[]',
    disciplines      JSONB NOT NULL DEFAULT '{"math": {"enabled": true, "operations": ["add"], "ranges": ["1-9"]}}',  -- опции задач
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_by       UUID REFERENCES users(id)
);

-- Состояние ребёнка. Пишет ТОЛЬКО устройство. Родитель только читает.
CREATE TABLE child_state (
    child_id        UUID PRIMARY KEY REFERENCES children(id) ON DELETE CASCADE,
    balance_sec     INT NOT NULL DEFAULT 0,
    streak          INT NOT NULL DEFAULT 0,
    day_marker      TEXT NOT NULL DEFAULT '',
    earned_today_sec INT NOT NULL DEFAULT 0,
    spent_today_sec  INT NOT NULL DEFAULT 0,
    total_correct   INT NOT NULL DEFAULT 0,
    total_wrong     INT NOT NULL DEFAULT 0,
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Журнал событий (ответы на задачи, бонусы). Идемпотентность по client_id.
CREATE TABLE events (
    id         BIGSERIAL PRIMARY KEY,
    child_id   UUID NOT NULL REFERENCES children(id) ON DELETE CASCADE,
    client_id  TEXT,                 -- UUID, генерируемый устройством (идемпотентность)
    ts         TIMESTAMPTZ NOT NULL, -- время события по устройству
    type       TEXT NOT NULL,        -- answer_correct | answer_wrong | bonus_applied | ...
    payload    JSONB NOT NULL DEFAULT '{}',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (child_id, client_id)
);
CREATE INDEX idx_events_child_ts ON events (child_id, ts DESC);

-- Разовые бонусы от родителя. Применяются устройством один раз.
CREATE TABLE bonus_commands (
    id         BIGSERIAL PRIMARY KEY,
    child_id   UUID NOT NULL REFERENCES children(id) ON DELETE CASCADE,
    add_sec    INT NOT NULL CHECK (add_sec > 0),
    comment    TEXT NOT NULL DEFAULT '',
    created_by UUID NOT NULL REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    applied_at TIMESTAMPTZ
);
CREATE INDEX idx_bonus_pending ON bonus_commands (child_id) WHERE applied_at IS NULL;

COMMIT;
