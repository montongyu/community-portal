package com.community.portal.bill;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@ConditionalOnProperty(name = "app.demo.enabled", havingValue = "true")
class ServiceNoticeDemoController {
  private final ServiceNotifications notices;
  private final ZoneId zone;

  ServiceNoticeDemoController(ServiceNotifications notices, ZoneId zone) {
    this.notices = notices;
    this.zone = zone;
  }

  @GetMapping("/admin/service-follow-ups")
  String page(@ModelAttribute("currentActor") Actor actor, Model model) {
    actor.requireRole(Role.ADMIN);
    model.addAttribute("mealGrace", notices.mealGrace());
    model.addAttribute("petGrace", notices.petGrace());
    model.addAttribute("scanAt", LocalDateTime.now(zone).truncatedTo(ChronoUnit.MINUTES));
    return "incident/service-follow-ups";
  }

  @PostMapping("/admin/service-follow-ups")
  String scan(
      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime at,
      @RequestParam(required = false) Long mealId,
      @RequestParam(required = false) Long petId,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    var result = notices.demo(at.atZone(zone).toOffsetDateTime(), mealId, petId, actor);
    redirect.addFlashAttribute(
        "notice", "发现并新建异常 %d 项，投递 %d 条。".formatted(result.cases(), result.messages()));
    return "redirect:/admin/service-follow-ups";
  }
}
