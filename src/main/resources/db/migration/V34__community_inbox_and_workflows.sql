
ALTER TABLE portal_message
  ADD COLUMN event_community_id bigint REFERENCES community,
  ADD COLUMN event_key varchar(130),
  ADD COLUMN event_title varchar(100),
  ADD COLUMN event_url varchar(250),
  ADD UNIQUE (event_community_id, event_key, recipient_id);
ALTER TABLE portal_message DROP CONSTRAINT portal_message_source_check,
  ADD CONSTRAINT portal_message_source_check CHECK (
    (num_nonnulls(event_community_id,event_key,event_title,event_url) = 0 AND (
(kind = 'BILL_DUE' AND service_notice_id IS NULL AND bill_id IS NOT NULL AND bill_version IS NOT NULL
      AND reminder_offset IS NOT NULL AND scheduled_for IS NOT NULL
      AND manual_reminder_id IS NULL AND manual_dispatch_id IS NULL
      AND meal_substitution_id IS NULL AND repair_assignment_id IS NULL)
    OR (kind = 'UTILITY_MANUAL' AND service_notice_id IS NULL AND manual_reminder_id IS NOT NULL AND manual_dispatch_id IS NOT NULL
      AND bill_id IS NULL AND bill_version IS NULL AND reminder_offset IS NULL AND scheduled_for IS NULL
      AND invalidated_at IS NULL AND meal_substitution_id IS NULL AND repair_assignment_id IS NULL)
    OR (kind = 'MEAL_SUBSTITUTION' AND service_notice_id IS NULL AND meal_substitution_id IS NOT NULL AND repair_assignment_id IS NULL
      AND bill_id IS NULL AND bill_version IS NULL AND reminder_offset IS NULL AND scheduled_for IS NULL
      AND manual_reminder_id IS NULL AND manual_dispatch_id IS NULL AND invalidated_at IS NULL)
    OR (kind = 'REPAIR_HANDOFF' AND service_notice_id IS NULL AND repair_assignment_id IS NOT NULL AND meal_substitution_id IS NULL
      AND bill_id IS NULL AND bill_version IS NULL AND reminder_offset IS NULL AND scheduled_for IS NULL
      AND manual_reminder_id IS NULL AND manual_dispatch_id IS NULL AND invalidated_at IS NULL)
    OR (kind = 'SERVICE_EVENT' AND service_notice_id IS NOT NULL
      AND bill_id IS NULL AND bill_version IS NULL AND reminder_offset IS NULL AND scheduled_for IS NULL
      AND manual_reminder_id IS NULL AND manual_dispatch_id IS NULL
      AND meal_substitution_id IS NULL AND repair_assignment_id IS NULL))) OR (
      kind = 'BUSINESS_EVENT' AND num_nonnulls(event_community_id,event_key,event_title,event_url) = 4
      AND num_nonnulls(bill_id,bill_version,reminder_offset,scheduled_for,manual_reminder_id,
        manual_dispatch_id,meal_substitution_id,repair_assignment_id,service_notice_id) = 0
    )
  );

ALTER TABLE pet_qualification_review DROP CONSTRAINT pet_qualification_review_account_id_fkey,
  ADD FOREIGN KEY (account_id) REFERENCES portal_account;
ALTER TABLE pet_qualification DROP CONSTRAINT pet_qualification_pkey,
  ADD PRIMARY KEY (account_id, community_id, pet_type);

-- Selection itself now establishes the agreement. Keep historical confirmation timestamps.
UPDATE pet_task SET state = 'CONFIRMED' WHERE state = 'SELECTED'
  AND EXISTS (SELECT 1 FROM pet_agreement a WHERE a.task_id = pet_task.id
    AND a.application_id = pet_task.selected_id);

CREATE TABLE pet_dispatch_refusal (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  task_id bigint NOT NULL REFERENCES pet_task,
  carer_id bigint NOT NULL REFERENCES portal_account,
  reason varchar(500) NOT NULL CHECK (btrim(reason) <> ''),
  submitted_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  reviewed_by bigint REFERENCES portal_account,
  reviewed_at timestamptz,
  decision varchar(12) CHECK (decision IN ('APPROVED','REJECTED')),
  review_note varchar(500),
  CHECK (num_nonnulls(reviewed_by,reviewed_at,decision,review_note) IN (0,4))
);
CREATE UNIQUE INDEX pet_one_pending_refusal ON pet_dispatch_refusal (task_id) WHERE decision IS NULL;

CREATE TABLE utility_link_request (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  community_id bigint NOT NULL REFERENCES community,
  household_id bigint NOT NULL REFERENCES household,
  requester_id bigint NOT NULL REFERENCES portal_account,
  kind varchar(12) NOT NULL CHECK (kind IN ('WATER','ELECTRICITY')),
  account_number varchar(80) NOT NULL CHECK (btrim(account_number) <> ''),
  address varchar(250) NOT NULL CHECK (btrim(address) <> ''),
  note varchar(500) NOT NULL DEFAULT '',
  previous_id bigint UNIQUE REFERENCES utility_link_request,
  submitted_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  status varchar(10) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','APPROVED','REJECTED')),
  reviewed_by bigint REFERENCES portal_account,
  reviewed_at timestamptz,
  review_note varchar(500),
  utility_id bigint REFERENCES utility_account,
  CHECK ((status = 'APPROVED') = (utility_id IS NOT NULL)),
  CHECK ((status = 'PENDING' AND num_nonnulls(reviewed_by,reviewed_at,review_note) = 0)
    OR (status <> 'PENDING' AND num_nonnulls(reviewed_by,reviewed_at,review_note) = 3)),
  CHECK (status <> 'REJECTED' OR btrim(review_note) <> '')
);
CREATE UNIQUE INDEX utility_link_one_pending ON utility_link_request
  (household_id, kind, account_number) WHERE status = 'PENDING';
CREATE INDEX utility_link_request_community ON utility_link_request (community_id,status,id DESC);
