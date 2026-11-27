package com.community.portal.bill;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;

public final class IncidentTypes {
  private IncidentTypes() {}

  public enum Source {
    UTILITY_MANUAL("水电人工提醒", "manual_reminder_id"),
    UTILITY_BILL("账单信息反馈", "utility_bill_issue_id"),
    MEAL("助餐订单", "meal_order_id"),
    PET("宠物照护", "pet_task_id"),
    REPAIR("报修与便民", "repair_order_id"),
    RECURRING("周期发生记录", "recurring_occurrence_id");

    public final String label;

    final String column;

    Source(String label, String column) {
      this.label = label;
      this.column = column;
    }

    public List<Category> categories() {
      return switch (this) {
        case UTILITY_MANUAL ->
            List.of(Category.OUTAGE_CHECK, Category.DISPUTE, Category.ASSISTANCE, Category.OTHER);
        case UTILITY_BILL -> List.of(Category.BILL_DISPUTE);
        case MEAL ->
            List.of(
                Category.NO_RECIPIENT,
                Category.DELIVERY_FAILED,
                Category.SOLD_OUT,
                Category.MEAL_LATE);
        case PET -> List.of(Category.SUPPLIES_LOW, Category.CARER_ABSENT, Category.CARE_ISSUE);
        case REPAIR ->
            List.of(
                Category.SERVICE_ABSENT,
                Category.ISSUE_UNRESOLVED,
                Category.QUOTE_DISPUTE,
                Category.REPAIR_COMPLAINT,
                Category.REPAIR_REWORK,
                Category.PARTNER_UNAVAILABLE);
        case RECURRING -> List.of(Category.GENERATION_FAILED);
      };
    }
  }

  public enum Category {
    OUTAGE_CHECK("停电待核实"),
    DISPUTE("信息争议"),
    BILL_DISPUTE("账单信息争议"),
    ASSISTANCE("需要协助"),
    OTHER("其他异常"),
    NO_RECIPIENT("无人接收"),
    DELIVERY_FAILED("配送失败"),
    SOLD_OUT("菜品售罄待跟进"),
    MEAL_LATE("助餐到访或配送超时"),
    SUPPLIES_LOW("用品不足"),
    CARER_ABSENT("未到场"),
    CARE_ISSUE("照护履约问题"),
    SERVICE_ABSENT("服务未到场"),
    ISSUE_UNRESOLVED("问题未解决"),
    QUOTE_DISPUTE("报价争议"),
    REPAIR_COMPLAINT("服务投诉待核查"),
    REPAIR_REWORK("返工需跟进"),
    PARTNER_UNAVAILABLE("合作人员无法继续处理"),
    GENERATION_FAILED("生成失败");

    public final String label;

    Category(String label) {
      this.label = label;
    }
  }

  public enum Severity {
    LOW("低"),
    NORMAL("一般"),
    HIGH("高"),
    URGENT("紧急");

    public final String label;

    Severity(String label) {
      this.label = label;
    }
  }

  public enum Status {
    PENDING("待受理"),
    PROCESSING("处理中"),
    WAITING_RESIDENT("待用户反馈"),
    WAITING_PARTNER("待协作"),
    RESOLVED("已解决"),
    CLOSED("已关闭");

    public final String label;

    Status(String label) {
      this.label = label;
    }

    public List<Action> available() {
      return switch (this) {
        case PENDING -> List.of(Action.ASSIGN);
        case PROCESSING ->
            List.of(
                Action.TRANSFER,
                Action.CHECK,
                Action.CONTACT,
                Action.WAIT_RESIDENT,
                Action.WAIT_PARTNER,
                Action.FOLLOW_UP,
                Action.SOLVE);
        case WAITING_RESIDENT, WAITING_PARTNER ->
            List.of(
                Action.TRANSFER,
                Action.CHECK,
                Action.CONTACT,
                Action.FOLLOW_UP,
                Action.RESUME,
                Action.SOLVE);
        case RESOLVED -> List.of(Action.FOLLOW_UP, Action.CLOSE, Action.REOPEN);
        case CLOSED -> List.of(Action.REOPEN);
      };
    }
  }

  public enum Action {
    CREATE("登记异常"),
    ASSIGN("分派负责人"),
    TRANSFER("转交负责人"),
    CHECK("登记核查"),
    CONTACT("登记联系"),
    WAIT_RESIDENT("请求居民反馈"),
    WAIT_PARTNER("等待协作"),
    RESUME("继续处理"),
    FEEDBACK("居民反馈"),
    SOLVE("标记已解决"),
    FOLLOW_UP("登记回访"),
    CLOSE("关闭异常"),
    REOPEN("重新打开");

    public final String label;

    Action(String label) {
      this.label = label;
    }

    public boolean selectsHandler() {
      return this == ASSIGN || this == TRANSFER;
    }

    public boolean requiresInternal() {
      return switch (this) {
        case TRANSFER, REOPEN, CHECK, CONTACT, FOLLOW_UP -> true;
        default -> false;
      };
    }

    public boolean requiresPublic() {
      return this == WAIT_RESIDENT || this == SOLVE;
    }

    public String publicLabel() {
      return switch (this) {
        case SOLVE -> "处理结果（居民可见）";
        case WAIT_RESIDENT -> "请居民完成的事项";
        default -> "进度说明（居民可见，可选）";
      };
    }

    public String internalLabel() {
      return switch (this) {
        case TRANSFER -> "转交原因（内部）";
        case REOPEN -> "重开原因（内部）";
        default -> "核查依据或处理记录（内部）";
      };
    }
  }

  public enum Outcome {
    CONFIRMED("已确认处理结果"),
    STILL_PRESENT("问题仍存在");

    public final String label;

    Outcome(String label) {
      this.label = label;
    }
  }

  record Registration(
      Category category,
      @DateTimeFormat(iso = ISO.DATE_TIME) LocalDateTime detectedAt,
      String description,
      Severity severity) {}

  record Filter(
      Source source,
      @DateTimeFormat(iso = ISO.DATE) LocalDate from,
      @DateTimeFormat(iso = ISO.DATE) LocalDate through,
      Severity severity,
      Long handlerId,
      Status status) {}

  record Update(
      int revision, Action action, Long handlerId, String publicNote, String internalNote) {}
}
