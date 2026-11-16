package com.community.portal.meal;

public enum MealMode {
  DINE_IN("到店用餐"),
  DELIVERY("送餐到家");

  public final String label;

  MealMode(String label) {
    this.label = label;
  }
}
