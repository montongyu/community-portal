package com.community.portal.bill;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;

final class IncidentTypes {
  private IncidentTypes() {}

  public enum Source {
    UTILITY_MANUAL("水电人工提醒");

    public final String label;

    Source(String label) {
      this.label = label;
    }
  }

  public enum Category {
    OUTAGE_CHECK("停电待核实"),
    DISPUTE("信息争议"),
    ASSISTANCE("需要协助"),
    OTHER("其他异常");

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
