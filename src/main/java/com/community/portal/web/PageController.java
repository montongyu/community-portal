package com.community.portal.web;

import com.community.portal.bill.ResidentInbox;
import com.community.portal.identity.Actor;
import com.community.portal.identity.IdentityService;
import com.community.portal.identity.Role;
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

  public PageController(
      IdentityService identities,
      JdbcClient jdbc,
      ApplicationAvailability availability,
      ResidentInbox inbox) {
    this.identities = identities;
    this.jdbc = jdbc;
    this.availability = availability;
    this.inbox = inbox;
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
  String workspace(@ModelAttribute("currentActor") Actor actor, Model model) {
    String pending =
        switch (actor.role()) {
          case ADMIN ->
              """
          SELECT count(*) FROM repair_order r WHERE r.community_id=:community
            AND (r.status='SUBMITTED' OR (r.status='AWAITING_INSPECTION'
              AND r.service_category IN ('LIGHTING','DRAINAGE')))
            AND NOT EXISTS (SELECT 1 FROM repair_public_merge m WHERE m.original_id=r.id)
          """;
          case PARTNER ->
              """
          SELECT count(*) FROM repair_order WHERE community_id=:community AND assignee_account_id=:account
            AND status='ASSIGNED'
          """;
          case RESTAURANT ->
              """
          SELECT count(*) FROM meal_order o JOIN meal_restaurant_staff s ON s.restaurant_id=o.restaurant_id
            WHERE o.community_id=:community AND s.account_id=:account AND o.status='RESERVED'
          """;
          case COURIER ->
              """
          SELECT count(*) FROM meal_order WHERE community_id=:community AND courier_account_id=:account
            AND status IN ('READY','PICKED_UP','IN_TRANSIT')
          """;
          case CARER ->
              """
          SELECT count(*) FROM pet_task t JOIN pet_application p ON p.id=t.selected_id AND p.task_id=t.id
            WHERE t.community_id=:community AND p.carer_id=:account
              AND t.state IN ('SELECTED','CONFIRMED','ARRIVED')
          """;
          case RESIDENT -> throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        };
    var query = jdbc.sql(pending).param("community", actor.communityId());
    if (actor.role() != Role.ADMIN) {
      query.param("account", actor.accountId());
    }
    model.addAttribute("workCount", query.query(Long.class).single());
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
