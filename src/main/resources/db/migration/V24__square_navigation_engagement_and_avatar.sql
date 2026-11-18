ALTER TABLE square_post ADD COLUMN demo_key varchar(40);
ALTER TABLE square_post ADD UNIQUE (community_id, demo_key);

ALTER TABLE square_reply ADD COLUMN submission_key uuid;
CREATE UNIQUE INDEX square_reply_submission ON square_reply (post_id, author_id, parent_id, submission_key)
  NULLS NOT DISTINCT WHERE submission_key IS NOT NULL;

CREATE TABLE account_avatar_image (
  account_id bigint PRIMARY KEY REFERENCES portal_account,
  storage_key uuid NOT NULL UNIQUE,
  media_type varchar(32) NOT NULL CHECK (media_type IN ('image/jpeg', 'image/png', 'image/webp'))
);
