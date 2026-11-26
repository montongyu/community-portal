package com.community.portal.web;

import com.community.portal.identity.Actor;
import com.community.portal.identity.RegistrationService;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import com.community.portal.web.SquareCommunity.WishStatus;
import com.community.portal.web.SquarePosts.Status;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/admin")
public class MobileAdminController {
  private static final DateTimeFormatter DATE_TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

  private final RegistrationService registrations;
  private final SquarePosts posts;
  private final SquareCommunity community;
  private final SquareEvents events;
  private final ZoneId zone;

  MobileAdminController(
      RegistrationService registrations,
      SquarePosts posts,
      SquareCommunity community,
      SquareEvents events,
      ZoneId zone) {
    this.registrations = registrations;
    this.posts = posts;
    this.community = community;
    this.events = events;
    this.zone = zone;
  }

  record RegistrationView(
      long id,
      String username,
      String displayName,
      String roleLabel,
      String status,
      String registeredAt,
      String note) {}

  record RegistrationPage(List<RegistrationView> entries, int page, int lastPage) {}

  record RegistrationDecisionInput(RegistrationService.Decision decision, String note) {}

  record ReviewPostView(
      long id,
      int version,
      String title,
      String body,
      String category,
      String author,
      String status,
      String statusLabel,
      String createdAt,
      String reason) {}

  record ReviewPostPage(List<ReviewPostView> entries, int page, int lastPage) {}

  record PostDecisionInput(Integer version, Status decision, String reason) {}

  record WishView(
      long id,
      String title,
      String description,
      String status,
      String statusLabel,
      int revision,
      String author,
      long supporters,
      String createdAt) {}

  record WishList(List<WishView> wishes) {}

  record WishProgressInput(int revision, WishStatus status, String note) {}

  record EventView(
      long id,
      String name,
      String location,
      String startsAt,
      String endsAt,
      Integer capacity,
      long signedCount,
      String status,
      boolean cancelled) {}

  record EventList(List<EventView> events) {}

  @GetMapping("/registrations")
  RegistrationPage registrations(
      @RequestParam(defaultValue = "1") int page, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    var res =
        registrations.applications(
            new BusinessList.Request(null, null, null, null, BusinessList.Sort.DEFAULT, page, 20),
            actor);
    return new RegistrationPage(
        res.entries().stream()
            .map(
                a ->
                    new RegistrationView(
                        a.id(),
                        a.username(),
                        a.displayName(),
                        a.role().getLabel(),
                        a.accountStatus(),
                        format(a.registeredAt()),
                        a.note()))
            .toList(),
        res.page(),
        res.lastPage());
  }

  @PostMapping("/registrations/{id}")
  RegistrationPage decideRegistration(
      @PathVariable long id,
      @RequestBody RegistrationDecisionInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    if (input == null || input.decision() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择审核结论。");
    }
    registrations.decide(id, input.decision(), input.note() == null ? "" : input.note(), actor);
    return registrations(1, actor);
  }

  @GetMapping("/square/reviews")
  ReviewPostPage reviewPosts(
      @RequestParam(defaultValue = "1") int page, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    var res =
        posts.reviewQueue(
            false,
            new BusinessList.Request(null, null, null, null, BusinessList.Sort.DEFAULT, page, 20),
            actor);
    return new ReviewPostPage(
        res.entries().stream()
            .map(
                p ->
                    new ReviewPostView(
                        p.id(),
                        p.version(),
                        p.title(),
                        p.body(),
                        p.category(),
                        p.author(),
                        p.status().name(),
                        p.status().label(),
                        format(p.createdAt()),
                        p.reason()))
            .toList(),
        res.page(),
        res.lastPage());
  }

  @PostMapping("/square/reviews/{id}")
  ReviewPostPage decidePost(
      @PathVariable long id,
      @RequestBody PostDecisionInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    if (input == null || input.decision() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择审核结果。");
    }
    posts.review(id, input.version(), input.decision(), input.reason(), actor);
    return reviewPosts(1, actor);
  }

  @GetMapping("/square/wishes")
  WishList wishes(@ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    return new WishList(
        community.wishes(actor).stream()
            .map(
                w ->
                    new WishView(
                        w.id(),
                        w.title(),
                        w.description(),
                        w.status().name(),
                        w.status().label(),
                        w.revision(),
                        w.author(),
                        w.supporters(),
                        format(w.createdAt())))
            .toList());
  }

  @PostMapping("/square/wishes/{id}")
  WishList progressWish(
      @PathVariable long id,
      @RequestBody WishProgressInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    if (input == null || input.status() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择处理状态。");
    }
    community.progress(id, input.revision(), input.status(), input.note(), actor);
    return wishes(actor);
  }

  @GetMapping("/square/events")
  EventList events(@ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    var now = events.now();
    return new EventList(
        events.adminList(actor).stream()
            .map(
                e ->
                    new EventView(
                        e.id(),
                        e.name(),
                        e.location(),
                        format(e.startsAt()),
                        format(e.endsAt()),
                        e.capacity(),
                        e.signedCount(),
                        e.status(now),
                        e.cancelledAt() != null))
            .toList());
  }

  @PostMapping("/square/events/{id}/cancel")
  EventList cancelEvent(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    events.cancel(id, actor);
    return events(actor);
  }

  private String format(OffsetDateTime value) {
    return value == null ? null : DATE_TIME.format(value.atZoneSameInstant(zone));
  }
}
