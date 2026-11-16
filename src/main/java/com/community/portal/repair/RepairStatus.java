package com.community.portal.repair;

public enum RepairStatus {
  SUBMITTED("已提交"),
  ACCEPTED("已受理"),
  ASSIGNED("已派单"),
  AWAITING_INSPECTION("待验收"),
  COMPLETED("已验收");

  public final String label;

  RepairStatus(String label) {
    this.label = label;
  }

  boolean canMoveTo(RepairStatus next) {
    return switch (this) {
      case SUBMITTED -> next == ACCEPTED;
      case ACCEPTED -> next == ASSIGNED;
      case ASSIGNED -> next == AWAITING_INSPECTION;
      case AWAITING_INSPECTION -> next == COMPLETED;
      case COMPLETED -> false;
    };
  }
}
