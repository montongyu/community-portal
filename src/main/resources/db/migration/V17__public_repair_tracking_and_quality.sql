ALTER TABLE repair_order ADD UNIQUE (community_id, id);

CREATE TABLE repair_public_merge (
  original_id bigint PRIMARY KEY,
  primary_id bigint NOT NULL,
  community_id bigint NOT NULL REFERENCES community,
  reason varchar(500) NOT NULL,
  merged_by bigint NOT NULL REFERENCES portal_account,
  merged_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  CHECK (original_id <> primary_id),
  FOREIGN KEY (community_id, original_id) REFERENCES repair_order (community_id, id),
  FOREIGN KEY (community_id, primary_id) REFERENCES repair_order (community_id, id)
);
CREATE INDEX repair_public_merge_primary ON repair_public_merge (primary_id);

CREATE TABLE repair_public_follow (
  order_id bigint NOT NULL REFERENCES repair_order,
  resident_id bigint NOT NULL REFERENCES portal_account,
  followed_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  PRIMARY KEY (order_id, resident_id)
);

CREATE TABLE repair_public_note (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  order_id bigint NOT NULL REFERENCES repair_order,
  resident_id bigint NOT NULL REFERENCES portal_account,
  note varchar(600) NOT NULL,
  added_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX repair_public_note_order ON repair_public_note (order_id, id);

ALTER TABLE repair_feedback ADD COLUMN conclusion varchar(16)
  CHECK (conclusion IN ('CONFIRMED', 'UNSUBSTANTIATED'));
ALTER TABLE repair_feedback ADD CHECK (conclusion IS NULL OR (kind <> 'REVIEW' AND responded_at IS NOT NULL));

CREATE TABLE repair_assignment (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  order_id bigint NOT NULL REFERENCES repair_order,
  round_no integer NOT NULL,
  assignee_id bigint NOT NULL REFERENCES portal_account,
  previous_id bigint REFERENCES portal_account,
  assigned_by bigint REFERENCES portal_account,
  assignment_note varchar(500) NOT NULL,
  assigned_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  CHECK (previous_id IS NULL OR (previous_id <> assignee_id AND assigned_by IS NOT NULL))
);

INSERT INTO repair_assignment (order_id, round_no, assignee_id, assignment_note, assigned_at)
SELECT r.id, r.round_no, r.assignee_account_id, '迁移时登记现有派单关系',
  COALESCE((SELECT max(e.occurred_at) FROM repair_event e
    WHERE e.order_id = r.id AND e.from_status = 'ACCEPTED' AND e.to_status = 'ASSIGNED'), r.updated_at)
FROM repair_order r WHERE r.assignee_account_id IS NOT NULL;

CREATE INDEX repair_assignment_worker ON repair_assignment (assignee_id, assigned_at, order_id);

CREATE TABLE repair_quality_warning (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  community_id bigint NOT NULL,
  partner_id bigint NOT NULL,
  indicator varchar(24) NOT NULL CHECK (indicator IN ('LOW_RATINGS', 'PENDING_COMPLAINTS', 'CONFIRMED_COMPLAINTS', 'REWORK')),
  event_count integer NOT NULL,
  sample_size integer NOT NULL,
  feedback_people integer NOT NULL,
  evidence_key varchar(32) NOT NULL,
  window_days integer NOT NULL,
  event_threshold integer NOT NULL,
  handler_id bigint NOT NULL REFERENCES portal_account,
  status varchar(16) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','CHECKED','RECTIFYING','CLOSED')),
  revision integer NOT NULL DEFAULT 0,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  FOREIGN KEY (community_id, partner_id) REFERENCES repair_partner_profile (community_id, account_id),
  UNIQUE (community_id, partner_id, indicator, evidence_key)
);
CREATE UNIQUE INDEX repair_warning_open ON repair_quality_warning (community_id, partner_id, indicator) WHERE status <> 'CLOSED';
CREATE INDEX repair_warning_partner ON repair_quality_warning (community_id, partner_id, id DESC);

CREATE TABLE repair_warning_order (
  warning_id bigint NOT NULL REFERENCES repair_quality_warning,
  order_id bigint NOT NULL REFERENCES repair_order,
  PRIMARY KEY (warning_id, order_id)
);

CREATE TABLE repair_warning_event (
  warning_id bigint NOT NULL REFERENCES repair_quality_warning,
  revision integer NOT NULL,
  actor_id bigint NOT NULL REFERENCES portal_account,
  handler_id bigint NOT NULL REFERENCES portal_account,
  action varchar(16) NOT NULL CHECK (action IN ('CHECK','RECTIFY','FOLLOW_UP','CLOSE','TRANSFER','APPEAL')),
  note varchar(1000) NOT NULL,
  happened_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  PRIMARY KEY (warning_id, revision)
);

ALTER TABLE portal_message
  DROP CONSTRAINT portal_message_source_check,
  ADD COLUMN repair_assignment_id bigint REFERENCES repair_assignment,
  ADD UNIQUE (repair_assignment_id, recipient_id),
  ADD CONSTRAINT portal_message_source_check CHECK (
    (kind = 'BILL_DUE' AND bill_id IS NOT NULL AND bill_version IS NOT NULL
      AND reminder_offset IS NOT NULL AND scheduled_for IS NOT NULL
      AND manual_reminder_id IS NULL AND manual_dispatch_id IS NULL
      AND meal_substitution_id IS NULL AND repair_assignment_id IS NULL)
    OR (kind = 'UTILITY_MANUAL' AND manual_reminder_id IS NOT NULL AND manual_dispatch_id IS NOT NULL
      AND bill_id IS NULL AND bill_version IS NULL AND reminder_offset IS NULL AND scheduled_for IS NULL
      AND invalidated_at IS NULL AND meal_substitution_id IS NULL AND repair_assignment_id IS NULL)
    OR (kind = 'MEAL_SUBSTITUTION' AND meal_substitution_id IS NOT NULL AND repair_assignment_id IS NULL
      AND bill_id IS NULL AND bill_version IS NULL AND reminder_offset IS NULL AND scheduled_for IS NULL
      AND manual_reminder_id IS NULL AND manual_dispatch_id IS NULL AND invalidated_at IS NULL)
    OR (kind = 'REPAIR_HANDOFF' AND repair_assignment_id IS NOT NULL AND meal_substitution_id IS NULL
      AND bill_id IS NULL AND bill_version IS NULL AND reminder_offset IS NULL AND scheduled_for IS NULL
      AND manual_reminder_id IS NULL AND manual_dispatch_id IS NULL AND invalidated_at IS NULL));

ALTER TABLE incident_case DROP CONSTRAINT incident_case_source_record,
  ADD CONSTRAINT incident_case_source_record CHECK (
    num_nonnulls(manual_reminder_id, meal_order_id, pet_task_id, repair_order_id, recurring_occurrence_id) = 1
    AND ((source = 'UTILITY_MANUAL' AND manual_reminder_id IS NOT NULL
            AND category IN ('OUTAGE_CHECK', 'DISPUTE', 'ASSISTANCE', 'OTHER'))
         OR (source = 'MEAL' AND meal_order_id IS NOT NULL
            AND category IN ('NO_RECIPIENT', 'DELIVERY_FAILED', 'SOLD_OUT'))
         OR (source = 'PET' AND pet_task_id IS NOT NULL
            AND category IN ('SUPPLIES_LOW', 'CARER_ABSENT', 'CARE_ISSUE'))
         OR (source = 'REPAIR' AND repair_order_id IS NOT NULL
            AND category IN ('SERVICE_ABSENT', 'ISSUE_UNRESOLVED', 'QUOTE_DISPUTE', 'REPAIR_COMPLAINT', 'REPAIR_REWORK', 'PARTNER_UNAVAILABLE'))
         OR (source = 'RECURRING' AND recurring_occurrence_id IS NOT NULL
            AND category = 'GENERATION_FAILED'))
    AND ((source = 'UTILITY_MANUAL') = (utility_account_id IS NOT NULL))
    AND ((source = 'RECURRING') = (source_context IS NOT NULL))
    AND (related_account_id IS NULL OR source = 'PET')
  );
