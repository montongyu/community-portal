package com.community.portal.web;

import com.community.portal.identity.Actor;
import com.community.portal.identity.RegistrationService;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import com.community.portal.repair.RepairCategory;
import com.community.portal.repair.RepairService;
import com.community.portal.web.SquareCommunity.WishStatus;
import com.community.portal.web.SquarePosts.Status;
import java.math.BigDecimal;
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
  private final SquareActivity activity;
  private final CommunityCatalog catalog;
  private final RepairService repairs;
  private final ZoneId zone;

  MobileAdminController(
      RegistrationService registrations,
      SquarePosts posts,
      SquareCommunity community,
      SquareEvents events,
      SquareActivity activity,
      CommunityCatalog catalog,
      RepairService repairs,
      ZoneId zone) {
    this.registrations = registrations;
    this.posts = posts;
    this.community = community;
    this.events = events;
    this.activity = activity;
    this.catalog = catalog;
    this.repairs = repairs;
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
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(required = false) String state,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    var res =
        registrations.applications(
            new BusinessList.Request(null, state, null, null, BusinessList.Sort.DEFAULT, page, 20),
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
    return registrations(1, null, actor);
  }

  @GetMapping("/square/reviews")
  ReviewPostPage reviewPosts(
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(required = false) String state,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    var res =
        posts.reviewQueue(
            false,
            new BusinessList.Request(null, state, null, null, BusinessList.Sort.DEFAULT, page, 20),
            actor);
    return new ReviewPostPage(
        res.entries().stream().map(this::reviewPostView).toList(), res.page(), res.lastPage());
  }

  @GetMapping("/square/reviews/{id}")
  ReviewPostPage reviewPost(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    return new ReviewPostPage(List.of(reviewPostView(posts.reviewPost(id, null, actor))), 1, 1);
  }

  private ReviewPostView reviewPostView(SquarePosts.Post p) {
    return new ReviewPostView(
        p.id(),
        p.version(),
        p.title(),
        p.body(),
        p.category(),
        p.author(),
        p.status().name(),
        p.status().label(),
        format(p.createdAt()),
        p.reason());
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
    return reviewPosts(1, null, actor);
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

  record CreateEventInput(
      String name,
      String description,
      String location,
      String startsAt,
      String endsAt,
      Integer capacity) {}

  @PostMapping("/square/events")
  EventList createEvent(
      @RequestBody CreateEventInput input, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    if (input == null
        || input.name() == null
        || input.name().isBlank()
        || input.startsAt() == null
        || input.endsAt() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写活动名称与起止时间。");
    }
    try {
      var fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
      var start = java.time.LocalDateTime.parse(input.startsAt().trim().replace('T', ' '), fmt);
      var end = java.time.LocalDateTime.parse(input.endsAt().trim().replace('T', ' '), fmt);
      var mode =
          input.capacity() != null && input.capacity() > 0
              ? SquareEvents.CapacityMode.LIMITED
              : SquareEvents.CapacityMode.UNLIMITED;
      events.create(
          new SquareEvents.Form(
              input.name(),
              input.description() == null ? "" : input.description(),
              input.location() == null ? "" : input.location(),
              start,
              end,
              mode,
              mode == SquareEvents.CapacityMode.LIMITED ? input.capacity() : null),
          actor);
    } catch (java.time.format.DateTimeParseException ex) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "时间格式不正确，请使用 yyyy-MM-dd HH:mm。");
    }
    return events(actor);
  }

  @PostMapping("/square/events/{id}/cancel")
  EventList cancelEvent(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    events.cancel(id, actor);
    return events(actor);
  }

  record ReportView(
      long id,
      long postId,
      String title,
      String replyBody,
      String reporter,
      String evidence,
      String createdAt,
      boolean resolved,
      String resolution,
      String reviewer) {}

  record ReportList(List<ReportView> reports) {}

  record ReportResolveInput(String result) {}

  record RestaurantView(
      long id,
      String name,
      String address,
      boolean enabled,
      int revision,
      List<String> staffNames) {}

  record FacilityView(
      long id,
      String code,
      String name,
      String location,
      String category,
      boolean enabled,
      int revision) {}

  record StaffOption(long id, String name, String username) {}

  record CatalogView(
      BigDecimal checkFee,
      List<RestaurantView> restaurants,
      List<FacilityView> facilities,
      List<StaffOption> restaurantStaff) {}

  record CreateRestaurantInput(String name, String address) {}

  record RestaurantStateInput(int revision, boolean enabled, Long staffId) {}

  record RevisionInput(int revision) {}

  record FacilityStateInput(int revision, boolean enabled) {}

  @GetMapping("/square/reports")
  ReportList reports(@ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    return new ReportList(
        activity.reports(actor).stream()
            .map(
                r ->
                    new ReportView(
                        r.id(),
                        r.postId(),
                        r.title(),
                        r.replyBody(),
                        r.reporter(),
                        r.evidence(),
                        format(r.createdAt()),
                        r.resolvedAt() != null,
                        r.resolution(),
                        r.reviewer()))
            .toList());
  }

  @PostMapping("/square/reports/{id}")
  ReportList resolveReport(
      @PathVariable long id,
      @RequestBody ReportResolveInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    activity.resolve(id, input == null || input.result() == null ? "" : input.result(), actor);
    return reports(actor);
  }

  @GetMapping("/catalog")
  CatalogView catalog(@ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    var staffByRestaurant =
        catalog.assignments(actor).stream()
            .collect(
                java.util.stream.Collectors.groupingBy(
                    CommunityCatalog.Assignment::restaurantId,
                    java.util.stream.Collectors.mapping(
                        CommunityCatalog.Assignment::name, java.util.stream.Collectors.toList())));
    var rests =
        catalog.restaurants(actor).stream()
            .map(
                r ->
                    new RestaurantView(
                        r.id(),
                        r.name(),
                        r.address(),
                        r.enabled(),
                        r.revision(),
                        staffByRestaurant.getOrDefault(r.id(), List.of())))
            .toList();
    var facPage =
        catalog.page(
            "facilities",
            new BusinessList.Request(null, null, null, null, BusinessList.Sort.DEFAULT, 1, 50),
            actor);
    var facs =
        facPage.entries().stream()
            .filter(CommunityCatalog.Facility.class::isInstance)
            .map(CommunityCatalog.Facility.class::cast)
            .map(
                f ->
                    new FacilityView(
                        f.id(),
                        f.code(),
                        f.name(),
                        f.location(),
                        f.category().label,
                        f.enabled(),
                        f.revision()))
            .toList();
    var staff =
        catalog.people(actor).stream()
            .map(p -> new StaffOption(p.id(), p.name(), p.username()))
            .toList();
    return new CatalogView(repairs.checkFee(actor), rests, facs, staff);
  }

  @PostMapping("/catalog/restaurants")
  CatalogView createRestaurant(
      @RequestBody CreateRestaurantInput input, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    if (input == null || input.name() == null || input.name().isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写餐厅名称。");
    }
    if (!catalog.createRestaurant(
        input.name(), input.address() == null ? "" : input.address(), actor)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "本社区已有同名餐厅。");
    }
    return catalog(actor);
  }

  @PostMapping("/catalog/restaurants/{id}/state")
  CatalogView setRestaurantState(
      @PathVariable long id,
      @RequestBody RestaurantStateInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    if (input == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少餐厅状态参数。");
    }
    catalog.restaurantState(id, input.revision(), input.enabled(), input.staffId(), actor);
    return catalog(actor);
  }

  @PostMapping("/catalog/restaurants/{id}/delete")
  CatalogView deleteRestaurant(
      @PathVariable long id,
      @RequestBody RevisionInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    if (input == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少版本参数。");
    }
    catalog.deleteRestaurant(id, input.revision(), actor);
    return catalog(actor);
  }

  record CheckFeeInput(BigDecimal amount) {}

  record CreateFacilityInput(String code, String name, String location, RepairCategory category) {}

  @PostMapping("/catalog/check-fee")
  CatalogView saveCheckFee(
      @RequestBody CheckFeeInput input, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    if (input == null || input.amount() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写检查费金额。");
    }
    repairs.saveCheckFee(input.amount(), actor);
    return catalog(actor);
  }

  @PostMapping("/catalog/facilities")
  CatalogView createFacility(
      @RequestBody CreateFacilityInput input, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    if (input == null
        || input.code() == null
        || input.code().isBlank()
        || input.location() == null
        || input.location().isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写设施编号与位置。");
    }
    var cat = input.category() == null ? RepairCategory.LIGHTING : input.category();
    if (!catalog.createFacility(
        input.code(), input.name() == null ? "" : input.name(), input.location(), cat, actor)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "本社区已有该设施编号。");
    }
    return catalog(actor);
  }

  @PostMapping("/catalog/facilities/{id}/state")
  CatalogView setFacilityState(
      @PathVariable long id,
      @RequestBody FacilityStateInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    if (input == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少设施状态参数。");
    }
    catalog.facilityState(id, input.revision(), input.enabled(), actor);
    return catalog(actor);
  }

  @PostMapping("/catalog/facilities/{id}/delete")
  CatalogView deleteFacility(
      @PathVariable long id,
      @RequestBody RevisionInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    if (input == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少版本参数。");
    }
    catalog.deleteFacility(id, input.revision(), actor);
    return catalog(actor);
  }

  private String format(OffsetDateTime value) {
    return value == null ? null : DATE_TIME.format(value.atZoneSameInstant(zone));
  }
}
