CREATE TABLE portal_account (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  username varchar(64) NOT NULL UNIQUE,
  display_name varchar(80) NOT NULL,
  password_hash varchar(100) NOT NULL
);

CREATE TABLE community (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  code varchar(32) NOT NULL UNIQUE,
  name varchar(100) NOT NULL
);

CREATE TABLE community_role (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  account_id bigint NOT NULL REFERENCES portal_account,
  community_id bigint NOT NULL REFERENCES community,
  role varchar(24) NOT NULL CHECK (role IN
    ('RESIDENT', 'ADMIN', 'PARTNER', 'RESTAURANT', 'COURIER', 'CARER')),
  UNIQUE (account_id, community_id, role)
);

CREATE TABLE demo_seed (
  code varchar(40) PRIMARY KEY
);
