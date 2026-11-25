CREATE TABLE utility_reminder_batch_draft (
  actor_id bigint NOT NULL REFERENCES portal_account,
  request_key uuid NOT NULL,
  account_id bigint NOT NULL REFERENCES utility_account,
  reminder_id bigint NOT NULL UNIQUE REFERENCES utility_manual_reminder,
  created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (actor_id, request_key, account_id)
);

CREATE INDEX repair_event_stage_lookup
  ON repair_event(order_id,to_status,occurred_at DESC,id DESC)
  WHERE from_status IS DISTINCT FROM to_status;
