CREATE TABLE pet_reschedule (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  task_id bigint NOT NULL REFERENCES pet_task,
  application_id bigint NOT NULL,
  version_no integer NOT NULL,
  original jsonb NOT NULL,
  starts_at timestamptz NOT NULL,
  ends_at timestamptz NOT NULL CHECK (ends_at > starts_at),
  window_end timestamptz NOT NULL CHECK (window_end >= ends_at),
  proposer_id bigint NOT NULL REFERENCES portal_account,
  proposer_role varchar(12) NOT NULL CHECK (proposer_role IN ('RESIDENT','CARER')),
  reason varchar(300) NOT NULL,
  proposed_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  decision varchar(12) CHECK (decision IN ('ACCEPTED','REJECTED','WITHDRAWN')),
  decided_by bigint REFERENCES portal_account,
  decision_note varchar(300),
  decided_at timestamptz,
  FOREIGN KEY (task_id, application_id) REFERENCES pet_application (task_id, id),
  CHECK ((decision IS NULL) = (decided_at IS NULL) AND (decision IS NULL) = (decided_by IS NULL))
);
CREATE UNIQUE INDEX pet_reschedule_open ON pet_reschedule (task_id) WHERE decision IS NULL;
CREATE INDEX pet_reschedule_task ON pet_reschedule (task_id, id DESC);

CREATE TABLE pet_review (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  task_id bigint NOT NULL REFERENCES pet_task,
  writer_id bigint NOT NULL REFERENCES portal_account,
  rating smallint NOT NULL CHECK (rating BETWEEN 1 AND 5),
  note varchar(1000) NOT NULL,
  written_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  UNIQUE (task_id, writer_id)
);

CREATE TABLE pet_case_report (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  task_id bigint NOT NULL REFERENCES pet_task,
  incident_id bigint NOT NULL REFERENCES incident_case,
  reporter_id bigint NOT NULL REFERENCES portal_account,
  kind varchar(12) NOT NULL CHECK (kind IN ('REPORT','DISPUTE')),
  UNIQUE (task_id, reporter_id, kind)
);
CREATE INDEX pet_case_report_incident ON pet_case_report (incident_id);

CREATE TABLE pet_case_record (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  report_id bigint NOT NULL REFERENCES pet_case_report,
  author_id bigint NOT NULL REFERENCES portal_account,
  kind varchar(12) NOT NULL CHECK (kind IN ('REPORT','EVIDENCE','APPEAL','REVIEW')),
  parent_id bigint REFERENCES pet_case_record,
  note varchar(1000) NOT NULL,
  photo_key uuid UNIQUE,
  photo_type varchar(32),
  recorded_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  CHECK ((kind = 'REVIEW') = (parent_id IS NOT NULL)),
  CHECK ((photo_key IS NULL) = (photo_type IS NULL))
);
CREATE INDEX pet_case_record_report ON pet_case_record (report_id,id);
CREATE UNIQUE INDEX pet_case_appeal_once ON pet_case_record (report_id,author_id) WHERE kind = 'APPEAL';
CREATE UNIQUE INDEX pet_case_review_once ON pet_case_record (parent_id) WHERE kind = 'REVIEW';
