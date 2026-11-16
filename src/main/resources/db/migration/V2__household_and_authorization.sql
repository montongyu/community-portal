CREATE TABLE household (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  community_id bigint NOT NULL REFERENCES community,
  owner_account_id bigint NOT NULL REFERENCES portal_account,
  name varchar(80) NOT NULL,
  UNIQUE (community_id, owner_account_id, name)
);

CREATE TABLE household_link (
  household_id bigint NOT NULL REFERENCES household,
  account_id bigint NOT NULL REFERENCES portal_account,
  relationship varchar(60) NOT NULL,
  PRIMARY KEY (household_id, account_id)
);

CREATE TABLE household_item (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  household_id bigint NOT NULL REFERENCES household,
  kind varchar(16) NOT NULL CHECK (kind IN ('MEMBER', 'PET', 'CONTACT')),
  name varchar(80) NOT NULL,
  notes varchar(400) NOT NULL DEFAULT '',
  preferences varchar(250) NOT NULL DEFAULT '',
  restrictions varchar(250) NOT NULL DEFAULT '',
  address varchar(250) NOT NULL DEFAULT '',
  contact varchar(80) NOT NULL DEFAULT '',
  UNIQUE (household_id, id)
);

CREATE TABLE utility_account (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  community_id bigint NOT NULL REFERENCES community,
  kind varchar(12) NOT NULL CHECK (kind IN ('WATER', 'ELECTRICITY')),
  account_number varchar(80) NOT NULL,
  address varchar(250) NOT NULL,
  UNIQUE (community_id, kind, account_number)
);

CREATE TABLE household_utility (
  household_id bigint NOT NULL REFERENCES household,
  utility_account_id bigint NOT NULL REFERENCES utility_account,
  PRIMARY KEY (household_id, utility_account_id)
);

CREATE TABLE family_grant (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  household_id bigint NOT NULL REFERENCES household,
  grantee_account_id bigint NOT NULL REFERENCES portal_account,
  item_id bigint,
  utility_account_id bigint,
  area varchar(24) NOT NULL CHECK (area IN ('MEAL', 'PET_CARE', 'CONVENIENCE', 'UTILITY')),
  action varchar(24) NOT NULL CHECK (action IN ('VIEW_RECORD', 'CREATE_SERVICE', 'RESCHEDULE',
    'CANCEL', 'RECEIVE_ALERT', 'CONTACT', 'CONFIRM', 'VIEW_BILL', 'RECEIVE_BILL', 'PAYMENT_FEEDBACK')),
  granted_by bigint NOT NULL REFERENCES portal_account,
  granted_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  revoked_by bigint REFERENCES portal_account,
  revoked_at timestamptz,
  CHECK ((revoked_at IS NULL) = (revoked_by IS NULL)),
  CHECK ((area = 'UTILITY' AND utility_account_id IS NOT NULL AND item_id IS NULL
          AND action IN ('VIEW_BILL', 'RECEIVE_BILL', 'PAYMENT_FEEDBACK'))
         OR
         (area <> 'UTILITY' AND item_id IS NOT NULL AND utility_account_id IS NULL
          AND action NOT IN ('VIEW_BILL', 'RECEIVE_BILL', 'PAYMENT_FEEDBACK'))),
  FOREIGN KEY (household_id, grantee_account_id) REFERENCES household_link,
  FOREIGN KEY (household_id, item_id) REFERENCES household_item (household_id, id),
  FOREIGN KEY (household_id, utility_account_id) REFERENCES household_utility
);

CREATE UNIQUE INDEX family_grant_item_active
  ON family_grant (household_id, grantee_account_id, item_id, area, action)
  WHERE revoked_at IS NULL AND item_id IS NOT NULL;
CREATE UNIQUE INDEX family_grant_utility_active
  ON family_grant (household_id, grantee_account_id, utility_account_id, action)
  WHERE revoked_at IS NULL AND utility_account_id IS NOT NULL;
CREATE INDEX household_link_account ON household_link (account_id);
