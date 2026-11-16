package com.community.portal.household;

import java.util.List;

public final class FamilyPermission {
  private FamilyPermission() {}

  public enum ObjectKind {
    MEMBER("家庭成员"),
    PET("宠物"),
    CONTACT("联系人");

    public final String label;

    ObjectKind(String label) {
      this.label = label;
    }
  }

  public enum UtilityKind {
    WATER("水费"),
    ELECTRICITY("电费");

    public final String label;

    UtilityKind(String label) {
      this.label = label;
    }
  }

  public enum Area {
    MEAL("社区助餐"),
    PET_CARE("宠物照护"),
    CONVENIENCE("便民服务"),
    UTILITY("水电账单");

    public final String label;

    Area(String label) {
      this.label = label;
    }

    boolean supports(ObjectKind kind) {
      return switch (this) {
        case MEAL -> kind == ObjectKind.MEMBER || kind == ObjectKind.CONTACT;
        case PET_CARE -> kind == ObjectKind.PET || kind == ObjectKind.CONTACT;
        case CONVENIENCE -> kind != ObjectKind.PET;
        case UTILITY -> false;
      };
    }
  }

  public enum Action {
    VIEW_RECORD("查看记录"),
    CREATE_SERVICE("创建服务"),
    RESCHEDULE("修改或改约"),
    CANCEL("取消"),
    RECEIVE_ALERT("接收异常提醒"),
    CONTACT("担任联系人"),
    CONFIRM("确认变更或费用"),
    VIEW_BILL("查看账单"),
    RECEIVE_BILL("接收水电提醒"),
    PAYMENT_FEEDBACK("提交缴费反馈");

    public final String label;

    Action(String label) {
      this.label = label;
    }

    public static List<Action> services() {
      return List.of(
          VIEW_RECORD, CREATE_SERVICE, RESCHEDULE, CANCEL, RECEIVE_ALERT, CONTACT, CONFIRM);
    }

    public static List<Action> utilities() {
      return List.of(VIEW_BILL, RECEIVE_BILL, PAYMENT_FEEDBACK);
    }
  }
}
