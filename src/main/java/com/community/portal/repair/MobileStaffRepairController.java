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
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/staff/repairs")
public class MobileStaffRepairController {
  private static final DateTimeFormatter DATE_TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

  private final RepairService repairs;
  private final PublicRepairTracking tracking;
  private final ZoneId zone;

  MobileStaffRepairController(RepairService repairs, PublicRepairTracking tracking, ZoneId zone) {
    this.repairs = repairs;
    this.tracking = tracking;
    this.zone = zone;
  }

  record Summary(
      long id,
      String category,
      boolean privateService,
      String status,
      String statusLabel,
      String location,
      Long mergedInto,
      String updatedAt) {}

  record Page(List<Summary> entries, int page, int lastPage) {}

  record Event(String actionLabel, String actorName, String occurredAt, String note) {}

  record PartnerOption(long id, String name) {}

  record Photo(long id, String label, String purpose, int roundNo) {}

  record Booking(
      String address,
      String startsAt,
      String endsAt,
      String waterSpec,
      Integer waterQuantity,
      boolean exchangeBucket) {}

  record Quote(
      long id,
      int roundNo,
      String label,
      BigDecimal amount,
      String note,
      String proposer,
      String proposedAt,
      String status,
      String reviewer,
      String decidedAt,
      boolean actionable) {}

  record FeedbackItem(
      long id,
      String kindLabel,
      Integer rating,
      String note,
      String author,
      String createdAt,
      String responseNote,
      String conclusionLabel,
      String responder,
      String respondedAt) {}

  record Detail(
      long id,
      int roundNo,
      String category,
      boolean privateService,
      boolean archived,
      long primaryRepairId,
      String status,
      String statusLabel,
      String facilityCode,
      String facilityName,
      String facilityLocation,
      String location,
      String impactScope,
      String description,
      String coordinator,
      Booking booking,
      List<Photo> photos,
      List<Quote> quotes,
      String nextQuoteKind,
      String nextQuoteLabel,
      List<FeedbackItem> feedback,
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

  record QuoteDecisionInput(RepairFees.Decision decision) {}

  @GetMapping
  Page list(
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(required = false) RepairStatus status,
      @ModelAttribute("currentActor") Actor actor) {
    requireRepairStaff(actor);
    var result =
        repairs.list(
            new BusinessList.Request(
                null,
                status == null ? null : status.name(),
                null,
                null,
                BusinessList.Sort.DEFAULT,
                page,
                20),
            actor,
            null);
    return new Page(
        result.entries().stream()
            .map(
                s ->
                    new Summary(
                        s.id(),
                        s.category().label,
                        s.category().privateService,
                        s.status().name(),
                        s.status().label,
                        s.location() == null ? "" : s.location(),
                        s.mergedInto(),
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

  @GetMapping("/{id}/photos/{photoId}")
  ResponseEntity<Resource> photo(
      @PathVariable long id,
      @PathVariable long photoId,
      @ModelAttribute("currentActor") Actor actor) {
    requireRepairStaff(actor);
    var photo = repairs.photo(id, photoId, actor);
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .contentType(MediaType.parseMediaType(photo.mediaType()))
        .body(photo.resource());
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

  @PostMapping("/{id}/quotes/{quote}/decide")
  Detail decideQuote(
      @PathVariable long id,
      @PathVariable long quote,
      @RequestBody QuoteDecisionInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    if (input == null || input.decision() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择确认费用或拒绝报价。");
    }
    repairs.decideQuote(id, quote, input.decision(), actor);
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
    long primary = tracking.canonical(id);
    boolean archived = primary != id;
    boolean admin = actor.role() == Role.ADMIN;
    var fac = d.facility();
    var bk = d.booking();
    var bookingView =
        bk == null
            ? null
            : new Booking(
                bk.address(),
                format(bk.startsAt()),
                format(bk.endsAt()),
                bk.waterSpec(),
                bk.waterQuantity(),
                bk.exchangeBucket());
    return new Detail(
        o.getId(),
        o.getRoundNo(),
        o.getCategory().label,
        o.getCategory().privateService,
        archived,
        primary,
        o.getStatus().name(),
        o.getStatus().label,
        fac == null ? "" : nullToEmpty(fac.code()),
        fac == null ? "" : nullToEmpty(fac.name()),
        fac == null ? "" : nullToEmpty(fac.location()),
        nullToEmpty(o.getLocationDetails()),
        nullToEmpty(o.getImpactScope()),
        nullToEmpty(o.getDescription()),
        nullToEmpty(d.coordinator()),
        bookingView,
        d.photos().stream()
            .map(
                p ->
                    new Photo(
                        p.id(),
                        "REPORT".equals(p.purpose()) ? "报修现场照片" : "第 " + p.roundNo() + " 轮完工处理照片",
                        p.purpose(),
                        p.roundNo()))
            .toList(),
        d.quotes().stream()
            .map(
                q ->
                    new Quote(
                        q.id(),
                        q.roundNo(),
                        q.kind().label,
                        q.amount(),
                        nullToEmpty(q.note()),
                        q.proposer() == null ? "平台配置" : q.proposer(),
                        format(q.proposedAt()),
                        q.decision() == null
                            ? (q.roundNo() == o.getRoundNo() ? "待确认" : "旧轮次")
                            : q.decision().label,
                        nullToEmpty(q.reviewer()),
                        format(q.decidedAt()),
                        admin
                            && !archived
                            && d.canConfirm()
                            && o.getStatus() == RepairStatus.ASSIGNED
                            && q.roundNo() == o.getRoundNo()
                            && q.decision() == null))
            .toList(),
        d.nextQuote() == null ? null : d.nextQuote().name(),
        d.nextQuote() == null ? null : d.nextQuote().label,
        d.feedback().stream()
            .map(
                f ->
                    new FeedbackItem(
                        f.id(),
                        f.kind().label,
                        f.rating(),
                        nullToEmpty(f.note()),
                        nullToEmpty(f.author()),
                        format(f.createdAt()),
                        nullToEmpty(f.response()),
                        f.conclusion() == null ? "" : f.conclusion().label,
                        nullToEmpty(f.responder()),
                        format(f.respondedAt())))
            .toList(),
        admin && !archived && o.getStatus() == RepairStatus.SUBMITTED,
        admin && !archived && o.getStatus() == RepairStatus.ACCEPTED && !d.partners().isEmpty(),
        !archived && d.canStart(),
        !admin && !archived && d.nextQuote() != null && o.getStatus() == RepairStatus.ASSIGNED,
        !archived && d.canSubmitResult(),
        admin && !archived && d.canConfirm() && o.getStatus() == RepairStatus.AWAITING_INSPECTION,
        d.partners().stream().map(p -> new PartnerOption(p.id(), p.displayName())).toList(),
        d.history().stream()
            .map(
                e ->
                    new Event(
                        e.actionLabel() == null ? e.toStatus().label : e.actionLabel(),
                        e.actorName(),
                        format(e.occurredAt()),
                        nullToEmpty(e.note())))
            .toList());
  }

  private static String nullToEmpty(String text) {
    return text == null ? "" : text;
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
