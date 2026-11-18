package com.community.portal.bill;

import com.community.portal.bill.ManualUtilityReminders.Outcome;
import com.community.portal.bill.ResidentInbox.Filter;
import com.community.portal.identity.Actor;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
class InboxController {
  private final ResidentInbox inbox;
  private final ManualUtilityReminders reminders;
  private final IncidentCases incidents;
  private final ZoneId zone;

  InboxController(
      ResidentInbox inbox, ManualUtilityReminders reminders, IncidentCases incidents, ZoneId zone) {
    this.inbox = inbox;
    this.reminders = reminders;
    this.incidents = incidents;
    this.zone = zone;
  }

  @GetMapping("/resident/messages")
  String list(
      @RequestParam(defaultValue = "ALL") Filter filter,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    model.addAttribute("filter", filter);
    model.addAttribute("filters", Filter.values());
    model.addAttribute("messages", inbox.list(filter, actor));
    return "messages/list";
  }

  @GetMapping("/resident/messages/{id}")
  String detail(
      @PathVariable long id,
      @RequestParam(defaultValue = "ALL") Filter filter,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    model.addAttribute("filter", filter);
    var message = inbox.detail(id, actor);
    model.addAttribute("message", message);
    if (message.manual()) {
      model.addAttribute("manualReminder", reminders.residentReminder(message.manualReminderId()));
      model.addAttribute("incidentId", incidents.linked(message.manualReminderId(), actor));
      model.addAttribute("feedback", reminders.residentFeedback(id));
      model.addAttribute("outcomes", Outcome.values());
    }
    model.addAttribute("today", LocalDate.now(zone));
    return "messages/detail";
  }

  @PostMapping("/resident/messages/{id}/read")
  String read(
      @PathVariable long id,
      @RequestParam(defaultValue = "ALL") Filter filter,
      @ModelAttribute("currentActor") Actor actor) {
    inbox.markRead(id, actor);
    return "redirect:/resident/messages/" + id + "?filter=" + filter.name();
  }

  @PostMapping("/resident/messages/{id}/feedback")
  String feedback(
      @PathVariable long id,
      @RequestParam Outcome outcome,
      @RequestParam String note,
      @RequestParam(defaultValue = "ALL") Filter filter,
      @ModelAttribute("currentActor") Actor actor) {
    reminders.feedback(id, outcome, note, actor);
    return "redirect:/resident/messages/" + id + "?filter=" + filter.name();
  }
}
