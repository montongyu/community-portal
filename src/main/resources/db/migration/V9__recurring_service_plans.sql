ALTER TABLE meal_order DROP CONSTRAINT meal_order_status_check,
  ADD CONSTRAINT meal_order_status_check CHECK (status IN ('RESERVED','ACCEPTED','COOKING','READY',
    'ARRIVED','DINED','PICKED_UP','IN_TRANSIT','DELIVERED','CONFIRMED','CANCELLED'));

CREATE TABLE recurring_plan (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  community_id bigint NOT NULL REFERENCES community,
  household_id bigint NOT NULL,
  item_id bigint NOT NULL,
  kind varchar(8) NOT NULL CHECK (kind IN ('MEAL','PET')),
  created_by bigint NOT NULL REFERENCES portal_account,
  created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (household_id,item_id) REFERENCES household_item (household_id,id)
);

CREATE TABLE recurring_plan_version (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  plan_id bigint NOT NULL REFERENCES recurring_plan,
  effective_on date NOT NULL,
  starts_on date NOT NULL,
  ends_on date NOT NULL CHECK (ends_on >= starts_on),
  weekdays integer NOT NULL CHECK (weekdays BETWEEN 1 AND 127),
  start_time time NOT NULL,
  end_time time NOT NULL CHECK (end_time > start_time),
  setup jsonb NOT NULL CHECK (jsonb_typeof(setup) = 'object'),
  changed_by bigint NOT NULL REFERENCES portal_account,
  changed_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX recurring_plan_version_lookup ON recurring_plan_version (plan_id,id DESC);

CREATE TABLE recurring_occurrence (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  plan_id bigint NOT NULL REFERENCES recurring_plan,
  original_date date NOT NULL,
  service_date date NOT NULL,
  start_time time NOT NULL,
  end_time time NOT NULL CHECK (end_time > start_time),
  state varchar(12) NOT NULL CHECK (state IN ('PLANNED','FAILED','GENERATED','PAUSED','CANCELLED')),
  custom_time boolean NOT NULL DEFAULT false,
  meal_order_id bigint UNIQUE REFERENCES meal_order,
  pet_task_id bigint UNIQUE REFERENCES pet_task,
  failure varchar(500),
  UNIQUE (plan_id,original_date),
  CHECK (num_nonnulls(meal_order_id,pet_task_id) <= 1),
  CHECK (state <> 'GENERATED' OR num_nonnulls(meal_order_id,pet_task_id) = 1),
  CHECK ((state = 'FAILED') = (failure IS NOT NULL))
);

CREATE TABLE recurring_change (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  occurrence_id bigint NOT NULL REFERENCES recurring_occurrence,
  kind varchar(12) NOT NULL CHECK (kind IN ('PAUSE','CANCEL','RESCHEDULE')),
  decision varchar(10) NOT NULL CHECK (decision IN ('PENDING','APPLIED','REJECTED')),
  old_date date NOT NULL,
  old_start time NOT NULL,
  old_end time NOT NULL,
  new_date date,
  new_start time,
  new_end time,
  reason varchar(250) NOT NULL,
  requested_by bigint NOT NULL REFERENCES portal_account,
  requested_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  decided_by bigint REFERENCES portal_account,
  decided_at timestamptz,
  CHECK ((decision = 'PENDING') = (decided_by IS NULL)),
  CHECK ((decided_at IS NULL) = (decided_by IS NULL)),
  CHECK ((kind = 'RESCHEDULE' AND num_nonnulls(new_date,new_start,new_end) = 3 AND new_end > new_start)
      OR (kind <> 'RESCHEDULE' AND num_nonnulls(new_date,new_start,new_end) = 0))
);
CREATE UNIQUE INDEX recurring_occurrence_pending ON recurring_change (occurrence_id) WHERE decision = 'PENDING';
CREATE INDEX recurring_change_history ON recurring_change (occurrence_id,id);
