CREATE TABLE pet_replacement (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  task_id bigint NOT NULL REFERENCES pet_task,
  old_application_id bigint NOT NULL,
  candidate_application_id bigint NOT NULL,
  from_version integer NOT NULL CHECK (from_version > 0),
  old_agreement jsonb NOT NULL,
  new_agreement jsonb NOT NULL,
  reason varchar(300) NOT NULL,
  handover varchar(350) NOT NULL,
  proposed_by bigint NOT NULL REFERENCES portal_account,
  proposed_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  owner_by bigint REFERENCES portal_account,
  owner_at timestamptz,
  candidate_at timestamptz,
  effective_at timestamptz,
  withdrawn_at timestamptz,
  key_followup varchar(350),
  key_followup_at timestamptz,
  key_followup_by bigint REFERENCES portal_account,
  FOREIGN KEY (task_id, old_application_id) REFERENCES pet_application (task_id, id),
  FOREIGN KEY (task_id, candidate_application_id) REFERENCES pet_application (task_id, id),
  CHECK (old_application_id <> candidate_application_id),
  CHECK ((owner_by IS NULL) = (owner_at IS NULL)),
  CHECK (effective_at IS NULL OR (owner_at IS NOT NULL AND candidate_at IS NOT NULL AND withdrawn_at IS NULL)),
  CHECK ((key_followup IS NULL) = (key_followup_at IS NULL) AND (key_followup_at IS NULL) = (key_followup_by IS NULL))
);

CREATE UNIQUE INDEX pet_replacement_pending ON pet_replacement (task_id)
  WHERE effective_at IS NULL AND withdrawn_at IS NULL;
CREATE INDEX pet_replacement_history ON pet_replacement (task_id, id DESC);

ALTER TABLE pet_key_event DROP CONSTRAINT pet_key_event_pkey,
  ADD COLUMN handover_round integer NOT NULL DEFAULT 1 CHECK (handover_round > 0);

ALTER TABLE pet_key_event ADD PRIMARY KEY (task_id, handover_round, step, side);
