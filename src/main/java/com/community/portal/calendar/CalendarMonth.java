package com.community.portal.calendar;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;

public record CalendarMonth(YearMonth month, ZoneId zone) {
  public LocalDate firstDay() {
    return month.atDay(1);
  }

  public LocalDate nextMonthFirstDay() {
    return month.plusMonths(1).atDay(1);
  }

  public OffsetDateTime startsAt() {
    return firstDay().atStartOfDay(zone).toOffsetDateTime();
  }

  public OffsetDateTime endsAt() {
    return nextMonthFirstDay().atStartOfDay(zone).toOffsetDateTime();
  }
}
