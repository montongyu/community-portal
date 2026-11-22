package com.community.portal.meal;

import com.community.portal.identity.Role;

public enum MealStatus {
  RESERVED("已预约", Role.RESIDENT),
  ACCEPTED("餐厅已接单", Role.RESTAURANT),
  COOKING("制作中", Role.RESTAURANT),
  READY("制作完成", Role.RESTAURANT),
  ARRIVED("到店确认 · 已完成", Role.RESTAURANT),
  DINED("就餐完成", Role.RESTAURANT),
  PICKED_UP("配送员已取餐", Role.COURIER),
  IN_TRANSIT("配送中", Role.COURIER),
  DELIVERED("已送达", Role.COURIER),
  CONFIRMED("用户确认", Role.RESIDENT),
  CANCELLED("已取消预约", Role.RESIDENT);

  public final String label;
  final Role operator;

  MealStatus(String label, Role operator) {
    this.label = label;
    this.operator = operator;
  }

  public String labelFor(MealMode mode) {
    if (mode == MealMode.DINE_IN && this == READY) return "制作完成／待到店";
    if (mode == MealMode.DINE_IN && this == ARRIVED) return "到店确认";
    return label;
  }

  MealStatus next(MealMode mode) {
    return switch (this) {
      case RESERVED -> ACCEPTED;
      case ACCEPTED -> COOKING;
      case COOKING -> READY;
      case READY -> mode == MealMode.DINE_IN ? ARRIVED : PICKED_UP;
      case PICKED_UP -> IN_TRANSIT;
      case IN_TRANSIT -> DELIVERED;
      case DELIVERED -> CONFIRMED;
      case ARRIVED, DINED, CONFIRMED, CANCELLED -> null;
    };
  }
}
