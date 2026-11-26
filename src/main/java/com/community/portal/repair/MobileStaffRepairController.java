package com.community.portal.repair;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import com.community.portal.web.BusinessList;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/staff/repairs")
public class MobileStaffRepairController {
  private static final DateTimeFormatter DATE_TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

  private final RepairService repairs;
  private final ZoneId zone;

  MobileStaffRepairController(RepairService repairs, ZoneId zone) {
    this.repairs = repairs;
    this.zone = zone;
  }

  record Summary(
      long id,
      String category,
      String status,
      String statusLabel,
      String location,
      String updatedAt) {}

  record Page(List<Summary> entries, int page, int lastPage) {}

  record Event(String actionLabel, String actorName, String occurredAt, String note) {}

  record PartnerOption(long id, String name) {}

  record Detail(
      long id,
      String category,
      String status,
      String statusLabel,
      String location,
      String description,
      String coordinator,
      boolean canAccept,
      boolean canAssign,
      boolean canStart,
      boolean canQuote,
      boolean canSubmitResult,
      boolean canInspect,
      List<PartnerOption> partners,
      List<Event> history) {}

  record NoteInput(String note) {}

  record AssignInput(long assigneeId) {}

  record QuoteInput(RepairFees.Kind kind, BigDecimal amount, String note) {}

  @GetMapping
  Page list(
      @RequestParam(defaultValue = "1") int page, @ModelAttribute("currentActor") Actor actor) {
    requireRepairStaff(actor);
    var result =
        repairs.list(
            new BusinessList.Request(null, null, null, null, BusinessList.Sort.DEFAULT, page, 20),
            actor,
            null);
    return new Page(
        result.entries().stream()
            .map(
                s ->
                    new Summary(
                        s.id(),
                        s.category().label,
                        s.status().name(),
                        s.status().label,
                        s.location() == null ? "" : s.location(),
                        format(s.updatedAt())))
            .toList(),
        result.page(),
        result.lastPage());
  }

  @GetMapping("/{id}")
  Detail detail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    requireRepairStaff(actor);
    return loadDetail(id, actor);
  }

  @PostMapping("/{id}/begin")
  Detail begin(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.PARTNER);
    repairs.begin(id, actor);
    return loadDetail(id, actor);
  }

  @PostMapping("/{id}/result")
  Detail result(
      @PathVariable long id,
      @RequestBody NoteInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.PARTNER);
    repairs.result(id, input == null ? "" : input.note(), null, actor);
    return loadDetail(id, actor);
  }

  @PostMapping(path = "/{id}/result-photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  Detail resultWithPhoto(
      @PathVariable long id,
      @RequestParam String note,
      @RequestParam(required = false) MultipartFile photo,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.PARTNER);
    repairs.result(id, note, photo, actor);
    return loadDetail(id, actor);
  }

  @PostMapping("/{id}/quote")
  Detail quote(
      @PathVariable long id,
      @RequestBody QuoteInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.PARTNER);
    var kind = input == null || input.kind() == null ? RepairFees.Kind.ONSITE : input.kind();
    repairs.propose(
        id, kind, input == null ? null : input.amount(), input == null ? "" : input.note(), actor);
    return loadDetail(id, actor);
  }

  @PostMapping("/{id}/accept")
  Detail accept(
      @PathVariable long id,
      @RequestBody NoteInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    repairs.accept(id, input == null ? "" : input.note(), actor);
    return loadDetail(id, actor);
  }

  @PostMapping("/{id}/assign")
  Detail assign(
      @PathVariable long id,
      @RequestBody AssignInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    repairs.assign(id, input.assigneeId(), actor);
    return loadDetail(id, actor);
  }

  @PostMapping("/{id}/inspect")
  Detail inspect(
      @PathVariable long id,
      @RequestBody NoteInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    repairs.inspect(id, input == null ? "" : input.note(), actor);
    return loadDetail(id, actor);
  }

  private Detail loadDetail(long id, Actor actor) {
    var d = repairs.detail(id, actor);
    var o = d.order();
    boolean admin = actor.role() == Role.ADMIN;
    return new Detail(
        o.getId(),
        o.getCategory().label,
        o.getStatus().name(),
        o.getStatus().label,
        o.getLocationDetails(),
        o.getDescription(),
        d.coordinator(),
        admin && o.getStatus() == RepairStatus.SUBMITTED,
        admin && o.getStatus() == RepairStatus.ACCEPTED && !d.partners().isEmpty(),
        d.canStart(),
        !admin && o.getCategory().privateService && o.getStatus() == RepairStatus.ASSIGNED,
        d.canSubmitResult(),
        admin && d.canReview(),
        d.partners().stream().map(p -> new PartnerOption(p.id(), p.displayName())).toList(),
        d.history().stream()
            .map(e -> new Event(e.actionLabel(), e.actorName(), format(e.occurredAt()), e.note()))
            .toList());
  }

  private static void requireRepairStaff(Actor actor) {
    if (actor.role() != Role.PARTNER && actor.role() != Role.ADMIN) {
      throw new AccessDeniedException("当前角色无权办理报修工单。");
    }
  }

  private String format(OffsetDateTime value) {
    return value == null ? null : DATE_TIME.format(value.atZoneSameInstant(zone));
  }
}
