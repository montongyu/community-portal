CREATE TABLE portal_message (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  recipient_id bigint NOT NULL REFERENCES portal_account,
  kind varchar(24) NOT NULL CHECK (kind = 'BILL_DUE'),
  bill_id bigint NOT NULL,
  bill_version integer NOT NULL,
  reminder_offset smallint NOT NULL CHECK (reminder_offset BETWEEN -366 AND 366),
  scheduled_for date NOT NULL,
  generated_at timestamptz NOT NULL DEFAULT statement_timestamp(),
  delivered_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  read_at timestamptz,
  invalidated_at timestamptz,
  FOREIGN KEY (bill_id, bill_version) REFERENCES utility_bill_version (bill_id, version_no),
  UNIQUE (bill_id, bill_version, recipient_id, reminder_offset)
);

CREATE INDEX portal_message_inbox ON portal_message (recipient_id, delivered_at DESC, id DESC);
