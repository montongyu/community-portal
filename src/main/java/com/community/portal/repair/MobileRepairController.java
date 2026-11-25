package com.community.portal.repair;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import com.community.portal.web.BusinessList;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/repairs")
public class MobileRepairController {
  private final RepairService repairs;
  private final PublicRepairTracking tracking;
  private final MobileRepairSubmissions submissions;
  private final ZoneId zone;

  MobileRepairController(
      RepairService repairs,
      PublicRepairTracking tracking,
      MobileRepairSubmissions submissions,
      ZoneId zone) {
    this.repairs = repairs;
    this.tracking = tracking;
    this.submissions = submissions;
    this.zone = zone;
  }

  record Entry(
      long id,
      String category,
      String location,
      RepairStatus status,
      String statusLabel,
      OffsetDateTime updatedAt,
      Long mergedInto) {}

  record Page(List<Entry> entries, int page, int lastPage) {}

  record Event(
      String action, String operator, String note, String statusLabel, OffsetDateTime occurredAt) {}

  record Photo(long id, String label, int round) {}

  record Detail(
      long id,
      String category,
      String location,
      String description,
      RepairStatus status,
      String statusLabel,
      boolean publicView,
      List<Event> history,
      List<Photo> photos,
      Booking booking,
      List<Quote> quotes,
      boolean canInspect) {}

  record Booking(
      String address,
      OffsetDateTime startsAt,
      OffsetDateTime endsAt,
      String waterSpec,
      Integer waterQuantity,
      boolean exchangeBucket) {}

  record Quote(
      long id,
      int round,
      String label,
      BigDecimal amount,
      String note,
      String proposer,
      OffsetDateTime proposedAt,
      String status,
      String reviewer,
      OffsetDateTime decidedAt,
      boolean actionable) {}

  record BookingOptions(
      List<RepairBookings.Subject> subjects, BigDecimal checkFee, LocalDate today) {}

  record BookingInput(UUID submissionId, RepairBookings.Form form, BigDecimal expectedCheckFee) {}

  record Booked(long id, boolean canView) {}

  record FeeChanged(String code, String message, BigDecimal currentCheckFee) {}

  record Decision(RepairFees.Decision decision) {}

  record Inspection(String note) {}

  @GetMapping("/bookings/options")
  BookingOptions bookingOptions(@ModelAttribute("currentActor") Actor actor) {
    return new BookingOptions(
        repairs.bookingSubjects(actor), repairs.checkFee(actor), LocalDate.now(zone));
  }

  @PostMapping("/bookings/{category}")
  @ResponseStatus(HttpStatus.CREATED)
  Booked book(
      @PathVariable RepairCategory category,
      @RequestBody BookingInput input,
      @ModelAttribute("currentActor") Actor actor) {
    requireConvenience(category);
    long id =
        submissions.book(
            input.submissionId(), category, input.form(), input.expectedCheckFee(), actor);
    try {
      repairs.requireVisible(id, actor);
      return new Booked(id, true);
    } catch (ResponseStatusException failure) {
      if (failure.getStatusCode() != HttpStatus.NOT_FOUND) throw failure;
      return new Booked(id, false);
    }
  }

  @ExceptionHandler(RepairFees.CheckFeeChanged.class)
  @ResponseStatus(HttpStatus.CONFLICT)
  FeeChanged feeChanged(RepairFees.CheckFeeChanged changed) {
    return new FeeChanged(
        "CHECK_FEE_CHANGED",
        changed.current == null ? "社区暂未开通，请联系社区。" : "检查费已有变更，请核对当前金额后重新提交。",
        changed.current);
  }

  @PostMapping("/{id}/quotes/{quote}/decide")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void decide(
      @PathVariable long id,
      @PathVariable long quote,
      @RequestBody Decision input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    requireConvenience(repairs.visibleCategory(id, actor));
    if (input.decision() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择确认费用或拒绝报价。");
    }
    repairs.decideQuote(id, quote, input.decision(), actor);
  }

  @PostMapping("/{id}/inspect")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void inspect(
      @PathVariable long id,
      @RequestBody Inspection input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    requireConvenience(repairs.visibleCategory(id, actor));
    repairs.inspect(id, input.note(), actor);
  }

  private static void requireConvenience(RepairCategory category) {
    if (!category.privateService) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到对应的便民预约。");
    }
  }

  @GetMapping
  Page list(
      @RequestParam(defaultValue = "1") int page, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    var result =
        repairs.list(
            new BusinessList.Request(null, null, null, null, BusinessList.Sort.NEWEST, page, 20),
            actor,
            null);
    return new Page(
        result.entries().stream()
            .map(
                row ->
                    new Entry(
                        row.id(),
                        row.category().label,
                        row.location(),
                        row.status(),
                        row.status().label,
                        local(row.updatedAt()),
                        row.mergedInto()))
            .toList(),
        result.page(),
        result.lastPage());
  }

  @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @ResponseStatus(HttpStatus.CREATED)
  MobileRepairSubmissions.Submission submit(
      @RequestParam UUID submissionId,
      @RequestParam String location,
      @RequestParam String description,
      @RequestPart MultipartFile photo,
      @ModelAttribute("currentActor") Actor actor) {
    return submissions.submit(submissionId, location, description, photo, actor);
  }

  @GetMapping("/{id}")
  Detail detail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    var detail = repairs.detail(id, actor);
    var order = detail.order();
    return new Detail(
        id,
        order.getCategory().label,
        order.getLocationDetails(),
        order.getDescription(),
        order.getStatus(),
        order.getStatus().label,
        false,
        detail.history().stream()
            .map(
                event ->
                    new Event(
                        event.actionLabel(),
                        event.actorName(),
                        event.note(),
                        event.toStatus().label,
                        local(event.occurredAt())))
            .toList(),
        detail.photos().stream()
            .map(
                photo ->
                    new Photo(
                        photo.id(),
                        "REPORT".equals(photo.purpose()) ? "现场照片" : "处理照片",
                        photo.roundNo()))
            .toList(),
        booking(detail.booking()),
        detail.quotes().stream()
            .map(
                quote ->
                    new Quote(
                        quote.id(),
                        quote.roundNo(),
                        quote.kind().label,
                        quote.amount(),
                        quote.note(),
                        quote.proposer(),
                        local(quote.proposedAt()),
                        quote.decision() == null
                            ? (quote.roundNo() == order.getRoundNo() ? "待确认" : "旧轮次")
                            : quote.decision().label,
                        quote.reviewer(),
                        local(quote.decidedAt()),
                        order.getCategory().privateService
                            && detail.canConfirm()
                            && quote.decision() == null
                            && quote.roundNo() == order.getRoundNo()
                            && order.getStatus() == RepairStatus.ASSIGNED))
            .toList(),
        order.getCategory().privateService
            && detail.canConfirm()
            && order.getStatus() == RepairStatus.AWAITING_INSPECTION);
  }

  @GetMapping("/{id}/public")
  Detail publicDetail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    var detail = tracking.detail(id, actor);
    var order = detail.order();
    return new Detail(
        order.id(),
        order.category().label,
        order.location(),
        null,
        order.status(),
        order.status().label,
        true,
        detail.progress().stream()
            .map(
                event ->
                    new Event(
                        event.status().label,
                        event.operator(),
                        null,
                        event.status().label,
                        local(event.occurredAt())))
            .toList(),
        List.of(),
        null,
        List.of(),
        false);
  }

  private Booking booking(RepairBookings.Booking value) {
    return value == null
        ? null
        : new Booking(
            value.address(),
            local(value.startsAt()),
            local(value.endsAt()),
            value.waterSpec(),
            value.waterQuantity(),
            value.exchangeBucket());
  }

  @GetMapping("/{id}/photos/{photoId}")
  ResponseEntity<Resource> photo(
      @PathVariable long id,
      @PathVariable long photoId,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    var photo = repairs.photo(id, photoId, actor);
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .contentType(MediaType.parseMediaType(photo.mediaType()))
        .body(photo.resource());
  }

  private OffsetDateTime local(OffsetDateTime value) {
    return value == null ? null : value.atZoneSameInstant(zone).toOffsetDateTime();
  }
}
