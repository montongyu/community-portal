package com.community.portal.calendar;

import com.community.portal.calendar.CalendarEntry.Category;
import com.community.portal.calendar.CalendarEntry.Subject;
import com.community.portal.identity.Actor;
import com.community.portal.identity.SecurityConfig;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/calendar")
public class MobileCalendarController {
  private final ResidentCalendar calendar;
  private final CalendarMemos memos;
  private final ZoneId zone;

  MobileCalendarController(ResidentCalendar calendar, CalendarMemos memos, ZoneId zone) {
    this.calendar = calendar;
    this.memos = memos;
    this.zone = zone;
  }

  record CategoryOption(Category id, String label) {}

  record Destination(Category category, long id) {}

  record Entry(
      Destination destination,
      String title,
      Subject subject,
      String status,
      String tone,
      String nextStep,
      String timeLabel) {}

  record Day(LocalDate date, boolean inMonth, List<Entry> entries) {}

  record Month(
      String month,
      LocalDate today,
      LocalDate date,
      String previous,
      String next,
      List<Day> days,
      List<CategoryOption> categories,
      List<Subject> subjects,
      List<String> statuses,
      int count) {}

  record MemoInput(LocalDate date, String title, String body) {}

  record Saved(long id, LocalDate date) {}

  @GetMapping
  Month month(
      @RequestParam(required = false) YearMonth month,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
      @RequestParam(required = false) Category category,
      @RequestParam(required = false) String subject,
      @RequestParam(required = false) String status,
      @ModelAttribute("currentActor") Actor actor) {
    var selection = CalendarSelection.of(month, date, category, subject, status, zone);
    var view = calendar.load(selection.month(), selection.filters(), actor);
    return new Month(
        selection.month().month().toString(),
        selection.today(),
        selection.date(),
        string(selection.previous()),
        string(selection.next()),
        view.days().stream()
            .map(
                day ->
                    new Day(
                        day.date(),
                        day.inMonth(),
                        day.entries().stream()
                            .map(
                                entry ->
                                    new Entry(
                                        new Destination(entry.category(), entry.id()),
                                        entry.title(),
                                        entry.subject(),
                                        entry.status(),
                                        entry.tone().css(),
                                        entry.nextStep(),
                                        entry.timeLabel()))
                            .toList()))
            .toList(),
        view.categories().stream().map(c -> new CategoryOption(c, c.label)).toList(),
        view.subjects(),
        view.statuses(),
        view.count());
  }

  @GetMapping("/memos/{id}")
  CalendarMemos.Memo memo(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    return memos.get(id, actor);
  }

  @PostMapping("/memos")
  @ResponseStatus(HttpStatus.CREATED)
  Saved create(@RequestBody MemoInput input, @ModelAttribute("currentActor") Actor actor) {
    return new Saved(memos.create(input.date(), input.title(), input.body(), actor), input.date());
  }

  @PutMapping("/memos/{id}")
  Saved update(
      @PathVariable long id,
      @RequestBody MemoInput input,
      @ModelAttribute("currentActor") Actor actor) {
    memos.update(id, input.date(), input.title(), input.body(), actor);
    return new Saved(id, input.date());
  }

  @DeleteMapping("/memos/{id}")
  Saved delete(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    return new Saved(id, memos.delete(id, actor));
  }

  private static String string(YearMonth month) {
    return month == null ? null : month.toString();
  }
}
