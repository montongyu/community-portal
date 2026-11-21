package com.community.portal.web;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.SquareEvents.CapacityMode;
import com.community.portal.web.SquareEvents.Event;
import com.community.portal.web.SquareEvents.Form;
import jakarta.servlet.http.HttpServletResponse;
import java.time.ZoneId;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.server.ResponseStatusException;

@Controller
@RequestMapping("/admin/square/events")
class SquareEventAdminController {
  private final SquareEvents events;
  private final ZoneId zone;

  SquareEventAdminController(SquareEvents events, ZoneId zone) {
    this.events = events;
    this.zone = zone;
  }

  @GetMapping
  String list(@ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("events", events.adminList(actor));
    model.addAttribute("now", events.now());
    return "square/manage-events";
  }

  @GetMapping("/new")
  String newEvent(@ModelAttribute("currentActor") Actor actor, Model model) {
    actor.requireRole(Role.ADMIN);
    return form(null, new Form("", "", "", null, null, CapacityMode.UNLIMITED, null), model);
  }

  @GetMapping("/{id}")
  String detail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    var detail = events.adminDetail(id, actor);
    model.addAttribute("event", detail.event());
    model.addAttribute("entries", detail.entries());
    model.addAttribute("signupHistory", detail.history());
    model.addAttribute("now", events.now());
    return "square/manage-event";
  }

  @GetMapping("/{id}/edit")
  String editForm(@PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    Event event = events.adminDetail(id, actor).event();
    if (event.cancelledAt() != null) return redirect(id);
    return form(
        id,
        new Form(
            event.name(),
            event.description(),
            event.location(),
            event.startsAt().atZoneSameInstant(zone).toLocalDateTime(),
            event.endsAt().atZoneSameInstant(zone).toLocalDateTime(),
            event.capacity() == null ? CapacityMode.UNLIMITED : CapacityMode.LIMITED,
            event.capacity()),
        model);
  }

  @PostMapping({"", "/{id}/edit"})
  String save(
      @PathVariable(required = false) Long id,
      @ModelAttribute("input") Form input,
      BindingResult binding,
      @ModelAttribute("currentActor") Actor actor,
      Model model,
      HttpServletResponse response) {
    actor.requireRole(Role.ADMIN);
    if (id != null) events.adminDetail(id, actor);
    if (binding.hasErrors()) {
      response.setStatus(HttpStatus.BAD_REQUEST.value());
      model.addAttribute("eventError", "请检查起止时间和人数上限的格式。");
      return form(id, input, model);
    }
    try {
      if (id == null) return redirect(events.create(input, actor));
      events.edit(id, input, actor);
      return redirect(id);
    } catch (ResponseStatusException failure) {
      if (failure.getStatusCode() == HttpStatus.NOT_FOUND) throw failure;
      response.setStatus(failure.getStatusCode().value());
      model.addAttribute("eventError", failure.getReason());
      return form(id, input, model);
    }
  }

  @PostMapping("/{id}/cancel")
  String cancel(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    events.cancel(id, actor);
    return redirect(id);
  }

  private static String form(Long id, Form input, Model model) {
    model.addAttribute("eventId", id);
    model.addAttribute("input", input);
    return "square/event-form";
  }

  private static String redirect(long id) {
    return "redirect:/admin/square/events/" + id;
  }
}
