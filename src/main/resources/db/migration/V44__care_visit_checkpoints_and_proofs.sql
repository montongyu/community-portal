-- 照护到场核验：门口核验码 + 到场凭据哈希链
CREATE TABLE care_visit_checkpoint (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  community_id bigint NOT NULL REFERENCES community,
  task_id bigint NOT NULL UNIQUE REFERENCES pet_task,
  token varchar(40) NOT NULL UNIQUE,
  address_label varchar(250) NOT NULL CHECK (btrim(address_label) <> ''),
  created_by bigint NOT NULL REFERENCES portal_account,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  revoked_at timestamptz
);

CREATE TABLE care_visit_proof (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  community_id bigint NOT NULL REFERENCES community,
  checkpoint_id bigint NOT NULL REFERENCES care_visit_checkpoint,
  task_id bigint NOT NULL REFERENCES pet_task,
  carer_id bigint NOT NULL REFERENCES portal_account,
  seq integer NOT NULL CHECK (seq >= 1),
  visited_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  latitude numeric(9,6) CHECK (latitude BETWEEN -90 AND 90),
  longitude numeric(9,6) CHECK (longitude BETWEEN -180 AND 180),
  accuracy_m integer CHECK (accuracy_m >= 0),
  photo_key uuid NOT NULL,
  photo_type varchar(16) NOT NULL CHECK (photo_type IN ('image/jpeg', 'image/png')),
  photo_sha256 char(64) NOT NULL CHECK (photo_sha256 ~ '^[0-9a-f]{64}$'),
  note varchar(400) NOT NULL DEFAULT '',
  prev_hash char(64) NOT NULL CHECK (prev_hash ~ '^[0-9a-f]{64}$'),
  entry_hash char(64) NOT NULL CHECK (entry_hash ~ '^[0-9a-f]{64}$'),
  UNIQUE (checkpoint_id, seq),
  CHECK ((latitude IS NULL) = (longitude IS NULL)),
  CHECK ((latitude IS NULL) = (accuracy_m IS NULL))
);

CREATE INDEX care_visit_proof_task ON care_visit_proof (task_id, seq);
CREATE INDEX care_visit_proof_carer ON care_visit_proof (community_id, carer_id);

CREATE FUNCTION notify_care_visit_proof() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
  task_owner bigint;
BEGIN
  SELECT t.publisher_id INTO task_owner FROM pet_task t WHERE t.id = NEW.task_id;
  IF task_owner IS NOT NULL THEN
    PERFORM portal_notify(
      NEW.community_id,
      'care:visit:' || NEW.id,
      '照护人员已完成到场核验',
      '/resident/care-visits/' || NEW.task_id,
      'RESIDENT',
      task_owner
    );
  END IF;
  RETURN NEW;
END;
$$;

CREATE TRIGGER notify_care_visit_proof_trigger
  AFTER INSERT ON care_visit_proof
  FOR EACH ROW EXECUTE FUNCTION notify_care_visit_proof();
