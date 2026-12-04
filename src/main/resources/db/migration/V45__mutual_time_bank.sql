-- 邻里互助时间银行：互助任务、时长账本与兑换核销
CREATE TABLE mutual_task (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  community_id bigint NOT NULL REFERENCES community,
  author_id bigint NOT NULL REFERENCES portal_account,
  title varchar(100) NOT NULL CHECK (btrim(title) <> ''),
  description varchar(1000) NOT NULL CHECK (btrim(description) <> ''),
  category varchar(16) NOT NULL
    CHECK (category IN ('ERRAND', 'SHOPPING', 'REPAIR', 'COMPANION', 'OTHER')),
  hours numeric(4,1) NOT NULL CHECK (hours >= 0.5 AND hours <= 24),
  location varchar(160) NOT NULL DEFAULT '',
  needed_before date,
  status varchar(12) NOT NULL DEFAULT 'OPEN'
    CHECK (status IN ('OPEN', 'CLAIMED', 'DONE', 'CONFIRMED', 'CANCELLED')),
  claimer_id bigint REFERENCES portal_account,
  claimed_at timestamptz,
  done_at timestamptz,
  confirmed_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  CHECK ((status IN ('CLAIMED', 'DONE', 'CONFIRMED')) = (claimer_id IS NOT NULL)),
  CHECK (claimer_id IS NULL OR claimer_id <> author_id),
  CHECK (status NOT IN ('CLAIMED', 'DONE', 'CONFIRMED') OR claimed_at IS NOT NULL),
  CHECK (status NOT IN ('DONE', 'CONFIRMED') OR done_at IS NOT NULL),
  CHECK (status <> 'CONFIRMED' OR confirmed_at IS NOT NULL),
  CHECK (needed_before IS NULL OR needed_before >= created_at::date)
);

CREATE INDEX mutual_task_open ON mutual_task (community_id, status, created_at DESC);

CREATE TABLE mutual_ledger (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  community_id bigint NOT NULL REFERENCES community,
  account_id bigint NOT NULL REFERENCES portal_account,
  task_id bigint REFERENCES mutual_task,
  redemption_id bigint,
  hours numeric(4,1) NOT NULL CHECK (hours <> 0),
  kind varchar(10) NOT NULL CHECK (kind IN ('EARN', 'SPEND', 'REDEEM')),
  note varchar(200) NOT NULL DEFAULT '',
  created_at timestamptz NOT NULL DEFAULT clock_timestamp()
);

CREATE INDEX mutual_ledger_account ON mutual_ledger (community_id, account_id, id DESC);
CREATE UNIQUE INDEX mutual_ledger_task_once ON mutual_ledger (task_id, account_id)
  WHERE task_id IS NOT NULL;

CREATE TABLE mutual_redemption (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  community_id bigint NOT NULL REFERENCES community,
  account_id bigint NOT NULL REFERENCES portal_account,
  reward varchar(100) NOT NULL CHECK (btrim(reward) <> ''),
  hours numeric(4,1) NOT NULL CHECK (hours >= 0.5 AND hours <= 24),
  status varchar(10) NOT NULL DEFAULT 'PENDING'
    CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
  requested_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  decided_by bigint REFERENCES portal_account,
  decided_at timestamptz,
  note varchar(200) NOT NULL DEFAULT '',
  CHECK ((status = 'PENDING') = (decided_by IS NULL)),
  CHECK ((status = 'PENDING') = (decided_at IS NULL))
);

CREATE INDEX mutual_redemption_pending ON mutual_redemption (community_id, status, id DESC);

ALTER TABLE mutual_ledger ADD CONSTRAINT mutual_ledger_redemption_fk
  FOREIGN KEY (redemption_id) REFERENCES mutual_redemption;

CREATE FUNCTION notify_mutual_task() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
  author_name text;
BEGIN
  IF TG_OP = 'INSERT' THEN
    RETURN NEW;
  END IF;
  IF NEW.status = 'CONFIRMED' AND OLD.status = 'DONE' THEN
    SELECT a.display_name INTO author_name FROM portal_account a WHERE a.id = NEW.author_id;
    PERFORM portal_notify(
      NEW.community_id,
      'mutual:done:' || NEW.id,
      COALESCE(author_name, '邻居') || '已确认互助完成，时长已到账',
      '/resident/mutual',
      'RESIDENT',
      NEW.claimer_id
    );
  END IF;
  RETURN NEW;
END;
$$;

CREATE TRIGGER notify_mutual_task_trigger
  AFTER INSERT OR UPDATE OF status ON mutual_task
  FOR EACH ROW EXECUTE FUNCTION notify_mutual_task();

CREATE FUNCTION notify_mutual_redemption() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF NEW.status = 'PENDING' AND TG_OP = 'INSERT' THEN
    PERFORM portal_notify(
      NEW.community_id,
      'mutual:redeem:' || NEW.id,
      '新的互助时长兑换申请待处理',
      '/admin/mutual',
      'ADMIN'
    );
  ELSIF TG_OP = 'UPDATE' AND OLD.status = 'PENDING' AND NEW.status <> 'PENDING' THEN
    PERFORM portal_notify(
      NEW.community_id,
      'mutual:redeem-result:' || NEW.id,
      CASE NEW.status WHEN 'APPROVED' THEN '互助时长兑换已通过' ELSE '互助时长兑换未通过' END,
      '/resident/mutual',
      'RESIDENT',
      NEW.account_id
    );
  END IF;
  RETURN NEW;
END;
$$;

CREATE TRIGGER notify_mutual_redemption_trigger
  AFTER INSERT OR UPDATE OF status ON mutual_redemption
  FOR EACH ROW EXECUTE FUNCTION notify_mutual_redemption();
