package com.community.portal.calendar;

import com.community.portal.calendar.CalendarEntry.Category;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

record CalendarSelection(
    CalendarMonth month, LocalDate today, LocalDate date, ResidentCalendar.Filters filters) {
  static CalendarSelection of(
      YearMonth month,
      LocalDate date,
      Category category,
      String subject,
      String status,
      ZoneId zone) {
    LocalDate today = LocalDate.now(zone);
    YearMonth selected = month == null ? YearMonth.from(date == null ? today : date) : month;
    if (selected.getYear() < 1 || selected.getYear() > 9999) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择有效的年月。");
    }
    LocalDate day =
        date != null && YearMonth.from(date).equals(selected)
            ? date
            : YearMonth.from(today).equals(selected) ? today : selected.atDay(1);
    return new CalendarSelection(
        new CalendarMonth(selected, zone),
        today,
        day,
        new ResidentCalendar.Filters(category, emptyToNull(subject), emptyToNull(status)));
  }

  YearMonth previous() {
    return month.month().equals(YearMonth.of(1, 1)) ? null : month.month().minusMonths(1);
  }

  YearMonth next() {
    return month.month().equals(YearMonth.of(9999, 12)) ? null : month.month().plusMonths(1);
  }

  private static String emptyToNull(String value) {
    return value == null || value.isBlank() ? null : value;
  }
}
