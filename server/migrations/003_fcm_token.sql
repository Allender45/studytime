-- FCM-токены устройств для мгновенных push-уведомлений о синхронизации
ALTER TABLE devices ADD COLUMN IF NOT EXISTS fcm_token TEXT;
