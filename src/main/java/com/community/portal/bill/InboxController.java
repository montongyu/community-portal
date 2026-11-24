package com.community.portal.bill;

import com.community.portal.bill.ManualUtilityReminders.Outcome;
import com.community.portal.bill.ResidentInbox.Filter;
import com.community.portal.identity.Actor;
import com.community.portal.web.BusinessList;
import com.community.portal.web.ListContext;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.util.UriComponentsBuilder;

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

  @GetMapping({"/messages", "/resident/messages"})
  String list(
      @RequestParam(defaultValue = "ALL") Filter filter,
      @ModelAttribute BusinessList.Request browse,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    model.addAttribute("filter", filter);
    model.addAttribute("filters", Filter.values());
    var page = inbox.list(filter, browse, actor);
    model.addAttribute("businessPage", page);
    model.addAttribute("messages", page.entries());
    return "messages/list";
  }

  @GetMapping({"/messages/{id}", "/resident/messages/{id}"})
  String detail(
      @PathVariable long id,
      @RequestParam(defaultValue = "ALL") Filter filter,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    model.addAttribute("filter", filter);
    var message = inbox.detail(id, actor);
    model.addAttribute("message", message);
    String target = WorkflowNotices.target(message);
    if (target != null && model.getAttribute("listContext") instanceof ListContext context) {
      var destination = UriComponentsBuilder.fromUriString(target);
      if (destination.build().getQueryParams().containsKey("notice")
          && !context.root().equals(context.back())) {
        target =
            destination
                .queryParam("noticeReturnTo", "{messageList}")
                .encode()
                .buildAndExpand(context.back())
                .toUriString();
      }
    }
    model.addAttribute("progressTarget", target);
    if (message.manual()) {
      model.addAttribute("manualReminder", reminders.residentReminder(message.manualReminderId()));
      model.addAttribute("incidentId", incidents.linked(message.manualReminderId(), actor));
      model.addAttribute("feedback", reminders.residentFeedback(id));
      model.addAttribute("outcomes", Outcome.values());
    }
    model.addAttribute("today", LocalDate.now(zone));
    return "messages/detail";
  }

  @PostMapping(
      value = {"/messages/{id}/read", "/resident/messages/{id}/read"},
      params = "!opened")
  String read(
      @PathVariable long id,
      @RequestParam(defaultValue = "ALL") Filter filter,
      @RequestParam(required = false) String returnTo,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    inbox.markRead(id, actor);
    redirect.addAttribute("filter", filter.name());
    if (returnTo != null) redirect.addAttribute("returnTo", returnTo);
    return "redirect:/messages/" + id;
  }

  record Opened(String readAt) {}

  @PostMapping(value = "/messages/{id}/read", params = "opened")
  @ResponseBody
  Opened opened(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    return new Opened(
        inbox
            .markRead(id, actor)
            .atZoneSameInstant(zone)
            .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
  }

  @GetMapping("/messages/unread")
  @org.springframework.web.bind.annotation.ResponseBody
  org.springframework.http.ResponseEntity<java.util.Map<String, Long>> unread(
      @ModelAttribute("currentActor") Actor actor) {
    return org.springframework.http.ResponseEntity.ok()
        .cacheControl(org.springframework.http.CacheControl.noStore())
        .body(java.util.Map.of("count", inbox.unreadCount(actor)));
  }

  @PostMapping("/messages/read-all")
  String readAll(
      @RequestParam(defaultValue = "ALL") Filter filter,
      @ModelAttribute("currentActor") Actor actor) {
    inbox.markAllRead(actor);
    return "redirect:/messages?filter=" + filter.name();
  }

  @PostMapping("/resident/messages/{id}/feedback")
  String feedback(
      @PathVariable long id,
      @RequestParam Outcome outcome,
      @RequestParam String note,
      @RequestParam(defaultValue = "ALL") Filter filter,
      @ModelAttribute("currentActor") Actor actor) {
    reminders.feedback(id, outcome, note, actor);
    return "redirect:/messages/" + id + "?filter=" + filter.name();
  }
}
