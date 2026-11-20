ALTER TABLE meal_dish ADD COLUMN enabled boolean NOT NULL DEFAULT true;

ALTER TABLE meal_substitution DROP CONSTRAINT meal_substitution_decision_check,
  ADD CONSTRAINT meal_substitution_decision_check
  CHECK (decision IN ('PENDING','ACCEPTED','REJECTED','WITHDRAWN')),
  ADD COLUMN withdrawal_note varchar(250);

-- Workflow progress and courier assignment do not change the booking reviewed for substitution.
CREATE OR REPLACE FUNCTION advance_meal_order_revision() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF (NEW.slot_id, NEW.service_date, NEW.start_time, NEW.end_time)
     IS DISTINCT FROM (OLD.slot_id, OLD.service_date, OLD.start_time, OLD.end_time)
     OR NEW.revision > OLD.revision THEN
    NEW.revision := OLD.revision + 1;
  ELSE
    NEW.revision := OLD.revision;
  END IF;
  RETURN NEW;
END;
$$;

CREATE INDEX meal_order_slot ON meal_order (slot_id);
CREATE INDEX meal_order_line_variant ON meal_order_line (variant_id);
