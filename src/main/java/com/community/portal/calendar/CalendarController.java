package com.community.portal.calendar;

import com.community.portal.calendar.CalendarEntry.Category;
import com.community.portal.identity.Actor;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestParam;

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
    var selection = CalendarSelection.of(month, date, category, subject, status, zone);
    var view = calendar.load(selection.month(), selection.filters(), actor);
    LocalDate day = selection.date();
    model.addAttribute("month", selection.month().month());
    model.addAttribute("monthView", view);
    model.addAttribute("selectedDate", day);
    model.addAttribute(
        "agenda",
        view.days().stream()
            .filter(item -> item.date().equals(day))
            .findFirst()
            .orElseThrow()
            .entries());
    model.addAttribute("filters", selection.filters());
    model.addAttribute("previous", selection.previous());
    model.addAttribute("next", selection.next());
    model.addAttribute("today", selection.today());
    model.addAttribute("memoDefaultDate", day);
    model.addAttribute("memoOnly", category == Category.MEMO);
    return "calendar/month";
  }
}
