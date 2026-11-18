ALTER TABLE square_post
  ADD COLUMN deleted_at timestamptz,
  ADD COLUMN deleted_by bigint REFERENCES portal_account,
  ADD COLUMN deletion_reason varchar(500),
  ADD CONSTRAINT square_post_deletion_consistent CHECK (
    (deleted_at IS NULL AND deleted_by IS NULL AND deletion_reason IS NULL) OR
    (deleted_at IS NOT NULL AND deleted_by IS NOT NULL)
  );

CREATE TABLE square_reply_like (
  reply_id bigint NOT NULL REFERENCES square_reply,
  voter_id bigint NOT NULL REFERENCES portal_account,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  PRIMARY KEY (reply_id, voter_id)
);

CREATE TABLE square_reply_pin (
  post_id bigint NOT NULL,
  reply_id bigint NOT NULL,
  pinned_by bigint NOT NULL REFERENCES portal_account,
  pinned_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  PRIMARY KEY (post_id, reply_id),
  FOREIGN KEY (post_id, reply_id) REFERENCES square_reply (post_id, id)
);
