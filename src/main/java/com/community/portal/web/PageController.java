package com.community.portal.web;

import com.community.portal.identity.Actor;
import com.community.portal.identity.IdentityService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.server.ResponseStatusException;

@Controller
public class PageController {
  private final IdentityService identities;
  private final JdbcClient jdbc;
  private final ApplicationAvailability availability;
  private final boolean demo;

  public PageController(
      IdentityService identities,
      JdbcClient jdbc,
      ApplicationAvailability availability,
      @Value("${app.demo.enabled:false}") boolean demo) {
    this.identities = identities;
    this.jdbc = jdbc;
    this.availability = availability;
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
    return authentication == null ? "login" : "redirect:/";
  }

  @GetMapping("/")
  String home(Authentication authentication, HttpServletRequest request) {
    return identities
        .active(authentication, request.getSession(false))
        .map(actor -> "redirect:" + actor.role().getPath())
        .orElseGet(
            () -> {
              List<Actor> options = identities.choices(authentication.getName());
              if (options.size() == 1) {
                Actor actor =
                    identities.select(
                        authentication.getName(),
                        options.getFirst().membershipId(),
                        request.getSession());
                return "redirect:" + actor.role().getPath();
              }
              return "redirect:/roles";
            });
  }

  @GetMapping("/roles")
  String roles(Authentication authentication, Model model) {
    model.addAttribute("roles", identities.choices(authentication.getName()));
    return "roles";
  }

  @PostMapping("/roles")
  String choose(
      @RequestParam long membershipId, Authentication authentication, HttpSession session) {
    Actor actor = identities.select(authentication.getName(), membershipId, session);
    return "redirect:" + actor.role().getPath();
  }

  @GetMapping({
    "/resident",
    "/admin",
    "/partner",
    "/staff/restaurant",
    "/staff/courier",
    "/staff/carer"
  })
  String workspace() {
    return "workspace";
  }

  @RequestMapping("/access-denied")
  @ResponseStatus(HttpStatus.FORBIDDEN)
  String forbidden(Model model) {
    model.addAttribute("message", "当前身份没有访问此页面或执行此操作的权限。");
    return "problem";
  }
}
