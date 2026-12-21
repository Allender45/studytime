-- 005: Диапазоны чисел — на каждую операцию отдельно.
-- Старый формат:  {"math": {"enabled": true, "operations": ["add"], "ranges": ["1-9"]}}
-- Новый формат:  {"math": {"enabled": true, "operations": {"add": ["1-9"]}}}

ALTER TABLE settings
  ALTER COLUMN disciplines
  SET DEFAULT '{"math": {"enabled": true, "operations": {"add": ["1-9"]}}}'::jsonb;

-- Конвертируем строки старого формата: каждой операции назначаем общий список ranges
UPDATE settings
   SET disciplines = (disciplines - 'math') || jsonb_build_object('math',
           jsonb_build_object(
               'enabled', COALESCE((disciplines->'math'->>'enabled')::boolean, true),
               'operations', (
                   SELECT COALESCE(jsonb_object_agg(op, disciplines->'math'->'ranges'), '{}'::jsonb)
                     FROM jsonb_array_elements_text(disciplines->'math'->'operations') AS op
               )
           ))
 WHERE jsonb_typeof(disciplines->'math'->'operations') = 'array';
