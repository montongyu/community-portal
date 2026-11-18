CREATE TABLE square_group (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  community_id bigint NOT NULL REFERENCES community,
  name varchar(80) NOT NULL CHECK (length(btrim(name)) > 0),
  description varchar(1000) NOT NULL CHECK (length(btrim(description)) > 0),
  UNIQUE (community_id, name)
);

CREATE TABLE square_group_member (
  group_id bigint NOT NULL REFERENCES square_group,
  resident_id bigint NOT NULL REFERENCES portal_account,
  joined_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  PRIMARY KEY (group_id, resident_id)
);

CREATE TABLE square_wish (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  community_id bigint NOT NULL REFERENCES community,
  author_id bigint NOT NULL REFERENCES portal_account,
  title varchar(100) NOT NULL CHECK (length(btrim(title)) > 0),
  description varchar(1200) NOT NULL CHECK (length(btrim(description)) > 0),
  status varchar(12) NOT NULL DEFAULT 'SUBMITTED'
    CHECK (status IN ('SUBMITTED', 'REVIEWING', 'DONE', 'DECLINED')),
  revision integer NOT NULL DEFAULT 0 CHECK (revision >= 0),
  created_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX square_wish_community ON square_wish (community_id, created_at DESC);

CREATE TABLE square_wish_support (
  wish_id bigint NOT NULL REFERENCES square_wish,
  resident_id bigint NOT NULL REFERENCES portal_account,
  supported_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  PRIMARY KEY (wish_id, resident_id)
);

CREATE TABLE square_wish_event (
  wish_id bigint NOT NULL REFERENCES square_wish,
  revision integer NOT NULL CHECK (revision > 0),
  editor_id bigint NOT NULL REFERENCES portal_account,
  status varchar(12) NOT NULL CHECK (status IN ('REVIEWING', 'DONE', 'DECLINED')),
  note varchar(1000) NOT NULL CHECK (length(btrim(note)) > 0),
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  PRIMARY KEY (wish_id, revision)
);
