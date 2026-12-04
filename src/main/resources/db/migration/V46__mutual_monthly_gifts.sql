-- 邻里互助月度礼品：按月统计帮助邻居累积的时长，前若干名到社区管理处领取小礼品
CREATE TABLE mutual_gift_period (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  community_id bigint NOT NULL REFERENCES community,
  period char(7) NOT NULL CHECK (period ~ '^[0-9]{4}-(0[1-9]|1[0-2])$'),
  top_n integer NOT NULL DEFAULT 3 CHECK (top_n >= 1 AND top_n <= 20),
  prize varchar(120) NOT NULL CHECK (btrim(prize) <> ''),
  created_by bigint NOT NULL REFERENCES portal_account,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  UNIQUE (community_id, period)
);

CREATE TABLE mutual_gift_award (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  period_id bigint NOT NULL REFERENCES mutual_gift_period ON DELETE CASCADE,
  account_id bigint NOT NULL REFERENCES portal_account,
  rank_no integer NOT NULL CHECK (rank_no >= 1),
  hours numeric(5,1) NOT NULL CHECK (hours > 0),
  notified_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  claimed_at timestamptz,
  UNIQUE (period_id, account_id),
  UNIQUE (period_id, rank_no)
);

CREATE INDEX mutual_gift_award_account ON mutual_gift_award (account_id, id DESC);
