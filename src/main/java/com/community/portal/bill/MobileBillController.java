package com.community.portal.bill;

import com.community.portal.bill.BillTypes.FeedbackForm;
import com.community.portal.bill.BillTypes.Filter;
import com.community.portal.bill.BillTypes.Status;
import com.community.portal.bill.BillTypes.Summary;
import com.community.portal.bill.BillTypes.Version;
import com.community.portal.household.FamilyPermission.UtilityKind;
import com.community.portal.household.HouseholdService.Utility;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import com.community.portal.web.BusinessList;
import com.community.portal.web.ImageStorage;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/bills")
public class MobileBillController {
  private final UtilityBills bills;
  private final BillQueries queries;
  private final IncidentCases incidents;
  private final ImageStorage photos;
  private final ZoneId zone;

  MobileBillController(
      UtilityBills bills,
      BillQueries queries,
      IncidentCases incidents,
      ImageStorage photos,
      ZoneId zone) {
    this.bills = bills;
    this.queries = queries;
    this.incidents = incidents;
    this.photos = photos;
    this.zone = zone;
  }

  record Option(String id, String label) {}

  record Options(List<Utility> accounts, List<Option> kinds, List<Option> statuses) {}

  record Row(Summary bill, String kindLabel, String statusLabel, boolean overdue) {}

  record Page(List<Row> entries, int page, int lastPage) {}

  record Payment(
      long id,
      OffsetDateTime paidAt,
      BigDecimal amount,
      String note,
      String submitter,
      OffsetDateTime submittedAt,
      String decision,
      String basis,
      String reviewer,
      OffsetDateTime reviewedAt,
      boolean hasReceipt) {}

  record Resolution(long id, String status, String result) {}

  record Issue(
      long id, String note, String reporter, OffsetDateTime reportedAt, Resolution resolution) {}

  record History(Version version, List<Payment> feedback, List<Issue> issues) {}

  record Detail(
      Row current,
      List<History> history,
      boolean canFeedback,
      boolean canPay,
      long previousFeedback,
      String localTime) {}

  record IssueInput(int version, String note) {}

  record Saved(long id) {}

  @GetMapping("/options")
  Options options(@ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return new Options(
        queries.accounts(actor),
        Arrays.stream(UtilityKind.values()).map(k -> new Option(k.name(), k.label)).toList(),
        Arrays.stream(Status.values()).map(s -> new Option(s.name(), s.label)).toList());
  }

  @GetMapping
  Page list(
      @RequestParam(required = false) UtilityKind kind,
      @RequestParam(required = false) Long accountId,
      @RequestParam(required = false) YearMonth month,
      @RequestParam(required = false) Status status,
      @RequestParam(defaultValue = "1") int page,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (accountId != null) queries.requireAccount(accountId, actor);
    var result =
        queries.list(
            new Filter(kind, accountId, month, status),
            new BusinessList.Request(null, null, null, null, BusinessList.Sort.NEWEST, page, 20),
            actor);
    return new Page(
        result.entries().stream().map(this::row).toList(), result.page(), result.lastPage());
  }

  @GetMapping("/{id}")
  Detail detail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    var detail = bills.detail(id, actor);
    return new Detail(
        row(detail.bill()),
        detail.history().stream()
            .map(
                h ->
                    new History(
                        localVersion(h.version()),
                        h.feedback().stream()
                            .map(
                                p ->
                                    new Payment(
                                        p.id(),
                                        local(p.paidAt()),
                                        p.reportedAmount(),
                                        p.note(),
                                        p.submitter(),
                                        local(p.submittedAt()),
                                        p.decision() == null ? null : p.decision().label,
                                        p.reviewBasis(),
                                        p.reviewer(),
                                        local(p.reviewedAt()),
                                        p.hasReceipt()))
                            .toList(),
                        h.issues().stream()
                            .map(
                                i ->
                                    new Issue(
                                        i.id(),
                                        i.note(),
                                        i.reporter(),
                                        local(i.reportedAt()),
                                        resolution(i.incidentId(), actor)))
                            .toList()))
            .toList(),
        detail.canFeedback(),
        detail.canFeedback() && detail.bill().acceptsPaymentFeedback(),
        detail.bill().previousFeedback(),
        java.time.LocalDateTime.now(zone).withSecond(0).withNano(0).toString());
  }

  @PostMapping(path = "/{id}/payments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  Saved pay(
      @PathVariable long id,
      FeedbackForm form,
      @RequestParam(required = false) MultipartFile receipt,
      @ModelAttribute("currentActor") Actor actor) {
    bills.pay(id, form, receipt, actor);
    return new Saved(id);
  }

  @PostMapping("/{id}/issues")
  Saved issue(
      @PathVariable long id,
      @RequestBody IssueInput form,
      @ModelAttribute("currentActor") Actor actor) {
    bills.reportIssue(id, form.version(), form.note(), actor);
    return new Saved(id);
  }

  @GetMapping("/{id}/receipts/{feedbackId}")
  ResponseEntity<Resource> receipt(
      @PathVariable long id,
      @PathVariable long feedbackId,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    var receipt = queries.receipt(id, feedbackId, actor);
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .contentType(MediaType.parseMediaType(receipt.mediaType()))
        .body(photos.read(receipt.key()));
  }

  private Row row(Summary bill) {
    var normalized =
        new Summary(
            bill.id(),
            bill.kind(),
            bill.accountNumber(),
            bill.address(),
            bill.periodStart(),
            bill.periodEnd(),
            bill.versionNo(),
            bill.dueDate(),
            bill.amountDue(),
            bill.sample(),
            bill.status(),
            bill.latestFeedback(),
            local(bill.updatedAt()),
            bill.feedbackAllowed());
    return new Row(
        normalized, bill.kind().label, bill.status().label, bill.overdue(LocalDate.now(zone)));
  }

  private Version localVersion(Version version) {
    return new Version(
        version.versionNo(),
        version.amountDue(),
        version.dueDate(),
        version.source(),
        version.sample(),
        version.correctionReason(),
        version.recorder(),
        local(version.recordedAt()));
  }

  private OffsetDateTime local(OffsetDateTime time) {
    return time == null ? null : time.atZoneSameInstant(zone).toOffsetDateTime();
  }

  private Resolution resolution(Long id, Actor actor) {
    if (id == null) return null;
    try {
      var incident = incidents.detail(id, actor).incident();
      return new Resolution(incident.id(), incident.status().label, incident.result());
    } catch (AccessDeniedException hidden) {
      return null;
    } catch (ResponseStatusException hidden) {
      if (hidden.getStatusCode() != HttpStatus.NOT_FOUND) throw hidden;
      return null;
    }
  }
}
