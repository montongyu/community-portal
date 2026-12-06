-- 允许系统月末定时自动固定当月排行并发送提醒，默认取前 5 名
ALTER TABLE mutual_gift_period ALTER COLUMN created_by DROP NOT NULL;
ALTER TABLE mutual_gift_period ALTER COLUMN top_n SET DEFAULT 5;
