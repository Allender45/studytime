-- Перевод телефонов на формат хранения: 10 цифр без кода страны.
-- Раньше хранилось с префиксом "7" (11 цифр).
UPDATE users
   SET phone = substr(phone, 2)
 WHERE length(phone) = 11
   AND substr(phone, 1, 1) IN ('7', '8');
