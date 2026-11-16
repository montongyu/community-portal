CREATE TABLE repair_facility (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  community_id bigint NOT NULL REFERENCES community,
  code varchar(40) NOT NULL,
  location varchar(160) NOT NULL,
  service_category varchar(40) NOT NULL,
  UNIQUE (community_id, code),
  UNIQUE (community_id, id)
);

CREATE TABLE repair_partner (
  community_id bigint NOT NULL REFERENCES community,
  account_id bigint NOT NULL REFERENCES portal_account,
  service_category varchar(40) NOT NULL,
  active boolean NOT NULL DEFAULT true,
  PRIMARY KEY (community_id, account_id, service_category)
);

CREATE TABLE repair_order (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  community_id bigint NOT NULL REFERENCES community,
  reporter_account_id bigint NOT NULL REFERENCES portal_account,
  facility_id bigint NOT NULL,
  service_category varchar(40) NOT NULL,
  location_details varchar(160) NOT NULL,
  description varchar(1200) NOT NULL,
  status varchar(32) NOT NULL CHECK (status IN
    ('SUBMITTED', 'ACCEPTED', 'ASSIGNED', 'AWAITING_INSPECTION', 'COMPLETED')),
  assignee_account_id bigint,
  created_at timestamptz NOT NULL,
  updated_at timestamptz NOT NULL,
  version bigint NOT NULL,
  FOREIGN KEY (community_id, facility_id) REFERENCES repair_facility (community_id, id),
  FOREIGN KEY (community_id, assignee_account_id, service_category)
    REFERENCES repair_partner (community_id, account_id, service_category),
  CHECK ((status IN ('SUBMITTED', 'ACCEPTED')) = (assignee_account_id IS NULL))
);

CREATE TABLE repair_event (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  order_id bigint NOT NULL REFERENCES repair_order,
  from_status varchar(32),
  to_status varchar(32) NOT NULL,
  actor_account_id bigint NOT NULL REFERENCES portal_account,
  actor_role varchar(24) NOT NULL,
  note varchar(1200) NOT NULL,
  occurred_at timestamptz NOT NULL
);

CREATE TABLE repair_photo (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  order_id bigint NOT NULL REFERENCES repair_order,
  storage_key uuid NOT NULL UNIQUE,
  media_type varchar(32) NOT NULL CHECK (media_type IN ('image/jpeg', 'image/png')),
  purpose varchar(8) NOT NULL CHECK (purpose IN ('REPORT', 'RESULT')),
  UNIQUE (order_id, purpose)
);

CREATE INDEX repair_order_community_queue ON repair_order (community_id, id DESC);
CREATE INDEX repair_order_reporter ON repair_order (community_id, reporter_account_id, id DESC);
CREATE INDEX repair_order_assignee ON repair_order (community_id, assignee_account_id, id DESC);
CREATE INDEX repair_event_order ON repair_event (order_id, id);
