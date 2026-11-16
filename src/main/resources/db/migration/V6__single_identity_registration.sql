ALTER TABLE portal_account
  ADD COLUMN account_status varchar(24) NOT NULL DEFAULT 'ENABLED'
    CHECK (account_status IN ('ENABLED', 'PENDING', 'REJECTED', 'REVIEW_REQUIRED')),
  ADD COLUMN registered_at timestamptz;
ALTER TABLE portal_account ALTER COLUMN registered_at SET DEFAULT CURRENT_TIMESTAMP;

CREATE TABLE identity_migration_history (
  membership_id bigint PRIMARY KEY,
  account_id bigint NOT NULL REFERENCES portal_account,
  community_id bigint NOT NULL REFERENCES community,
  role varchar(24) NOT NULL,
  retained boolean NOT NULL,
  note varchar(250) NOT NULL,
  recorded_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);

WITH RankedMembership AS (
  SELECT r.*, a.username,
    count(*) OVER (PARTITION BY a.id) AS membership_count,
    row_number() OVER (PARTITION BY a.id ORDER BY
      (a.username = 'multi' AND c.code = 'qinghe' AND r.role = 'RESIDENT') DESC, r.id) AS position
  FROM community_role r JOIN portal_account a ON a.id = r.account_id
  JOIN community c ON c.id = r.community_id
), KnownDemo AS (
  SELECT account_id FROM RankedMembership WHERE username = 'multi' AND membership_count = 2
  GROUP BY account_id
  HAVING count(*) FILTER (WHERE community_id = (SELECT id FROM community WHERE code = 'qinghe')
    AND role IN ('RESIDENT', 'PARTNER')) = 2
)
INSERT INTO identity_migration_history (membership_id, account_id, community_id, role, retained, note)
SELECT r.id, r.account_id, r.community_id, r.role, r.position = 1,
  CASE WHEN k.account_id IS NOT NULL
    THEN '演示账号 multi 保留居民身份。合作身份使用独立账号；原活动记录保留原账号。'
    ELSE '多身份待人工核对，保留原业务引用与完整身份映射，暂缓登录。' END
FROM RankedMembership r LEFT JOIN KnownDemo k ON k.account_id = r.account_id
WHERE r.membership_count > 1;

UPDATE portal_account a SET account_status = 'REVIEW_REQUIRED'
WHERE EXISTS (SELECT 1 FROM identity_migration_history h
  WHERE h.account_id = a.id AND h.note LIKE '多身份待人工核对%');

DELETE FROM community_role r USING identity_migration_history h
WHERE h.membership_id = r.id AND NOT h.retained;

ALTER TABLE community_role ADD CONSTRAINT community_role_one_identity UNIQUE (account_id);

CREATE TABLE admin_invitation (
  token_hash char(64) PRIMARY KEY,
  community_id bigint NOT NULL REFERENCES community,
  created_by bigint NOT NULL REFERENCES portal_account,
  created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  expires_at timestamptz NOT NULL,
  consumed_by bigint REFERENCES portal_account,
  consumed_at timestamptz,
  CHECK ((consumed_by IS NULL) = (consumed_at IS NULL))
);

CREATE TABLE registration_review (
  account_id bigint PRIMARY KEY REFERENCES portal_account,
  approved_by bigint NOT NULL REFERENCES portal_account,
  result varchar(16) NOT NULL CHECK (result IN ('ENABLED', 'REJECTED')),
  note varchar(350) NOT NULL,
  reviewed_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
