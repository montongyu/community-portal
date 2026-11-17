package com.community.portal.web;

import com.community.portal.bill.ResidentInbox;
import com.community.portal.identity.Actor;
import com.community.portal.identity.IdentityService;
import com.community.portal.identity.Role;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.server.ResponseStatusException;

@Controller
public class PageController {
  private final IdentityService identities;
  private final JdbcClient jdbc;
  private final ApplicationAvailability availability;
  private final ResidentInbox inbox;
  private final boolean demo;

  public PageController(
      IdentityService identities,
      JdbcClient jdbc,
      ApplicationAvailability availability,
      ResidentInbox inbox,
      @Value("${app.demo.enabled:false}") boolean demo) {
    this.identities = identities;
    this.jdbc = jdbc;
    this.availability = availability;
    this.inbox = inbox;
    this.demo = demo;
  }

  @GetMapping("/health")
  @ResponseBody
  String health() {
    if (availability.getReadinessState() != ReadinessState.ACCEPTING_TRAFFIC) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
    }
    jdbc.sql("SELECT 1").query(Integer.class).single();
    return "ready";
  }

  @GetMapping("/login")
  String login(Authentication authentication, Model model) {
    model.addAttribute("demo", demo);
    model.addAttribute("identities", Role.values());
    return identities.active(authentication).isEmpty() ? "login" : "redirect:/";
  }

  @GetMapping("/")
  String home(Authentication authentication) {
    return identities
        .active(authentication)
        .map(actor -> "redirect:" + actor.role().getPath())
        .orElse("redirect:/login");
  }

  @GetMapping({"/admin", "/partner", "/staff/restaurant", "/staff/courier", "/staff/carer"})
  String workspace() {
    return "workspace";
  }

  @GetMapping("/resident")
  String resident(@ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("unreadMessages", inbox.unreadCount(actor));
    return "resident/workspace";
  }

  @RequestMapping("/access-denied")
  @ResponseStatus(HttpStatus.FORBIDDEN)
  String forbidden(Model model) {
    model.addAttribute("message", "当前身份没有访问此页面或执行此操作的权限。");
    return "problem";
  }
}
