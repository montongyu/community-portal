CREATE TABLE meal_restaurant (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  community_id bigint NOT NULL REFERENCES community,
  name varchar(120) NOT NULL,
  address varchar(250) NOT NULL,
  UNIQUE (community_id, name),
  UNIQUE (community_id, id)
);

CREATE TABLE meal_restaurant_staff (
  restaurant_id bigint NOT NULL REFERENCES meal_restaurant,
  account_id bigint NOT NULL REFERENCES portal_account,
  PRIMARY KEY (restaurant_id, account_id)
);

CREATE TABLE meal_dish (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  restaurant_id bigint NOT NULL REFERENCES meal_restaurant,
  name varchar(120) NOT NULL,
  price numeric(10,2) NOT NULL CHECK (price >= 0),
  ingredients varchar(500) NOT NULL,
  proof_note varchar(500) NOT NULL,
  elder_note varchar(350) NOT NULL,
  child_note varchar(350) NOT NULL,
  elder_recommended boolean NOT NULL DEFAULT false,
  child_recommended boolean NOT NULL DEFAULT false,
  UNIQUE (restaurant_id, name)
);

CREATE TABLE meal_asset (
  dish_id bigint NOT NULL REFERENCES meal_dish,
  purpose varchar(12) NOT NULL CHECK (purpose IN ('PHOTO', 'PROOF')),
  storage_key uuid NOT NULL UNIQUE,
  media_type varchar(32) NOT NULL CHECK (media_type IN ('image/jpeg', 'image/png')),
  PRIMARY KEY (dish_id, purpose)
);

CREATE TABLE meal_variant (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  dish_id bigint NOT NULL REFERENCES meal_dish,
  portion varchar(80) NOT NULL,
  texture varchar(80) NOT NULL,
  enabled boolean NOT NULL DEFAULT true,
  UNIQUE (dish_id, portion, texture)
);

CREATE TABLE meal_slot (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  restaurant_id bigint NOT NULL REFERENCES meal_restaurant,
  service_date date NOT NULL,
  start_time time(0) NOT NULL,
  end_time time(0) NOT NULL CHECK (end_time > start_time),
  is_open boolean NOT NULL DEFAULT true,
  UNIQUE (restaurant_id, service_date, start_time, end_time),
  UNIQUE (restaurant_id, id)
);

CREATE TABLE meal_supply (
  variant_id bigint NOT NULL REFERENCES meal_variant,
  slot_id bigint NOT NULL REFERENCES meal_slot,
  status varchar(16) NOT NULL CHECK (status IN ('AVAILABLE', 'SOLD_OUT', 'UNAVAILABLE')),
  PRIMARY KEY (variant_id, slot_id)
);

CREATE TABLE meal_order (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  community_id bigint NOT NULL,
  restaurant_id bigint NOT NULL,
  slot_id bigint NOT NULL,
  household_id bigint NOT NULL,
  diner_id bigint NOT NULL,
  created_by bigint NOT NULL REFERENCES portal_account,
  request_key uuid NOT NULL,
  mode varchar(12) NOT NULL CHECK (mode IN ('DINE_IN', 'DELIVERY')),
  status varchar(16) NOT NULL CHECK (status IN ('RESERVED', 'ACCEPTED', 'COOKING', 'READY',
    'ARRIVED', 'DINED', 'PICKED_UP', 'IN_TRANSIT', 'DELIVERED', 'CONFIRMED')),
  restaurant_name varchar(120) NOT NULL,
  restaurant_address varchar(250) NOT NULL,
  service_date date NOT NULL,
  start_time time(0) NOT NULL,
  end_time time(0) NOT NULL,
  diner_name varchar(80) NOT NULL,
  preferences varchar(250) NOT NULL,
  restrictions varchar(250) NOT NULL,
  delivery_address varchar(250),
  contact_name varchar(80) NOT NULL,
  contact_phone varchar(80) NOT NULL,
  courier_account_id bigint REFERENCES portal_account,
  created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE (created_by, request_key),
  FOREIGN KEY (community_id, restaurant_id) REFERENCES meal_restaurant (community_id, id),
  FOREIGN KEY (restaurant_id, slot_id) REFERENCES meal_slot (restaurant_id, id),
  FOREIGN KEY (household_id, diner_id) REFERENCES household_item (household_id, id),
  CHECK ((mode = 'DELIVERY') = (delivery_address IS NOT NULL)),
  CHECK (mode = 'DELIVERY' OR courier_account_id IS NULL)
);

CREATE TABLE meal_order_line (
  order_id bigint NOT NULL REFERENCES meal_order,
  variant_id bigint NOT NULL REFERENCES meal_variant,
  dish_name varchar(120) NOT NULL,
  ingredients varchar(500) NOT NULL,
  portion varchar(80) NOT NULL,
  texture varchar(80) NOT NULL,
  unit_price numeric(10,2) NOT NULL,
  quantity integer NOT NULL CHECK (quantity BETWEEN 1 AND 99),
  PRIMARY KEY (order_id, variant_id)
);

CREATE TABLE meal_event (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  order_id bigint NOT NULL REFERENCES meal_order,
  status varchar(16) NOT NULL,
  actor_account_id bigint NOT NULL REFERENCES portal_account,
  actor_name varchar(80) NOT NULL,
  actor_role varchar(24) NOT NULL,
  note varchar(250) NOT NULL,
  occurred_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX meal_order_household ON meal_order (community_id, diner_id, id DESC);
CREATE INDEX meal_order_restaurant ON meal_order (restaurant_id, id DESC);
CREATE INDEX meal_order_courier ON meal_order (community_id, courier_account_id, id DESC);
CREATE INDEX meal_event_order ON meal_event (order_id, id);
