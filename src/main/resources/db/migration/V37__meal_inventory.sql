ALTER TABLE meal_dish
  ADD COLUMN description varchar(600) NOT NULL DEFAULT '',
  ADD UNIQUE (restaurant_id, id);
ALTER TABLE meal_variant ADD COLUMN price numeric(10,2) CHECK (price >= 0);

-- Missing totals identify legacy supply that had no numeric limit.
CREATE TABLE meal_inventory (
  restaurant_id bigint NOT NULL,
  dish_id bigint NOT NULL,
  slot_id bigint NOT NULL,
  total_quantity integer CHECK (total_quantity >= 0),
  stopped boolean NOT NULL DEFAULT false,
  PRIMARY KEY (dish_id, slot_id),
  FOREIGN KEY (restaurant_id, dish_id) REFERENCES meal_dish (restaurant_id, id) ON DELETE CASCADE,
  FOREIGN KEY (restaurant_id, slot_id) REFERENCES meal_slot (restaurant_id, id) ON DELETE CASCADE
);

CREATE INDEX meal_inventory_slot ON meal_inventory (slot_id, dish_id);
