package com.community.portal.calendar;

import com.community.portal.identity.Actor;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
@RequestMapping("/resident/calendar/memos")
class CalendarMemoController {
  private final CalendarMemos memos;
  private final ZoneId zone;

  CalendarMemoController(CalendarMemos memos, ZoneId zone) {
    this.memos = memos;
    this.zone = zone;
  }

  @GetMapping("/new")
  String newMemo(
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
      @RequestParam(defaultValue = "false") boolean memoOnly,
      Model model) {
    LocalDate selected = date == null ? LocalDate.now(zone) : CalendarMemos.validDate(date);
    addNavigation(model, selected, memoOnly);
    model.addAttribute("date", selected);
    return "calendar/memo-form";
  }

  @PostMapping
  String create(
      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
      @RequestParam String title,
      @RequestParam(defaultValue = "") String body,
      @RequestParam(defaultValue = "false") boolean memoOnly,
      @ModelAttribute("currentActor") Actor actor) {
    memos.create(date, title, body, actor);
    return "redirect:" + calendarLink(date, memoOnly);
  }

  @GetMapping("/{id}")
  String detail(
      @PathVariable long id,
      @RequestParam(defaultValue = "false") boolean memoOnly,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    addMemo(model, memos.get(id, actor), memoOnly);
    return "calendar/memo-detail";
  }

  @GetMapping("/{id}/edit")
  String edit(
      @PathVariable long id,
      @RequestParam(defaultValue = "false") boolean memoOnly,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    var memo = memos.get(id, actor);
    addMemo(model, memo, memoOnly);
    model.addAttribute("date", memo.date());
    return "calendar/memo-form";
  }

  @PostMapping("/{id}/edit")
  String update(
      @PathVariable long id,
      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
      @RequestParam String title,
      @RequestParam(defaultValue = "") String body,
      @RequestParam(defaultValue = "false") boolean memoOnly,
      @ModelAttribute("currentActor") Actor actor) {
    memos.update(id, date, title, body, actor);
    return "redirect:" + calendarLink(date, memoOnly);
  }

  @GetMapping("/{id}/delete")
  String confirmDelete(
      @PathVariable long id,
      @RequestParam(defaultValue = "false") boolean memoOnly,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    addMemo(model, memos.get(id, actor), memoOnly);
    model.addAttribute("confirmDelete", true);
    return "calendar/memo-detail";
  }

  @PostMapping("/{id}/delete")
  String delete(
      @PathVariable long id,
      @RequestParam(defaultValue = "false") boolean memoOnly,
      @ModelAttribute("currentActor") Actor actor) {
    return "redirect:" + calendarLink(memos.delete(id, actor), memoOnly);
  }

  private static void addMemo(Model model, CalendarMemos.Memo memo, boolean memoOnly) {
    model.addAttribute("memo", memo);
    addNavigation(model, memo.date(), memoOnly);
  }

  private static void addNavigation(Model model, LocalDate date, boolean memoOnly) {
    model.addAttribute("memoOnly", memoOnly);
    model.addAttribute("calendarLink", calendarLink(date, memoOnly));
  }

  private static String calendarLink(LocalDate date, boolean memoOnly) {
    return "/resident/calendar?month="
        + YearMonth.from(date)
        + (memoOnly ? "&category=MEMO" : "")
        + "&date="
        + date
        + "#agenda";
  }
}
