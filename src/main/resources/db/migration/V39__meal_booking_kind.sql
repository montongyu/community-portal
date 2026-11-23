ALTER TABLE meal_order ADD COLUMN booking_kind varchar(24);

ALTER TABLE meal_order ADD CONSTRAINT meal_order_booking_kind_check CHECK (
  booking_kind IS NULL
  OR (mode = 'DINE_IN' AND booking_kind IN ('PICKUP_IMMEDIATE', 'PICKUP_SCHEDULED'))
  OR (mode = 'DELIVERY' AND booking_kind IN ('DELIVERY_IMMEDIATE', 'DELIVERY_SCHEDULED'))
);
