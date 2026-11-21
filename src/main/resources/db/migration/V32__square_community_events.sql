CREATE TABLE square_event (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  community_id bigint NOT NULL REFERENCES community,
  name varchar(100) NOT NULL CHECK (btrim(name) <> ''),
  description varchar(1500) NOT NULL CHECK (btrim(description) <> ''),
  location varchar(160) NOT NULL CHECK (btrim(location) <> ''),
  starts_at timestamptz NOT NULL,
  ends_at timestamptz NOT NULL CHECK (ends_at > starts_at),
  capacity integer CHECK (capacity > 0),
  created_by bigint NOT NULL REFERENCES portal_account,
  created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  cancelled_at timestamptz
);
CREATE INDEX square_event_community_time ON square_event (community_id, starts_at, id);

CREATE TABLE square_event_signup (
  event_id bigint NOT NULL REFERENCES square_event,
  resident_id bigint NOT NULL REFERENCES portal_account,
  signed_at timestamptz NOT NULL,
  withdrawn_at timestamptz,
  PRIMARY KEY (event_id, resident_id),
  CHECK (withdrawn_at IS NULL OR withdrawn_at >= signed_at)
);
CREATE INDEX square_event_active_signup ON square_event_signup (event_id) WHERE withdrawn_at IS NULL;
