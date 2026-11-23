ALTER TABLE meal_restaurant ADD COLUMN enabled boolean NOT NULL DEFAULT true,
  ADD COLUMN catalog_revision integer NOT NULL DEFAULT 1;
ALTER TABLE repair_facility ADD COLUMN enabled boolean NOT NULL DEFAULT true,
  ADD COLUMN display_name varchar(120) NOT NULL DEFAULT '',
  ADD COLUMN catalog_revision integer NOT NULL DEFAULT 1;
ALTER TABLE community_role ADD COLUMN delivery_enabled boolean NOT NULL DEFAULT true;
ALTER TABLE repair_partner_profile ADD COLUMN catalog_revision integer NOT NULL DEFAULT 1;

ALTER TABLE repair_order ADD COLUMN facility_code_snapshot varchar(40),
  ADD COLUMN facility_name_snapshot varchar(120), ADD COLUMN facility_location_snapshot varchar(160);
UPDATE repair_order o SET facility_code_snapshot=f.code,
  facility_location_snapshot=f.location, facility_name_snapshot=nullif(f.display_name,'')
  FROM repair_facility f WHERE f.id=o.facility_id AND f.community_id=o.community_id;

CREATE TABLE meal_staff_handoff (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  restaurant_id bigint NOT NULL REFERENCES meal_restaurant,
  previous_id bigint NOT NULL REFERENCES portal_account,
  successor_id bigint REFERENCES portal_account,
  operator_id bigint NOT NULL REFERENCES portal_account,
  reason varchar(400) NOT NULL,
  occurred_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE TABLE meal_staff_handoff_order (
  handoff_id bigint NOT NULL REFERENCES meal_staff_handoff,
  order_id bigint NOT NULL REFERENCES meal_order,
  status varchar(32) NOT NULL,
  PRIMARY KEY (handoff_id, order_id)
);
CREATE TABLE meal_courier_handoff (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  order_id bigint NOT NULL REFERENCES meal_order,
  previous_id bigint NOT NULL REFERENCES portal_account,
  successor_id bigint NOT NULL REFERENCES portal_account,
  operator_id bigint NOT NULL REFERENCES portal_account,
  status varchar(32) NOT NULL,
  reason varchar(70) NOT NULL,
  occurred_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
ALTER TABLE repair_assignment ADD COLUMN previous_status varchar(32);
