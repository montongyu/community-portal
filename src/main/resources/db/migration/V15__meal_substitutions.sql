ALTER TABLE meal_order ADD COLUMN revision integer NOT NULL DEFAULT 1;

CREATE FUNCTION advance_meal_order_revision() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  NEW.revision := OLD.revision + 1;
  RETURN NEW;
END;
$$;

CREATE TRIGGER meal_order_revision BEFORE UPDATE ON meal_order
  FOR EACH ROW EXECUTE FUNCTION advance_meal_order_revision();

CREATE TABLE meal_substitution (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  order_id bigint NOT NULL REFERENCES meal_order,
  order_revision integer NOT NULL,
  original_variant_id bigint NOT NULL REFERENCES meal_variant,
  replacement_variant_id bigint NOT NULL REFERENCES meal_variant,
  original_line jsonb NOT NULL,
  replacement_line jsonb NOT NULL,
  price_difference numeric(12,2) NOT NULL CHECK (price_difference = 0),
  proposed_by bigint NOT NULL REFERENCES portal_account,
  proposed_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  decision varchar(12) NOT NULL DEFAULT 'PENDING' CHECK (decision IN ('PENDING', 'ACCEPTED', 'REJECTED')),
  decided_by bigint REFERENCES portal_account,
  decided_at timestamptz,
  CHECK (original_variant_id <> replacement_variant_id),
  CHECK ((decision = 'PENDING' AND decided_by IS NULL AND decided_at IS NULL)
    OR (decision <> 'PENDING' AND decided_by IS NOT NULL AND decided_at IS NOT NULL))
);

CREATE UNIQUE INDEX meal_substitution_pending ON meal_substitution (order_id) WHERE decision = 'PENDING';
CREATE INDEX meal_substitution_history ON meal_substitution (order_id, id DESC);

ALTER TABLE portal_message
  DROP CONSTRAINT portal_message_source_check,
  ADD COLUMN meal_substitution_id bigint REFERENCES meal_substitution,
  ADD UNIQUE (meal_substitution_id, recipient_id),
  ADD CONSTRAINT portal_message_source_check CHECK (
    (kind = 'BILL_DUE' AND bill_id IS NOT NULL AND bill_version IS NOT NULL
      AND reminder_offset IS NOT NULL AND scheduled_for IS NOT NULL
      AND manual_reminder_id IS NULL AND manual_dispatch_id IS NULL AND meal_substitution_id IS NULL)
    OR (kind = 'UTILITY_MANUAL' AND manual_reminder_id IS NOT NULL AND manual_dispatch_id IS NOT NULL
      AND bill_id IS NULL AND bill_version IS NULL AND reminder_offset IS NULL AND scheduled_for IS NULL
      AND invalidated_at IS NULL AND meal_substitution_id IS NULL)
    OR (kind = 'MEAL_SUBSTITUTION' AND meal_substitution_id IS NOT NULL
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
            AND category IN ('SERVICE_ABSENT', 'ISSUE_UNRESOLVED', 'QUOTE_DISPUTE'))
         OR (source = 'RECURRING' AND recurring_occurrence_id IS NOT NULL
            AND category = 'GENERATION_FAILED'))
    AND ((source = 'UTILITY_MANUAL') = (utility_account_id IS NOT NULL))
    AND ((source = 'RECURRING') = (source_context IS NOT NULL))
    AND (related_account_id IS NULL OR source = 'PET')
  );
