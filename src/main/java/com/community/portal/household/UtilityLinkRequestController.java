package com.community.portal.household;

import com.community.portal.household.FamilyPermission.UtilityKind;
import com.community.portal.household.UtilityLinkRequests.Decision;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
class UtilityLinkRequestController {
  private final UtilityLinkRequests requests;

  UtilityLinkRequestController(UtilityLinkRequests requests) {
    this.requests = requests;
  }

  @GetMapping("/admin/utilities")
  String manage() {
    return "redirect:/admin/bills";
  }

  @GetMapping("/resident/bills/link-requests/new")
  String form(
      @RequestParam(required = false) Long previous,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    model.addAttribute("households", requests.owned(actor));
    model.addAttribute("kinds", UtilityKind.values());
    model.addAttribute("original", previous == null ? null : requests.get(previous, actor, false));
    return "household/utility-link-form";
  }

  @PostMapping("/resident/bills/link-requests")
  String submit(
      @RequestParam long household,
      @RequestParam UtilityKind kind,
      @RequestParam String number,
      @RequestParam String address,
      @RequestParam(required = false) String note,
      @RequestParam(required = false) Long previous,
      @ModelAttribute("currentActor") Actor actor) {
    long id = requests.submit(household, kind, number, address, note, previous, actor);
    return "redirect:/resident/bills/link-requests/" + id;
  }

  @GetMapping("/resident/bills/link-requests")
  String mine(@ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("requests", requests.list(actor, null));
    return "household/utility-link-history";
  }

  @GetMapping({"/resident/bills/link-requests/{id}", "/admin/utility-links/requests/{id}"})
  String detail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("request", requests.get(id, actor, false));
    model.addAttribute("reviewing", actor.role() == Role.ADMIN);
    return "household/utility-link-request";
  }

  @PostMapping("/admin/utility-links/requests/{id}")
  String review(
      @PathVariable long id,
      @RequestParam Decision decision,
      @RequestParam String note,
      @ModelAttribute("currentActor") Actor actor) {
    requests.review(id, decision, note, actor);
    return "redirect:/admin/utility-links/requests/" + id;
  }
}
