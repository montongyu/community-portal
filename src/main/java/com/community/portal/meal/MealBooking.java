package com.community.portal.meal;

public enum MealBooking {
  PICKUP_IMMEDIATE(MealMode.DINE_IN, true, "立即取餐"),
  PICKUP_SCHEDULED(MealMode.DINE_IN, false, "预约取餐"),
  DELIVERY_IMMEDIATE(MealMode.DELIVERY, true, "立即送达"),
  DELIVERY_SCHEDULED(MealMode.DELIVERY, false, "预约送餐");

  public final MealMode mode;
  public final boolean immediate;
  public final String label;

  MealBooking(MealMode mode, boolean immediate, String label) {
    this.mode = mode;
    this.immediate = immediate;
    this.label = label;
  }

  public String fulfillmentLabel() {
    return mode == MealMode.DELIVERY ? "送餐到家" : "到店取餐";
  }
}
