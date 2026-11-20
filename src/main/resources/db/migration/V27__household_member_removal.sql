ALTER TABLE household_link
  ADD COLUMN removed_at timestamptz,
  ADD COLUMN membership_version bigint NOT NULL DEFAULT 1;

CREATE OR REPLACE VIEW household_membership_records AS
SELECT owner_account_id AS account_id, id AS household_id FROM household
UNION
SELECT account_id, household_id FROM household_link WHERE removed_at IS NULL;

CREATE TABLE household_member_removal (
  household_id bigint NOT NULL,
  account_id bigint NOT NULL,
  membership_version bigint NOT NULL,
  relationship varchar(60) NOT NULL,
  removed_by bigint NOT NULL REFERENCES portal_account,
  removed_at timestamptz NOT NULL,
  PRIMARY KEY (household_id, account_id, membership_version),
  FOREIGN KEY (household_id, account_id) REFERENCES household_link
);

CREATE FUNCTION reclaim_household_occupancy() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  INSERT INTO household_occupancy (account_id, household_id)
  VALUES (NEW.account_id, NEW.household_id);
  RETURN NEW;
END;
$$;

CREATE TRIGGER household_member_rejoin_occupancy
AFTER UPDATE OF removed_at ON household_link
FOR EACH ROW WHEN (OLD.removed_at IS NOT NULL AND NEW.removed_at IS NULL)
EXECUTE FUNCTION reclaim_household_occupancy();
