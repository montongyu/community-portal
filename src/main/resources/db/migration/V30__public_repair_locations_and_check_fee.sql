ALTER TABLE repair_order DROP CONSTRAINT repair_order_facility_category,
  ADD CONSTRAINT repair_order_facility_category CHECK (
    facility_id IS NULL OR service_category NOT IN ('WATER_DELIVERY', 'PRIVATE_DRAINAGE')
  ),
  ADD CONSTRAINT repair_order_public_location CHECK (
    facility_id IS NOT NULL OR service_category NOT IN ('LIGHTING', 'DRAINAGE')
    OR btrim(location_details) <> ''
  );

CREATE TABLE repair_service_settings (
  community_id bigint PRIMARY KEY REFERENCES community,
  check_fee numeric(10,2) NOT NULL CHECK (check_fee >= 0),
  updated_by bigint NOT NULL REFERENCES portal_account,
  updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX repair_public_location_lookup
  ON repair_order (community_id, service_category, lower(btrim(location_details)))
  WHERE service_category IN ('LIGHTING', 'DRAINAGE');

-- Public work orders may now omit a facility without becoming private bookings.
CREATE OR REPLACE VIEW service_notice_source AS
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
WHERE q.decision IS NULL AND t.status = 'ASSIGNED' AND t.service_category IN ('WATER_DELIVERY','PRIVATE_DRAINAGE')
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
