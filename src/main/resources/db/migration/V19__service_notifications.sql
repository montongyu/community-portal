CREATE TABLE service_notice_rollout (
  singleton boolean PRIMARY KEY DEFAULT true CHECK (singleton),
  started_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
INSERT INTO service_notice_rollout DEFAULT VALUES;

CREATE TABLE service_notice (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  kind varchar(24) NOT NULL,
  origin_id bigint NOT NULL,
  community_id bigint NOT NULL REFERENCES community,
  household_id bigint REFERENCES household,
  item_id bigint REFERENCES household_item,
  area varchar(20) NOT NULL CHECK (area IN ('MEAL','PET_CARE','CONVENIENCE')),
  creator_id bigint NOT NULL REFERENCES portal_account,
  generated_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  UNIQUE (kind, origin_id),
  CHECK (kind IN ('PET_RESCHEDULE','RECURRING_CHANGE','PET_CANCEL','REPAIR_QUOTE','FOLLOW_UP'))
);

-- This view resolves current business state at both delivery and read time.
CREATE VIEW service_notice_source AS
SELECT 'PET_RESCHEDULE'::varchar AS kind, q.id AS origin_id, t.community_id, t.household_id,
  t.pet_id AS item_id, 'PET_CARE'::varchar AS area, t.publisher_id AS creator_id,
  t.id AS pet_id, NULL::bigint AS meal_id, NULL::bigint AS repair_id, NULL::bigint AS plan_id,
  NULL::date AS occurrence_date, NULL::bigint AS incident_id, false AS cancelled, q.decided_at AS happened_at
FROM pet_reschedule q JOIN pet_task t ON t.id = q.task_id JOIN pet_agreement a ON a.task_id = t.id
WHERE q.decision = 'ACCEPTED' AND a.version = q.version_no + 1 AND t.state <> 'TERMINATED'
UNION ALL
SELECT 'RECURRING_CHANGE', q.id, p.community_id, p.household_id, p.item_id,
  CASE WHEN p.kind = 'PET' THEN 'PET_CARE' ELSE 'MEAL' END, p.created_by,
  o.pet_task_id, o.meal_order_id, NULL, p.id, o.original_date, NULL,
  q.kind IN ('CANCEL','PAUSE'), q.decided_at
FROM recurring_change q JOIN recurring_occurrence o ON o.id = q.occurrence_id
  JOIN recurring_plan p ON p.id = o.plan_id
  LEFT JOIN pet_task t ON t.id = o.pet_task_id LEFT JOIN meal_order m ON m.id = o.meal_order_id
WHERE q.decision = 'APPLIED'
  AND q.id = (SELECT max(last.id) FROM recurring_change last WHERE last.occurrence_id = o.id AND last.decision = 'APPLIED')
  AND ((q.kind IN ('CANCEL','PAUSE') AND o.state IN ('CANCELLED','PAUSED')) OR
       (q.kind = 'RESCHEDULE' AND o.state IN ('PLANNED','GENERATED')
         AND t.state IS DISTINCT FROM 'TERMINATED' AND m.status IS DISTINCT FROM 'CANCELLED'))
UNION ALL
SELECT 'PET_CANCEL', e.id, t.community_id, t.household_id, t.pet_id, 'PET_CARE', t.publisher_id,
  t.id, NULL, NULL, NULL, NULL, NULL, true, e.occurred_at
FROM pet_event e JOIN pet_task t ON t.id = e.task_id
WHERE t.state = 'TERMINATED' AND e.note LIKE '任务终止：%'
UNION ALL
SELECT 'REPAIR_QUOTE', q.id, t.community_id, b.household_id, b.item_id, 'CONVENIENCE', t.reporter_account_id,
  NULL, NULL, t.id, NULL, NULL, NULL, false, q.proposed_at
FROM repair_quote q JOIN repair_order t ON t.id = q.order_id JOIN repair_booking b ON b.order_id = t.id
WHERE q.decision IS NULL AND t.status = 'ASSIGNED' AND t.facility_id IS NULL
UNION ALL
SELECT 'FOLLOW_UP', c.id, c.community_id, COALESCE(t.household_id,m.household_id),
  COALESCE(t.pet_id,m.diner_id), CASE WHEN c.source = 'PET' THEN 'PET_CARE' ELSE 'MEAL' END,
  COALESCE(t.publisher_id,m.created_by), t.id, m.id, NULL, NULL, NULL, c.id, false, c.created_at
FROM incident_case c LEFT JOIN pet_task t ON t.id = c.pet_task_id
  LEFT JOIN pet_agreement a ON a.task_id = t.id LEFT JOIN meal_order m ON m.id = c.meal_order_id
WHERE c.status NOT IN ('RESOLVED','CLOSED') AND
  ((c.source = 'PET' AND c.category = 'CARER_ABSENT' AND t.state = 'CONFIRMED' AND a.starts_at <= c.detected_at) OR
   (c.source = 'MEAL' AND c.category = 'MEAL_LATE'
     AND ((m.mode = 'DINE_IN' AND m.status = 'READY') OR
          (m.mode = 'DELIVERY' AND m.status IN ('READY','PICKED_UP','IN_TRANSIT')))));

ALTER TABLE portal_message ADD COLUMN service_notice_id bigint REFERENCES service_notice,
  ADD UNIQUE (service_notice_id, recipient_id);

ALTER TABLE portal_message DROP CONSTRAINT portal_message_source_check,
ADD CONSTRAINT portal_message_source_check CHECK (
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
      AND meal_substitution_id IS NULL AND repair_assignment_id IS NULL));

ALTER TABLE incident_case DROP CONSTRAINT incident_case_source_record,
  ADD CONSTRAINT incident_case_source_record CHECK (
    num_nonnulls(manual_reminder_id, meal_order_id, pet_task_id, repair_order_id, recurring_occurrence_id) = 1
    AND ((source = 'UTILITY_MANUAL' AND manual_reminder_id IS NOT NULL
            AND category IN ('OUTAGE_CHECK', 'DISPUTE', 'ASSISTANCE', 'OTHER'))
         OR (source = 'MEAL' AND meal_order_id IS NOT NULL
            AND category IN ('NO_RECIPIENT', 'DELIVERY_FAILED', 'SOLD_OUT', 'MEAL_LATE'))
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
