CREATE TABLE square_post (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  community_id bigint NOT NULL REFERENCES community,
  author_id bigint NOT NULL REFERENCES portal_account,
  title varchar(100) NOT NULL CHECK (length(btrim(title)) > 0),
  body varchar(1500) NOT NULL CHECK (length(btrim(body)) > 0),
  category varchar(24) NOT NULL CHECK (category IN ('社区活动', '邻里交流', '邻里互助')),
  tags varchar(80) NOT NULL DEFAULT '',
  status varchar(12) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
  created_at timestamptz NOT NULL DEFAULT clock_timestamp()
);

CREATE INDEX square_post_community_status ON square_post (community_id, status, created_at DESC, id DESC);
CREATE INDEX square_post_author ON square_post (community_id, author_id, created_at DESC, id DESC);

CREATE TABLE square_post_review (
  post_id bigint PRIMARY KEY REFERENCES square_post,
  reviewer_id bigint NOT NULL REFERENCES portal_account,
  decision varchar(12) NOT NULL CHECK (decision IN ('APPROVED', 'REJECTED')),
  reason varchar(500) NOT NULL DEFAULT '',
  reviewed_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  CHECK (decision <> 'REJECTED' OR length(btrim(reason)) > 0)
);
