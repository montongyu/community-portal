CREATE TABLE square_post_version (
  post_id bigint NOT NULL REFERENCES square_post,
  version integer NOT NULL CHECK (version > 0),
  title varchar(100) NOT NULL CHECK (length(btrim(title)) > 0),
  body varchar(1500) NOT NULL CHECK (length(btrim(body)) > 0),
  category varchar(24) NOT NULL CHECK (category IN ('社区活动', '邻里交流', '邻里互助')),
  tags varchar(80) NOT NULL DEFAULT '',
  status varchar(12) NOT NULL DEFAULT 'PENDING'
    CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'SUPERSEDED')),
  submitted_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  PRIMARY KEY (post_id, version)
);

INSERT INTO square_post_version (post_id, version, title, body, category, tags, status, submitted_at)
SELECT id, 1, title, body, category, tags, status, created_at FROM square_post;

ALTER TABLE square_post ADD COLUMN latest_version integer NOT NULL DEFAULT 1,
  ADD COLUMN published_version integer;
UPDATE square_post SET published_version = 1 WHERE status = 'APPROVED';
ALTER TABLE square_post
  ADD FOREIGN KEY (id, latest_version) REFERENCES square_post_version DEFERRABLE INITIALLY DEFERRED,
  ADD FOREIGN KEY (id, published_version) REFERENCES square_post_version,
  DROP COLUMN title, DROP COLUMN body, DROP COLUMN category, DROP COLUMN tags, DROP COLUMN status;
CREATE INDEX square_post_public ON square_post (community_id, created_at DESC) WHERE published_version IS NOT NULL;

ALTER TABLE square_post_review ADD COLUMN version integer NOT NULL DEFAULT 1;
ALTER TABLE square_post_review DROP CONSTRAINT square_post_review_pkey,
  ADD PRIMARY KEY (post_id, version),
  ADD FOREIGN KEY (post_id, version) REFERENCES square_post_version;

CREATE TABLE square_reply (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  post_id bigint NOT NULL REFERENCES square_post,
  author_id bigint NOT NULL REFERENCES portal_account,
  parent_id bigint,
  depth integer NOT NULL CHECK (depth BETWEEN 0 AND 3),
  body varchar(1200) NOT NULL CHECK (length(btrim(body)) > 0),
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  UNIQUE (post_id, id),
  FOREIGN KEY (post_id, parent_id) REFERENCES square_reply (post_id, id),
  CHECK ((parent_id IS NULL) = (depth = 0))
);
CREATE INDEX square_reply_post_order ON square_reply (post_id, created_at, id);

CREATE TABLE square_vote (
  post_id bigint NOT NULL REFERENCES square_post,
  voter_id bigint NOT NULL REFERENCES portal_account,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  PRIMARY KEY (post_id, voter_id)
);

CREATE TABLE square_best_answer (
  post_id bigint PRIMARY KEY REFERENCES square_post,
  reply_id bigint NOT NULL,
  FOREIGN KEY (post_id, reply_id) REFERENCES square_reply (post_id, id)
);

CREATE TABLE square_report (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  post_id bigint NOT NULL REFERENCES square_post,
  version integer NOT NULL,
  reply_id bigint,
  reporter_id bigint NOT NULL REFERENCES portal_account,
  evidence varchar(1000) NOT NULL CHECK (length(btrim(evidence)) > 0),
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  reviewer_id bigint REFERENCES portal_account,
  resolution varchar(1000),
  resolved_at timestamptz,
  FOREIGN KEY (post_id, version) REFERENCES square_post_version,
  FOREIGN KEY (post_id, reply_id) REFERENCES square_reply (post_id, id),
  UNIQUE NULLS NOT DISTINCT (post_id, version, reply_id, reporter_id),
  CHECK ((resolved_at IS NULL) = (reviewer_id IS NULL) AND (resolved_at IS NULL) = (resolution IS NULL))
);
