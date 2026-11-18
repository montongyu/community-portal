CREATE TABLE incident_case (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  community_id bigint NOT NULL REFERENCES community,
  source varchar(24) NOT NULL CHECK (source = 'UTILITY_MANUAL'),
  manual_reminder_id bigint NOT NULL UNIQUE REFERENCES utility_manual_reminder,
  utility_account_id bigint NOT NULL REFERENCES utility_account,
  category varchar(24) NOT NULL CHECK (category IN ('OUTAGE_CHECK', 'DISPUTE', 'ASSISTANCE', 'OTHER')),
  detected_at timestamptz NOT NULL,
  description varchar(1000) NOT NULL CHECK (btrim(description) <> ''),
  severity varchar(12) NOT NULL CHECK (severity IN ('LOW', 'NORMAL', 'HIGH', 'URGENT')),
  status varchar(20) NOT NULL CHECK (status IN
    ('PENDING', 'PROCESSING', 'WAITING_RESIDENT', 'WAITING_PARTNER', 'RESOLVED', 'CLOSED')),
  handler_id bigint REFERENCES portal_account,
  created_by bigint NOT NULL REFERENCES portal_account,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  todo varchar(800) NOT NULL DEFAULT '',
  result varchar(800) NOT NULL DEFAULT '',
  revision integer NOT NULL DEFAULT 0 CHECK (revision >= 0),
  attachment_key uuid UNIQUE,
  attachment_type varchar(16) CHECK (attachment_type IN ('image/jpeg', 'image/png')),
  CHECK ((attachment_key IS NULL) = (attachment_type IS NULL)),
  CHECK ((status = 'PENDING') = (handler_id IS NULL))
);

CREATE INDEX incident_case_community_time ON incident_case (community_id, detected_at DESC);

CREATE TABLE incident_event (
  incident_id bigint NOT NULL REFERENCES incident_case,
  revision integer NOT NULL CHECK (revision >= 0),
  action varchar(20) NOT NULL CHECK (action IN
    ('CREATE', 'ASSIGN', 'TRANSFER', 'CHECK', 'CONTACT', 'WAIT_RESIDENT', 'WAIT_PARTNER',
     'RESUME', 'FEEDBACK', 'SOLVE', 'FOLLOW_UP', 'CLOSE', 'REOPEN')),
  actor_id bigint NOT NULL REFERENCES portal_account,
  happened_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  old_status varchar(20),
  new_status varchar(20) NOT NULL,
  old_handler_id bigint REFERENCES portal_account,
  new_handler_id bigint REFERENCES portal_account,
  public_note varchar(800) NOT NULL,
  internal_note varchar(1000) NOT NULL,
  feedback_outcome varchar(16) CHECK (feedback_outcome IN ('CONFIRMED', 'STILL_PRESENT')),
  PRIMARY KEY (incident_id, revision),
  CHECK ((action = 'FEEDBACK') = (feedback_outcome IS NOT NULL))
);
