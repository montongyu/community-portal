package com.community.portal.calendar;

import com.community.portal.web.PortalView;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public record CalendarEntry(
    Category category,
    long id,
    String title,
    Subject subject,
    String status,
    PortalView.Tone tone,
    String nextStep,
    LocalDateTime startsAt,
    LocalDateTime endsAt) {
  private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm");
  private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

  public CalendarEntry(
      Category category,
      long id,
      String title,
      Subject subject,
      String status,
      String nextStep,
      LocalDateTime startsAt,
      LocalDateTime endsAt) {
    this(category, id, title, subject, status, PortalView.Tone.NEUTRAL, nextStep, startsAt, endsAt);
  }

  public String cellTime() {
    return allDay() ? "全天" : TIME.format(startsAt);
  }

  public enum Category {
    HEALTH("健康与用药", "/resident/health#med-"),
    MEAL("社区助餐", "/resident/meals/orders/"),
    PET("宠物照护", "/resident/pets/"),
    REPAIR("报修与便民", "/resident/repairs/"),
    BILL("水电账单", "/resident/bills/"),
    MEMO("备忘录", "/resident/calendar/memos/");

    public final String label;
    private final String detailPrefix;

    Category(String label, String detailPrefix) {
      this.label = label;
      this.detailPrefix = detailPrefix;
    }
  }

  public record Subject(String key, String label) {}

  LocalDate dayIn(CalendarMonth month) {
    LocalDate day = startsAt.toLocalDate();
    return day.isBefore(month.firstDay()) ? month.firstDay() : day;
  }

  public boolean allDay() {
    return endsAt == null;
  }

  public String timeLabel() {
    if (allDay()) {
      return "全天";
    }
    if (startsAt.toLocalDate().equals(endsAt.toLocalDate())) {
      return TIME.format(startsAt) + "–" + TIME.format(endsAt);
    }
    return DATE_TIME.format(startsAt) + " 至 " + DATE_TIME.format(endsAt);
  }

  public String href() {
    return category.detailPrefix + id;
  }
}
