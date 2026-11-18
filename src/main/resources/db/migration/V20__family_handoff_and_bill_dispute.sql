ALTER TABLE utility_bill_issue ADD UNIQUE (id, bill_id, version_no);

ALTER TABLE incident_case DROP CONSTRAINT incident_case_source_record,
  ADD COLUMN utility_bill_issue_id bigint,
  ADD COLUMN utility_bill_id bigint,
  ADD COLUMN utility_bill_version integer,
  ADD FOREIGN KEY (utility_bill_issue_id, utility_bill_id, utility_bill_version)
    REFERENCES utility_bill_issue (id, bill_id, version_no) MATCH FULL,
  ADD UNIQUE (utility_bill_issue_id),
  ADD CONSTRAINT incident_case_source_record CHECK (
    num_nonnulls(manual_reminder_id, meal_order_id, pet_task_id, repair_order_id,
                 recurring_occurrence_id, utility_bill_issue_id) = 1
    AND ((source = 'UTILITY_MANUAL' AND manual_reminder_id IS NOT NULL
            AND category IN ('OUTAGE_CHECK', 'DISPUTE', 'ASSISTANCE', 'OTHER'))
         OR (source = 'UTILITY_BILL' AND utility_bill_issue_id IS NOT NULL AND category = 'BILL_DISPUTE')
         OR (source = 'MEAL' AND meal_order_id IS NOT NULL
            AND category IN ('NO_RECIPIENT', 'DELIVERY_FAILED', 'SOLD_OUT', 'MEAL_LATE'))
         OR (source = 'PET' AND pet_task_id IS NOT NULL
            AND category IN ('SUPPLIES_LOW', 'CARER_ABSENT', 'CARE_ISSUE'))
         OR (source = 'REPAIR' AND repair_order_id IS NOT NULL
            AND category IN ('SERVICE_ABSENT', 'ISSUE_UNRESOLVED', 'QUOTE_DISPUTE', 'REPAIR_COMPLAINT', 'REPAIR_REWORK', 'PARTNER_UNAVAILABLE'))
         OR (source = 'RECURRING' AND recurring_occurrence_id IS NOT NULL AND category = 'GENERATION_FAILED'))
    AND ((source IN ('UTILITY_MANUAL','UTILITY_BILL')) = (utility_account_id IS NOT NULL))
    AND ((source = 'RECURRING') = (source_context IS NOT NULL))
    AND (related_account_id IS NULL OR source = 'PET')
  );

CREATE TABLE family_service_handoff (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  household_id bigint NOT NULL REFERENCES household,
  grant_id bigint NOT NULL REFERENCES family_grant,
  previous_id bigint NOT NULL REFERENCES portal_account,
  receiver_id bigint NOT NULL REFERENCES portal_account,
  kind varchar(12) NOT NULL CHECK (kind IN ('MEAL','PET','REPAIR','PLAN','BILL')),
  original_id bigint NOT NULL,
  todo varchar(400) NOT NULL,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  claimed_by bigint REFERENCES portal_account,
  claimed_at timestamptz,
  completed_by bigint REFERENCES portal_account,
  completed_at timestamptz,
  result varchar(800),
  CHECK ((claimed_at IS NULL) = (claimed_by IS NULL)),
  CHECK ((completed_at IS NULL) = (completed_by IS NULL) AND (completed_at IS NULL) = (result IS NULL)),
  CHECK (completed_at IS NULL OR claimed_at IS NOT NULL),
  UNIQUE (grant_id, kind, original_id)
);
CREATE UNIQUE INDEX family_service_handoff_open ON family_service_handoff (household_id, kind, original_id)
  WHERE completed_at IS NULL;
CREATE INDEX family_service_handoff_household ON family_service_handoff (household_id, id DESC);
