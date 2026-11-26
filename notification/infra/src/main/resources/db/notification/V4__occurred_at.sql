-- 사건 시각: 너무 늦게 보내게 된 알림을 버리려고(TTL). 기존 행은 NULL = 기한 없음.
ALTER TABLE notifications ADD COLUMN occurred_at DATETIME(6) NULL;
