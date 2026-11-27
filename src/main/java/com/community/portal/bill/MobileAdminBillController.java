package com.community.portal.bill;

import com.community.portal.bill.BillTypes.Correction;
import com.community.portal.bill.BillTypes.Decision;
import com.community.portal.bill.BillTypes.Filter;
import com.community.portal.bill.BillTypes.NewBill;
import com.community.portal.bill.BillTypes.Status;
import com.community.portal.bill.BillTypes.Version;
import com.community.portal.bill.IncidentTypes.Action;
import com.community.portal.bill.IncidentTypes.Source;
import com.community.portal.bill.IncidentTypes.Update;
import com.community.portal.household.FamilyPermission.UtilityKind;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import com.community.portal.web.BusinessList;
import com.community.portal.web.ImageStorage;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/admin")
public class MobileAdminBillController {
  private static final DateTimeFormatter DATE_TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

  private final UtilityBills bills;
  private final BillQueries queries;
  private final IncidentCases cases;
  private final ManualUtilityReminders reminders;
  private final ImageStorage photos;
  private final ZoneId zone;

  MobileAdminBillController(
      UtilityBills bills,
      BillQueries queries,
      IncidentCases cases,
      ManualUtilityReminders reminders,
      ImageStorage photos,
      ZoneId zone) {
    this.bills = bills;
    this.queries = queries;
    this.cases = cases;
    this.reminders = reminders;
    this.photos = photos;
    this.zone = zone;
  }

  record BillRow(
      long id,
      String kindLabel,
      String accountNumber,
      String address,
      String period,
      BigDecimal amount,
      String dueDate,
      String status,
      String statusLabel,
      int versionNo) {}

  record BillPage(List<BillRow> entries, int page, int lastPage) {}

  record BillAccount(
      long id, UtilityKind kind, String kindLabel, String accountNumber, String address) {}

  record BillOptions(
      List<BillAccount> accounts, List<FilterOption> kinds, List<FilterOption> statuses) {}

  record FeedbackRow(
      long id,
      int versionNo,
      BigDecimal amount,
      String submitter,
      String submittedAt,
      String note,
      String decision,
      String basis,
      String paidAt,
      String reviewer,
      String reviewedAt,
      boolean hasReceipt,
      boolean canReview) {}

  record IssueRow(long id, String note, String reporter, String reportedAt, Long incidentId) {}

  record VersionHistory(Version version, List<FeedbackRow> feedback, List<IssueRow> issues) {}

  record BillDetail(BillRow bill, List<FeedbackRow> feedbacks, List<VersionHistory> history) {}

  record BillReviewInput(int version, long feedbackId, Decision decision, String basis) {}

  record BillIssueTransfer(long incidentId) {}

  record BillIssueOrigin(long billId, int versionNo, long issueId) {}

  record BusinessOrigin(Source source, long sourceId) {}

  record IncidentSummary(
      long id,
      long sourceId,
      String sourceLabel,
      String categoryLabel,
      String severity,
      String severityLabel,
      String status,
      String statusLabel,
      String detectedAt,
      String description,
      String handler,
      String result) {}

  record FilterOption(String id, String label) {}

  record IncidentFilters(
      List<FilterOption> sources,
      List<FilterOption> severities,
      List<IncidentHandler> handlers,
      List<FilterOption> statuses) {}

  record IncidentList(List<IncidentSummary> incidents, IncidentFilters filters) {}

  record IncidentActionOption(
      String id,
      String label,
      boolean selectsHandler,
      boolean requiresPublic,
      String publicLabel,
      boolean requiresInternal,
      String internalLabel) {}

  record IncidentHandler(long id, String displayName, String username) {}

  record IncidentEventView(
      String actionLabel,
      String actorName,
      String happenedAt,
      String oldStatusLabel,
      String newStatusLabel,
      String oldHandler,
      String newHandler,
      String publicNote,
      String internalNote,
      String feedbackOutcomeLabel) {
    @JsonProperty("note")
    String legacyNote() {
      return publicNote != null && !publicNote.isBlank()
          ? publicNote
          : internalNote == null ? "" : internalNote;
    }
  }

  record IncidentDetail(
      IncidentSummary incident,
      int revision,
      List<IncidentActionOption> actions,
      List<IncidentHandler> handlers,
      List<IncidentEventView> events,
      String todo,
      Long manualReminderId,
      BillIssueOrigin billIssueOrigin,
      BusinessOrigin businessOrigin,
      boolean hasAttachment) {}

  record IncidentActionInput(
      int revision, Action action, Long handlerId, String publicNote, String internalNote) {}

  @GetMapping("/bills")
  BillPage listBills(
      @ModelAttribute Filter filter,
      @RequestParam(defaultValue = "1") int page,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    var res =
        queries.list(
            filter,
            new BusinessList.Request(null, null, null, null, BusinessList.Sort.DEFAULT, page, 20),
            actor,
            false);
    return new BillPage(
        res.entries().stream().map(this::billRow).toList(), res.page(), res.lastPage());
  }

  @GetMapping("/bills/{id}")
  BillDetail billDetail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    return loadBillDetail(id, actor);
  }

  @GetMapping("/bills/options")
  BillOptions billOptions(@ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    return new BillOptions(
        queries.accounts(actor).stream()
            .map(
                u ->
                    new BillAccount(
                        u.id(), u.kind(), u.kind().label, u.accountNumber(), u.address()))
            .toList(),
        Arrays.stream(UtilityKind.values()).map(k -> new FilterOption(k.name(), k.label)).toList(),
        Arrays.stream(Status.values()).map(s -> new FilterOption(s.name(), s.label)).toList());
  }

  @PostMapping("/bills")
  @ResponseStatus(HttpStatus.CREATED)
  BillDetail enterBill(@RequestBody NewBill input, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    return loadBillDetail(bills.enter(input, actor), actor);
  }

  @PostMapping("/bills/{id}/corrections")
  BillDetail correctBill(
      @PathVariable long id,
      @RequestBody Correction input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    bills.correct(id, input, actor);
    return loadBillDetail(id, actor);
  }

  @GetMapping("/bills/{id}/receipts/{feedbackId}")
  ResponseEntity<Resource> receipt(
      @PathVariable long id,
      @PathVariable long feedbackId,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    var receipt = queries.receipt(id, feedbackId, actor);
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .contentType(MediaType.parseMediaType(receipt.mediaType()))
        .body(photos.read(receipt.key()));
  }

  @PostMapping("/bills/{id}/review")
  BillDetail reviewBill(
      @PathVariable long id,
      @RequestBody BillReviewInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    if (input == null || input.decision() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择审核结论。");
    }
    bills.review(
        id,
        input.version(),
        input.feedbackId(),
        input.decision(),
        input.basis() == null ? "" : input.basis(),
        actor);
    return loadBillDetail(id, actor);
  }

  @GetMapping("/incidents")
  IncidentList listIncidents(
      @ModelAttribute IncidentTypes.Filter filter, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    var list = cases.list(filter, actor).stream().map(this::incidentSummary).toList();
    var filters =
        new IncidentFilters(
            Arrays.stream(IncidentTypes.Source.values())
                .map(s -> new FilterOption(s.name(), s.label))
                .toList(),
            Arrays.stream(IncidentTypes.Severity.values())
                .map(s -> new FilterOption(s.name(), s.label))
                .toList(),
            cases.historicalHandlers(actor).stream()
                .map(MobileAdminBillController::incidentHandler)
                .toList(),
            Arrays.stream(IncidentTypes.Status.values())
                .map(s -> new FilterOption(s.name(), s.label))
                .toList());
    return new IncidentList(list, filters);
  }

  @PostMapping("/bills/{id}/issues/{issue}/incident")
  BillIssueTransfer transferBillIssue(
      @PathVariable long id,
      @PathVariable long issue,
      @ModelAttribute("currentActor") Actor actor) {
    return new BillIssueTransfer(cases.openBillIssue(id, issue, actor));
  }

  @GetMapping("/incidents/{id}")
  IncidentDetail incidentDetail(
      @PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    return loadIncidentDetail(id, actor);
  }

  @GetMapping("/incidents/{id}/attachment")
  ResponseEntity<Resource> incidentAttachment(
      @PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    var attachment = cases.attachment(id, actor);
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(attachment.mediaType()))
        .cacheControl(CacheControl.noStore())
        .body(photos.read(attachment.key()));
  }

  @PostMapping("/incidents/{id}/actions")
  IncidentDetail updateIncident(
      @PathVariable long id,
      @RequestBody IncidentActionInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    if (input == null || input.action() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择处理动作。");
    }
    cases.update(
        id,
        new Update(
            input.revision(),
            input.action(),
            input.handlerId(),
            input.publicNote(),
            input.internalNote()),
        actor);
    return loadIncidentDetail(id, actor);
  }

  private BillDetail loadBillDetail(long id, Actor actor) {
    var detail = bills.detail(id, actor);
    var current = detail.bill();
    var history =
        detail.history().stream()
            .map(
                h ->
                    new VersionHistory(
                        localVersion(h.version()),
                        h.feedback().stream()
                            .map(
                                f ->
                                    new FeedbackRow(
                                        f.id(),
                                        f.versionNo(),
                                        f.reportedAmount(),
                                        f.submitter(),
                                        format(f.submittedAt()),
                                        f.note(),
                                        f.decision() == null ? "" : f.decision().label,
                                        f.reviewBasis(),
                                        format(f.paidAt()),
                                        f.reviewer(),
                                        format(f.reviewedAt()),
                                        f.hasReceipt(),
                                        f.decision() == null
                                            && f.versionNo() == current.versionNo()
                                            && current.status() == Status.PENDING
                                            && current.previousFeedback() == f.id()))
                            .toList(),
                        h.issues().stream()
                            .map(
                                i ->
                                    new IssueRow(
                                        i.id(),
                                        i.note(),
                                        i.reporter(),
                                        format(i.reportedAt()),
                                        i.incidentId()))
                            .toList()))
            .toList();
    var feedbacks = history.stream().flatMap(h -> h.feedback().stream()).toList();
    return new BillDetail(billRow(current), feedbacks, history);
  }

  private Version localVersion(Version v) {
    return new Version(
        v.versionNo(),
        v.amountDue(),
        v.dueDate(),
        v.source(),
        v.sample(),
        v.correctionReason(),
        v.recorder(),
        v.recordedAt() == null ? null : v.recordedAt().atZoneSameInstant(zone).toOffsetDateTime());
  }

  private BillRow billRow(BillTypes.Summary s) {
    return new BillRow(
        s.id(),
        s.kind().label,
        s.accountNumber(),
        s.address(),
        s.periodStart() + " ~ " + s.periodEnd(),
        s.amountDue(),
        s.dueDate() == null ? "未知" : s.dueDate().toString(),
        s.status().name(),
        s.status().label,
        s.versionNo());
  }

  private IncidentDetail loadIncidentDetail(long id, Actor actor) {
    var d = cases.detail(id, actor);
    var incident = d.incident();
    var actions =
        incident.status().available().stream()
            .map(
                a ->
                    new IncidentActionOption(
                        a.name(),
                        a.label,
                        a.selectsHandler(),
                        a.requiresPublic(),
                        a.publicLabel(),
                        a.requiresInternal(),
                        a.internalLabel()))
            .toList();
    List<IncidentHandler> handlers =
        actions.stream().anyMatch(IncidentActionOption::selectsHandler)
            ? reminders.handlers(actor).stream()
                .filter(person -> !Objects.equals(person.id(), incident.handlerId()))
                .map(MobileAdminBillController::incidentHandler)
                .toList()
            : List.of();
    var events =
        d.events().stream()
            .map(
                e ->
                    new IncidentEventView(
                        e.action().label,
                        e.actorName(),
                        format(e.happenedAt()),
                        e.oldStatus() == null ? null : e.oldStatus().label,
                        e.newStatus() == null ? null : e.newStatus().label,
                        e.oldHandler(),
                        e.newHandler(),
                        e.publicNote(),
                        e.internalNote(),
                        e.feedbackOutcome() == null ? null : e.feedbackOutcome().label))
            .toList();
    var origin = d.origin();
    var billIssueOrigin =
        origin != null && origin.source() == IncidentTypes.Source.UTILITY_BILL
            ? new BillIssueOrigin(origin.billId(), origin.billVersion(), origin.sourceId())
            : null;
    return new IncidentDetail(
        incidentSummary(incident),
        incident.revision(),
        actions,
        handlers,
        events,
        incident.todo(),
        incident.source() == IncidentTypes.Source.UTILITY_MANUAL ? incident.sourceId() : null,
        billIssueOrigin,
        origin != null && billIssueOrigin == null
            ? new BusinessOrigin(origin.source(), origin.sourceId())
            : null,
        incident.attachmentKey() != null);
  }

  private IncidentSummary incidentSummary(IncidentCases.Incident s) {
    return new IncidentSummary(
        s.id(),
        s.sourceId(),
        s.source().label,
        s.category().label,
        s.severity().name(),
        s.severity().label,
        s.status().name(),
        s.status().label,
        format(s.detectedAt()),
        s.description(),
        s.handler(),
        s.result());
  }

  private static IncidentHandler incidentHandler(ManualUtilityReminders.Person person) {
    return new IncidentHandler(person.id(), person.displayName(), person.username());
  }

  private String format(OffsetDateTime time) {
    return time == null ? "" : time.atZoneSameInstant(zone).format(DATE_TIME);
  }
}
