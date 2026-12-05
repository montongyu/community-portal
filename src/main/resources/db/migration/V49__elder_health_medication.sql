CREATE TABLE health_vital_log (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  community_id bigint NOT NULL REFERENCES community,
  member_item_id bigint REFERENCES household_item,
  owner_account_id bigint NOT NULL REFERENCES portal_account,
  recorder_account_id bigint NOT NULL REFERENCES portal_account,
  kind varchar(20) NOT NULL CHECK (kind IN ('BLOOD_PRESSURE', 'BLOOD_GLUCOSE')),
  systolic int CHECK (systolic IS NULL OR (systolic >= 40 AND systolic <= 260)),
  diastolic int CHECK (diastolic IS NULL OR (diastolic >= 30 AND diastolic <= 180)),
  heart_rate int CHECK (heart_rate IS NULL OR (heart_rate >= 30 AND heart_rate <= 220)),
  glucose_mmol numeric(4,1) CHECK (glucose_mmol IS NULL OR (glucose_mmol >= 1.0 AND glucose_mmol <= 35.0)),
  glucose_timing varchar(16) NOT NULL DEFAULT 'FASTING'
    CHECK (glucose_timing IN ('FASTING', 'POST_MEAL', 'RANDOM')),
  status_level varchar(16) NOT NULL
    CHECK (status_level IN ('NORMAL', 'ELEVATED', 'HIGH', 'VERY_HIGH', 'LOW')),
  note varchar(300) NOT NULL DEFAULT '',
  measured_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX health_vital_log_member_idx
  ON health_vital_log (community_id, owner_account_id, member_item_id, measured_at DESC, id DESC);

CREATE TABLE medication_plan (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  community_id bigint NOT NULL REFERENCES community,
  member_item_id bigint REFERENCES household_item,
  owner_account_id bigint NOT NULL REFERENCES portal_account,
  created_by bigint NOT NULL REFERENCES portal_account,
  medicine_name varchar(80) NOT NULL,
  dosage varchar(60) NOT NULL,
  meal_timing varchar(16) NOT NULL DEFAULT 'AFTER_MEAL'
    CHECK (meal_timing IN ('BEFORE_MEAL', 'AFTER_MEAL', 'BEDTIME', 'ANYTIME')),
  remind_time varchar(5) NOT NULL CHECK (remind_time ~ '^([01][0-9]|2[0-3]):[0-5][0-9]$'),
  start_date date NOT NULL DEFAULT CURRENT_DATE,
  end_date date,
  active boolean NOT NULL DEFAULT true,
  note varchar(200) NOT NULL DEFAULT '',
  created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX medication_plan_active_idx
  ON medication_plan (community_id, active, remind_time);

CREATE TABLE medication_dose_log (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  community_id bigint NOT NULL REFERENCES community,
  plan_id bigint NOT NULL REFERENCES medication_plan ON DELETE CASCADE,
  dose_date date NOT NULL,
  status varchar(16) NOT NULL CHECK (status IN ('TAKEN', 'SKIPPED')),
  taken_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  marked_by bigint NOT NULL REFERENCES portal_account,
  UNIQUE (plan_id, dose_date)
);
