ALTER TABLE incident_case
  DROP CONSTRAINT incident_case_source_check,
  DROP CONSTRAINT incident_case_category_check,
  ALTER COLUMN manual_reminder_id DROP NOT NULL,
  ALTER COLUMN utility_account_id DROP NOT NULL,
  ADD COLUMN meal_order_id bigint REFERENCES meal_order,
  ADD COLUMN pet_task_id bigint REFERENCES pet_task,
  ADD COLUMN repair_order_id bigint REFERENCES repair_order,
  ADD COLUMN recurring_occurrence_id bigint REFERENCES recurring_occurrence,
  ADD COLUMN source_context varchar(500),
  ADD COLUMN related_account_id bigint REFERENCES portal_account,
  ADD CONSTRAINT incident_case_source_record CHECK (
    num_nonnulls(manual_reminder_id, meal_order_id, pet_task_id, repair_order_id, recurring_occurrence_id) = 1
    AND ((source = 'UTILITY_MANUAL' AND manual_reminder_id IS NOT NULL
            AND category IN ('OUTAGE_CHECK', 'DISPUTE', 'ASSISTANCE', 'OTHER'))
         OR (source = 'MEAL' AND meal_order_id IS NOT NULL
            AND category IN ('NO_RECIPIENT', 'DELIVERY_FAILED'))
         OR (source = 'PET' AND pet_task_id IS NOT NULL
            AND category IN ('SUPPLIES_LOW', 'CARER_ABSENT', 'CARE_ISSUE'))
         OR (source = 'REPAIR' AND repair_order_id IS NOT NULL
            AND category IN ('SERVICE_ABSENT', 'ISSUE_UNRESOLVED', 'QUOTE_DISPUTE'))
         OR (source = 'RECURRING' AND recurring_occurrence_id IS NOT NULL
            AND category = 'GENERATION_FAILED'))
    AND ((source = 'UTILITY_MANUAL') = (utility_account_id IS NOT NULL))
    AND ((source = 'RECURRING') = (source_context IS NOT NULL))
    AND (related_account_id IS NULL OR source = 'PET')
  ),
  ADD UNIQUE (meal_order_id, category),
  ADD UNIQUE (pet_task_id, category),
  ADD UNIQUE (repair_order_id, category),
  ADD UNIQUE (recurring_occurrence_id, category);
