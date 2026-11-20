ALTER TABLE household ADD COLUMN archived_at timestamptz,
  ADD COLUMN archived_by bigint REFERENCES portal_account,
  ADD CHECK ((archived_at IS NULL) = (archived_by IS NULL));
ALTER TABLE household DROP CONSTRAINT household_community_id_owner_account_id_name_key;
CREATE UNIQUE INDEX household_active_name ON household (community_id, owner_account_id, name)
  WHERE archived_at IS NULL;

CREATE OR REPLACE VIEW household_membership_records AS
SELECT owner_account_id AS account_id, id AS household_id FROM household WHERE archived_at IS NULL
UNION
SELECT l.account_id, l.household_id FROM household_link l JOIN household h ON h.id = l.household_id
WHERE l.removed_at IS NULL AND h.archived_at IS NULL;

-- Conflicting inserts wait for the archive transaction and recheck its committed state.
CREATE FUNCTION require_active_household_for_booking() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF NEW.household_id IS NOT NULL THEN
    PERFORM id FROM household WHERE id = NEW.household_id AND archived_at IS NULL FOR SHARE;
    IF NOT FOUND THEN
      RAISE EXCEPTION 'Household has been archived' USING ERRCODE = '23514';
    END IF;
  END IF;
  RETURN NEW;
END;
$$;

CREATE TRIGGER active_home_meal BEFORE INSERT ON meal_order
FOR EACH ROW EXECUTE FUNCTION require_active_household_for_booking();
CREATE TRIGGER active_home_pet BEFORE INSERT ON pet_task
FOR EACH ROW EXECUTE FUNCTION require_active_household_for_booking();
CREATE TRIGGER active_home_repair BEFORE INSERT ON repair_booking
FOR EACH ROW EXECUTE FUNCTION require_active_household_for_booking();
CREATE TRIGGER active_home_plan BEFORE INSERT ON recurring_plan
FOR EACH ROW EXECUTE FUNCTION require_active_household_for_booking();
