CREATE TABLE utility_bill (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  utility_account_id bigint NOT NULL REFERENCES utility_account,
  period_start date NOT NULL,
  period_end date NOT NULL,
  CONSTRAINT utility_bill_account_period UNIQUE (utility_account_id, period_start, period_end),
  CHECK (period_start <= period_end)
);

CREATE TABLE utility_bill_version (
  bill_id bigint NOT NULL REFERENCES utility_bill,
  version_no integer NOT NULL CHECK (version_no > 0),
  amount_due numeric(12, 2) NOT NULL CHECK (amount_due >= 0),
  due_date date,
  source varchar(400) NOT NULL CHECK (btrim(source) <> ''),
  sample boolean NOT NULL,
  correction_reason varchar(400),
  needs_recheck boolean NOT NULL DEFAULT false,
  recorded_by bigint NOT NULL REFERENCES portal_account,
  recorded_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (bill_id, version_no),
  CHECK ((version_no = 1 AND correction_reason IS NULL AND NOT needs_recheck)
      OR (version_no > 1 AND correction_reason IS NOT NULL AND btrim(correction_reason) <> ''))
);

CREATE TABLE utility_payment_feedback (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  bill_id bigint NOT NULL,
  version_no integer NOT NULL,
  paid_at timestamptz NOT NULL,
  reported_amount numeric(12, 2) NOT NULL CHECK (reported_amount > 0),
  note varchar(400) NOT NULL DEFAULT '',
  receipt_key uuid UNIQUE,
  receipt_type varchar(16) CHECK (receipt_type IN ('image/jpeg', 'image/png')),
  submitted_by bigint NOT NULL REFERENCES portal_account,
  submitted_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  decision varchar(12) CHECK (decision IN ('CONFIRMED', 'RETURNED')),
  review_basis varchar(400),
  reviewed_by bigint REFERENCES portal_account,
  reviewed_at timestamptz,
  FOREIGN KEY (bill_id, version_no) REFERENCES utility_bill_version,
  CHECK ((receipt_key IS NULL) = (receipt_type IS NULL)),
  CHECK ((decision IS NULL AND review_basis IS NULL AND reviewed_by IS NULL AND reviewed_at IS NULL)
      OR (decision IS NOT NULL AND review_basis IS NOT NULL AND btrim(review_basis) <> ''
          AND reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL))
);

CREATE UNIQUE INDEX utility_payment_one_pending_per_version
  ON utility_payment_feedback (bill_id, version_no) WHERE decision IS NULL;
CREATE INDEX utility_payment_version_history
  ON utility_payment_feedback (bill_id, version_no, id DESC);

CREATE TABLE utility_bill_issue (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  bill_id bigint NOT NULL,
  version_no integer NOT NULL,
  note varchar(400) NOT NULL CHECK (btrim(note) <> ''),
  reported_by bigint NOT NULL REFERENCES portal_account,
  reported_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (bill_id, version_no) REFERENCES utility_bill_version,
  UNIQUE (bill_id, version_no, reported_by, note)
);
