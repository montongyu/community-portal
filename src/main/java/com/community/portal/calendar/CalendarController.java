package com.community.portal.calendar;

import com.community.portal.calendar.CalendarEntry.Category;
import com.community.portal.identity.Actor;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

@Controller
class CalendarController {
  private final ResidentCalendar calendar;
  private final ZoneId zone;

  CalendarController(ResidentCalendar calendar, ZoneId zone) {
    this.calendar = calendar;
    this.zone = zone;
  }

  @GetMapping("/resident/calendar")
  String month(
      @RequestParam(required = false) YearMonth month,
      @RequestParam(required = false) LocalDate date,
      @RequestParam(required = false) Category category,
      @RequestParam(required = false) String subject,
      @RequestParam(required = false) String status,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    LocalDate today = LocalDate.now(zone);
    YearMonth selected = month == null ? YearMonth.from(date == null ? today : date) : month;
    if (selected.getYear() < 1 || selected.getYear() > 9999) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择有效的年月。");
    }
    var filters = new ResidentCalendar.Filters(category, emptyToNull(subject), emptyToNull(status));
    LocalDate day =
        date != null && YearMonth.from(date).equals(selected)
            ? date
            : YearMonth.from(today).equals(selected) ? today : selected.atDay(1);
    var view = calendar.load(new CalendarMonth(selected, zone), filters, actor);
    model.addAttribute("month", selected);
    model.addAttribute("monthView", view);
    model.addAttribute("selectedDate", day);
    model.addAttribute(
        "agenda",
        view.days().stream()
            .filter(item -> item.date().equals(day))
            .findFirst()
            .orElseThrow()
            .entries());
    model.addAttribute("filters", filters);
    model.addAttribute(
        "previous",
        selected.getYear() == 1 && selected.getMonthValue() == 1 ? null : selected.minusMonths(1));
    model.addAttribute(
        "next",
        selected.getYear() == 9999 && selected.getMonthValue() == 12
            ? null
            : selected.plusMonths(1));
    model.addAttribute("today", today);
    model.addAttribute("memoDefaultDate", day);
    model.addAttribute("memoOnly", category == Category.MEMO);
    return "calendar/month";
  }

  private static String emptyToNull(String value) {
    return value == null || value.isBlank() ? null : value;
  }
}
