-- 004: Опционная модель задач.
-- Новый дефолт disciplines: {"math": {"enabled": true, "operations": [...], "ranges": [...]}}

ALTER TABLE settings
  ALTER COLUMN disciplines
  SET DEFAULT '{"math": {"enabled": true, "operations": ["add"], "ranges": ["1-9"]}}'::jsonb;

-- Существующие пустые настройки переводим на новый дефолт
UPDATE settings
   SET disciplines = '{"math": {"enabled": true, "operations": ["add"], "ranges": ["1-9"]}}'::jsonb
 WHERE disciplines = '{}'::jsonb;
