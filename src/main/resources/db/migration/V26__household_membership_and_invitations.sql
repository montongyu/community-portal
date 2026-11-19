LOCK TABLE household, household_link IN SHARE ROW EXCLUSIVE MODE;

CREATE VIEW household_membership_records AS
SELECT owner_account_id AS account_id, id AS household_id FROM household
UNION
SELECT account_id, household_id FROM household_link;

-- A NULL household marks conflicting historical records. The original rows remain authoritative
-- for reading existing data and are available for manual review.
CREATE TABLE household_occupancy (
  account_id bigint PRIMARY KEY REFERENCES portal_account,
  household_id bigint REFERENCES household
);

INSERT INTO household_occupancy (account_id, household_id)
SELECT account_id, CASE WHEN count(*) = 1 THEN min(household_id) END
FROM household_membership_records
GROUP BY account_id;

CREATE FUNCTION claim_household_occupancy() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
  member_id bigint;
  home_id bigint;
BEGIN
  IF TG_OP = 'UPDATE' THEN
    RAISE EXCEPTION 'Household membership keys cannot be changed' USING ERRCODE = '23514';
  END IF;
  IF TG_TABLE_NAME = 'household' THEN
    member_id := NEW.owner_account_id;
    home_id := NEW.id;
  ELSE
    member_id := NEW.account_id;
    home_id := NEW.household_id;
  END IF;
  INSERT INTO household_occupancy (account_id, household_id) VALUES (member_id, home_id);
  RETURN NEW;
END;
$$;

CREATE TRIGGER household_owner_occupancy
AFTER INSERT ON household
FOR EACH ROW EXECUTE FUNCTION claim_household_occupancy();

CREATE TRIGGER household_member_occupancy
AFTER INSERT ON household_link
FOR EACH ROW EXECUTE FUNCTION claim_household_occupancy();

CREATE TRIGGER household_reject_owner_change
BEFORE UPDATE OF owner_account_id ON household
FOR EACH ROW WHEN (OLD.owner_account_id IS DISTINCT FROM NEW.owner_account_id)
EXECUTE FUNCTION claim_household_occupancy();

CREATE TRIGGER household_reject_member_change
BEFORE UPDATE OF account_id, household_id ON household_link
FOR EACH ROW WHEN ((OLD.account_id, OLD.household_id) IS DISTINCT FROM (NEW.account_id, NEW.household_id))
EXECUTE FUNCTION claim_household_occupancy();

CREATE TABLE household_invitation (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  household_id bigint NOT NULL REFERENCES household,
  invitee_account_id bigint NOT NULL REFERENCES portal_account,
  inviter_account_id bigint NOT NULL REFERENCES portal_account,
  relationship varchar(60) NOT NULL,
  status varchar(12) NOT NULL DEFAULT 'PENDING'
    CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED', 'CANCELLED')),
  created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  answered_at timestamptz,
  CHECK (inviter_account_id <> invitee_account_id),
  CHECK ((status = 'PENDING') = (answered_at IS NULL))
);

CREATE UNIQUE INDEX household_invitation_one_pending
  ON household_invitation (household_id, invitee_account_id) WHERE status = 'PENDING';
CREATE INDEX household_invitation_inbox
  ON household_invitation (invitee_account_id, id DESC) WHERE status = 'PENDING';

ALTER TABLE household_item ADD COLUMN member_account_id bigint REFERENCES portal_account;
ALTER TABLE household_item ADD CHECK (member_account_id IS NULL OR kind = 'MEMBER');
ALTER TABLE household_item ADD UNIQUE (household_id, member_account_id);
