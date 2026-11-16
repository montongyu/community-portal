ALTER TABLE repair_order
  ALTER COLUMN facility_id DROP NOT NULL,
  ADD COLUMN impact_scope varchar(250) NOT NULL DEFAULT '',
  ADD COLUMN round_no integer NOT NULL DEFAULT 1 CHECK (round_no > 0),
  ADD CONSTRAINT repair_order_facility_category CHECK (
    (facility_id IS NULL) = (service_category IN ('WATER_DELIVERY', 'PRIVATE_DRAINAGE'))
  );

ALTER TABLE repair_photo
  DROP CONSTRAINT repair_photo_order_id_purpose_key,
  ADD COLUMN round_no integer NOT NULL DEFAULT 1 CHECK (round_no > 0),
  ADD UNIQUE (order_id, purpose, round_no);

ALTER TABLE repair_event ADD COLUMN action_label varchar(80);

CREATE TABLE repair_partner_profile (
  community_id bigint NOT NULL REFERENCES community,
  account_id bigint NOT NULL REFERENCES portal_account,
  organization varchar(120) NOT NULL DEFAULT '',
  contact varchar(80) NOT NULL DEFAULT '',
  coverage varchar(160) NOT NULL DEFAULT '',
  fee_notes varchar(400) NOT NULL DEFAULT '',
  status varchar(16) NOT NULL CHECK (status IN ('ACTIVE', 'SUSPENDED', 'TERMINATED')),
  available_from time(0),
  available_until time(0),
  PRIMARY KEY (community_id, account_id),
  CHECK ((available_from IS NULL AND available_until IS NULL) OR available_from < available_until),
  CHECK ((available_from IS NULL) = (available_until IS NULL))
);

INSERT INTO repair_partner_profile (community_id, account_id, status)
SELECT community_id, account_id, CASE WHEN bool_or(active) THEN 'ACTIVE' ELSE 'SUSPENDED' END
FROM repair_partner GROUP BY community_id, account_id;

CREATE TABLE repair_partner_change (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  community_id bigint NOT NULL,
  account_id bigint NOT NULL,
  actor_account_id bigint NOT NULL REFERENCES portal_account,
  status varchar(16) NOT NULL,
  note varchar(400) NOT NULL,
  occurred_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (community_id, account_id) REFERENCES repair_partner_profile
);

CREATE TABLE repair_booking (
  order_id bigint PRIMARY KEY REFERENCES repair_order,
  household_id bigint,
  item_id bigint,
  address varchar(250) NOT NULL,
  starts_at timestamptz NOT NULL,
  ends_at timestamptz NOT NULL CHECK (ends_at > starts_at),
  water_spec varchar(120),
  water_quantity integer CHECK (water_quantity BETWEEN 1 AND 99),
  exchange_bucket boolean NOT NULL DEFAULT false,
  started_round integer NOT NULL DEFAULT 0 CHECK (started_round >= 0),
  FOREIGN KEY (household_id, item_id) REFERENCES household_item (household_id, id) MATCH FULL,
  CHECK ((water_spec IS NULL) = (water_quantity IS NULL))
);

CREATE TABLE repair_quote (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  order_id bigint NOT NULL REFERENCES repair_order,
  round_no integer NOT NULL,
  kind varchar(16) NOT NULL CHECK (kind IN ('WATER', 'CHECK', 'ONSITE', 'PUBLIC', 'EXTRA')),
  amount numeric(10, 2) NOT NULL CHECK (amount >= 0),
  note varchar(400) NOT NULL,
  proposed_by bigint REFERENCES portal_account,
  proposed_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  decision varchar(12) CHECK (decision IN ('APPROVED', 'REJECTED')),
  decided_by bigint REFERENCES portal_account,
  decided_at timestamptz,
  CHECK ((decision IS NULL) = (decided_by IS NULL)),
  CHECK ((decision IS NULL) = (decided_at IS NULL))
);

CREATE UNIQUE INDEX repair_quote_one_pending ON repair_quote (order_id) WHERE decision IS NULL;
CREATE INDEX repair_quote_order ON repair_quote (order_id, id);

CREATE TABLE repair_feedback (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  order_id bigint NOT NULL REFERENCES repair_order,
  round_no integer NOT NULL,
  author_account_id bigint NOT NULL REFERENCES portal_account,
  assignee_account_id bigint REFERENCES portal_account,
  kind varchar(16) NOT NULL CHECK (kind IN ('REVIEW', 'COMPLAINT', 'REOPEN')),
  rating integer,
  note varchar(1200) NOT NULL,
  created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  superseded_at timestamptz,
  response varchar(1200),
  responded_by bigint REFERENCES portal_account,
  responded_at timestamptz,
  CHECK ((kind = 'REVIEW' AND rating BETWEEN 1 AND 5 AND rating IS NOT NULL)
    OR (kind <> 'REVIEW' AND rating IS NULL)),
  CHECK ((responded_at IS NULL) = (responded_by IS NULL)),
  CHECK ((responded_at IS NULL) = (response IS NULL))
);

CREATE UNIQUE INDEX repair_feedback_current_review
  ON repair_feedback (order_id, author_account_id)
  WHERE kind = 'REVIEW' AND superseded_at IS NULL;
CREATE UNIQUE INDEX repair_feedback_pending_reopen
  ON repair_feedback (order_id) WHERE kind = 'REOPEN' AND responded_at IS NULL;
CREATE INDEX repair_feedback_order ON repair_feedback (order_id, id);
