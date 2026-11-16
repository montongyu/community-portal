CREATE TABLE pet_resident_verification (
  account_id bigint NOT NULL REFERENCES portal_account,
  community_id bigint NOT NULL REFERENCES community,
  verified_by bigint NOT NULL REFERENCES portal_account,
  evidence varchar(350) NOT NULL,
  verified_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (community_id, account_id)
);

CREATE TABLE pet_qualification (
  account_id bigint PRIMARY KEY REFERENCES portal_account,
  community_id bigint NOT NULL REFERENCES community,
  experience varchar(800) NOT NULL,
  pet_type varchar(12) NOT NULL CHECK (pet_type IN ('CAT', 'DOG', 'OTHER')),
  status varchar(12) NOT NULL CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
  submitted_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE pet_qualification_review (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  account_id bigint NOT NULL REFERENCES pet_qualification,
  reviewed_by bigint NOT NULL REFERENCES portal_account,
  result varchar(12) NOT NULL CHECK (result IN ('APPROVED', 'REJECTED')),
  note varchar(350) NOT NULL,
  experience varchar(800) NOT NULL,
  pet_type varchar(12) NOT NULL,
  reviewed_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE pet_task (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  community_id bigint NOT NULL REFERENCES community,
  household_id bigint NOT NULL,
  pet_id bigint NOT NULL,
  publisher_id bigint NOT NULL REFERENCES portal_account,
  pet_name varchar(80) NOT NULL,
  pet_type varchar(12) NOT NULL CHECK (pet_type IN ('CAT', 'DOG', 'OTHER')),
  pet_notes varchar(400) NOT NULL,
  care_card varchar(1200) NOT NULL,
  window_start timestamptz NOT NULL,
  window_end timestamptz NOT NULL CHECK (window_end > window_start),
  duration_minutes int NOT NULL CHECK (duration_minutes BETWEEN 15 AND 180),
  fee numeric(10,2) NOT NULL CHECK (fee >= 0),
  fee_basis varchar(12) NOT NULL CHECK (fee_basis IN ('VISIT','HOUR')),
  private_address varchar(250) NOT NULL,
  private_contact varchar(100) NOT NULL,
  private_handover varchar(500) NOT NULL,
  state varchar(16) NOT NULL DEFAULT 'OPEN'
    CHECK (state IN ('OPEN','SELECTED','CONFIRMED','ARRIVED','LEFT','VERIFIED','TERMINATED')),
  selected_id bigint,
  owner_confirmed_at timestamptz,
  carer_confirmed_at timestamptz,
  receipt_note varchar(1000),
  photo_key uuid UNIQUE,
  photo_type varchar(32) CHECK (photo_type IN ('image/jpeg','image/png')),
  created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (household_id, pet_id) REFERENCES household_item (household_id, id),
  CHECK ((photo_key IS NULL) = (photo_type IS NULL))
);

CREATE TABLE pet_application (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  task_id bigint NOT NULL REFERENCES pet_task,
  carer_id bigint NOT NULL REFERENCES portal_account,
  starts_at timestamptz NOT NULL,
  ends_at timestamptz NOT NULL CHECK (ends_at > starts_at),
  note varchar(500) NOT NULL,
  meeting_kind varchar(12) CHECK (meeting_kind IN ('MEET','TRIAL')),
  meeting_start timestamptz,
  meeting_end timestamptz,
  meeting_note varchar(350),
  trial_allowed boolean NOT NULL DEFAULT false,
  owner_met boolean NOT NULL DEFAULT false,
  carer_met boolean NOT NULL DEFAULT false,
  UNIQUE (task_id, carer_id),
  UNIQUE (task_id, id)
);
ALTER TABLE pet_task ADD FOREIGN KEY (id, selected_id) REFERENCES pet_application (task_id, id);

CREATE TABLE pet_task_item (
  task_id bigint NOT NULL REFERENCES pet_task,
  item varchar(12) NOT NULL CHECK (item IN ('FEED','WATER','CLEAN')),
  done_at timestamptz,
  PRIMARY KEY (task_id, item)
);

CREATE TABLE pet_message (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  application_id bigint NOT NULL REFERENCES pet_application,
  account_id bigint NOT NULL REFERENCES portal_account,
  note varchar(600) NOT NULL,
  sent_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE pet_agreement (
  task_id bigint PRIMARY KEY REFERENCES pet_task,
  application_id bigint NOT NULL,
  carer_id bigint NOT NULL REFERENCES portal_account,
  version integer NOT NULL DEFAULT 1 CHECK (version > 0),
  starts_at timestamptz NOT NULL,
  ends_at timestamptz NOT NULL CHECK (ends_at > starts_at),
  care_snapshot varchar(1200) NOT NULL,
  checklist_snapshot varchar(150) NOT NULL,
  fee numeric(10,2) NOT NULL,
  fee_basis varchar(12) NOT NULL,
  FOREIGN KEY (task_id, application_id) REFERENCES pet_application (task_id, id)
);

CREATE TABLE pet_key_event (
  task_id bigint NOT NULL REFERENCES pet_task,
  step varchar(12) NOT NULL CHECK (step IN ('RECEIVE','RETURN')),
  side varchar(12) NOT NULL CHECK (side IN ('OWNER','CARER')),
  actor_id bigint NOT NULL REFERENCES portal_account,
  occurred_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (task_id, step, side)
);

CREATE TABLE pet_event (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  task_id bigint NOT NULL REFERENCES pet_task,
  actor_id bigint NOT NULL REFERENCES portal_account,
  actor_name varchar(80) NOT NULL,
  note varchar(350) NOT NULL,
  occurred_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX pet_task_community_state ON pet_task (community_id, state, id);
CREATE INDEX pet_application_carer ON pet_application (carer_id, task_id);
CREATE INDEX pet_agreement_carer ON pet_agreement (carer_id, starts_at, ends_at);
CREATE INDEX pet_event_task ON pet_event (task_id, id);
