CREATE TABLE utility_manual_reminder (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  utility_account_id bigint NOT NULL REFERENCES utility_account,
  category varchar(16) NOT NULL CHECK (category IN ('LOW_BALANCE', 'OUTAGE_CHECK', 'OTHER')),
  reason varchar(120) NOT NULL CHECK (btrim(reason) <> ''),
  note varchar(600) NOT NULL,
  information_at timestamptz NOT NULL,
  source varchar(400) NOT NULL CHECK (btrim(source) <> ''),
  balance numeric(12, 2),
  balance_at timestamptz,
  balance_source varchar(400),
  status varchar(16) NOT NULL CHECK (status IN ('OPEN', 'CHECK', 'FOLLOW_UP', 'RESOLVED')),
  handler_id bigint NOT NULL REFERENCES portal_account,
  created_by bigint NOT NULL REFERENCES portal_account,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  CHECK ((balance IS NULL AND balance_at IS NULL AND balance_source IS NULL)
      OR (balance IS NOT NULL AND balance_at IS NOT NULL AND balance_source IS NOT NULL
          AND btrim(balance_source) <> ''))
);

CREATE INDEX utility_manual_reminder_account ON utility_manual_reminder (utility_account_id, id DESC);

CREATE TABLE utility_manual_dispatch (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  reminder_id bigint NOT NULL REFERENCES utility_manual_reminder,
  sent_by bigint NOT NULL REFERENCES portal_account,
  sent_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  eligible_count integer NOT NULL CHECK (eligible_count >= 0),
  UNIQUE (reminder_id, id)
);

ALTER TABLE portal_message
  DROP CONSTRAINT portal_message_kind_check,
  ALTER COLUMN bill_id DROP NOT NULL,
  ALTER COLUMN bill_version DROP NOT NULL,
  ALTER COLUMN reminder_offset DROP NOT NULL,
  ALTER COLUMN scheduled_for DROP NOT NULL,
  ADD COLUMN manual_reminder_id bigint,
  ADD COLUMN manual_dispatch_id bigint,
  ADD FOREIGN KEY (manual_reminder_id, manual_dispatch_id)
    REFERENCES utility_manual_dispatch (reminder_id, id),
  ADD UNIQUE (manual_reminder_id, recipient_id),
  ADD CONSTRAINT portal_message_source_check CHECK (
    (kind = 'BILL_DUE' AND bill_id IS NOT NULL AND bill_version IS NOT NULL
      AND reminder_offset IS NOT NULL AND scheduled_for IS NOT NULL
      AND manual_reminder_id IS NULL AND manual_dispatch_id IS NULL)
    OR (kind = 'UTILITY_MANUAL' AND manual_reminder_id IS NOT NULL AND manual_dispatch_id IS NOT NULL
      AND bill_id IS NULL AND bill_version IS NULL AND reminder_offset IS NULL AND scheduled_for IS NULL
      AND invalidated_at IS NULL));

CREATE TABLE utility_manual_feedback (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  message_id bigint NOT NULL REFERENCES portal_message,
  outcome varchar(12) NOT NULL CHECK (outcome IN ('HANDLED', 'MISMATCH', 'HELP')),
  note varchar(600) NOT NULL CHECK (btrim(note) <> ''),
  submitted_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  UNIQUE (message_id, outcome, note)
);

CREATE TABLE utility_manual_check (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  reminder_id bigint NOT NULL REFERENCES utility_manual_reminder,
  status varchar(16) NOT NULL CHECK (status IN ('OPEN', 'CHECK', 'FOLLOW_UP', 'RESOLVED')),
  basis varchar(400) NOT NULL CHECK (btrim(basis) <> ''),
  note varchar(600) NOT NULL CHECK (btrim(note) <> ''),
  result varchar(400) NOT NULL CHECK (btrim(result) <> ''),
  handler_id bigint NOT NULL REFERENCES portal_account,
  recorded_by bigint NOT NULL REFERENCES portal_account,
  recorded_at timestamptz NOT NULL DEFAULT clock_timestamp()
);

CREATE INDEX utility_manual_check_reminder ON utility_manual_check (reminder_id, id DESC);
