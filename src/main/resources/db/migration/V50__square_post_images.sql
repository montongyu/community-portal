CREATE TABLE square_post_image (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  post_id bigint NOT NULL REFERENCES square_post(id) ON DELETE CASCADE,
  version integer NOT NULL,
  sort_order integer NOT NULL DEFAULT 0,
  storage_key uuid NOT NULL,
  media_type varchar(40) NOT NULL,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  FOREIGN KEY (post_id, version) REFERENCES square_post_version(post_id, version) ON DELETE CASCADE
);

CREATE INDEX idx_square_post_image_post_ver
  ON square_post_image (post_id, version, sort_order, id);
