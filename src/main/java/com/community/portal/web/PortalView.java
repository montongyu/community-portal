package com.community.portal.web;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.springframework.stereotype.Component;

@Component("portalView")
public class PortalView {
  public enum Tone {
    PENDING,
    ACTIVE,
    DONE,
    ALERT,
    CLOSED,
    NEUTRAL;

    public String css() {
      return name().toLowerCase(Locale.ROOT);
    }
  }

  private final ZoneId zone;
  private static final DateTimeFormatter FULL = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
  private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("MM-dd HH:mm");
  private static final DateTimeFormatter WITH_YEAR =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
  private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

  PortalView(ZoneId zone) {
    this.zone = zone;
  }

  public static Tone classify(String domain, String code) {
    if (code == null) return Tone.NEUTRAL;
    return switch (domain + "/" + code) {
      case "meal/ARRIVED",
          "meal/DINED",
          "meal/CONFIRMED",
          "bill/CONFIRMED",
          "pet/VERIFIED",
          "repair/COMPLETED",
          "incident/RESOLVED",
          "reminder/RESOLVED",
          "approval/ENABLED",
          "approval/APPROVED" ->
          Tone.DONE;
      case "meal/RESERVED",
          "pet/OPEN",
          "bill/WAITING",
          "bill/RECHECK",
          "bill/PENDING",
          "repair/SUBMITTED",
          "repair/ACCEPTED",
          "incident/PENDING",
          "reminder/OPEN",
          "reminder/CHECK",
          "approval/PENDING",
          "approval/REVIEW_REQUIRED" ->
          Tone.PENDING;
      case "bill/RETURNED" -> Tone.ALERT;
      case "meal/CANCELLED",
          "pet/TERMINATED",
          "repair/MERGED",
          "incident/CLOSED",
          "approval/SUPERSEDED",
          "approval/REJECTED",
          "approval/DISABLED" ->
          Tone.CLOSED;
      case "incident/PROCESSING",
          "incident/WAITING_RESIDENT",
          "incident/WAITING_PARTNER",
          "reminder/FOLLOW_UP",
          "meal/ACCEPTED",
          "meal/COOKING",
          "meal/READY",
          "meal/PICKED_UP",
          "meal/IN_TRANSIT",
          "meal/DELIVERED",
          "meal/SUBSTITUTION",
          "pet/CONFIRMED",
          "pet/ARRIVED",
          "pet/LEFT",
          "repair/ASSIGNED",
          "repair/AWAITING_INSPECTION" ->
          Tone.ACTIVE;
      default -> Tone.NEUTRAL;
    };
  }

  public String tone(String domain, Object code) {
    return classify(domain, code == null ? null : code.toString()).css();
  }

  public String full(OffsetDateTime value) {
    return value == null ? "暂无可核实时间" : FULL.format(value.atZoneSameInstant(zone));
  }

  public String compact(OffsetDateTime value) {
    return compact(value, LocalDate.now(zone));
  }

  String compact(OffsetDateTime value, LocalDate today) {
    if (value == null) return full(null);
    var local = value.atZoneSameInstant(zone);
    if (local.getYear() != today.getYear()) return WITH_YEAR.format(local);
    if (local.toLocalDate().equals(today)) return "今天" + TIME.format(local);
    if (local.toLocalDate().equals(today.minusDays(1))) return "昨天" + TIME.format(local);
    return SHORT.format(local);
  }

  public String waiting(OffsetDateTime started) {
    if (started == null) return full(null);
    long minutes = Duration.between(started, OffsetDateTime.now(zone)).toMinutes();
    if (minutes < 0) return compact(started);
    if (minutes < 60) return minutes == 0 ? "不足 1 分钟" : minutes + " 分钟";
    if (minutes < 1440) return minutes / 60 + " 小时";
    return minutes / 1440 + " 天";
  }

  public String words(String key) {
    return switch (key) {
      case "bindUtility" -> "申请绑定水电户号";
      case "resubmitReview" -> "修改后重新提交审核";
      case "handoff" -> "权限收回后的待办交接";
      case "received" -> "收到时间";
      default -> throw new IllegalArgumentException("Unknown portal term");
    };
  }
}
