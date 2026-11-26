package com.community.portal.bill;

import com.community.portal.bill.BillTypes.Decision;
import com.community.portal.bill.BillTypes.Filter;
import com.community.portal.bill.IncidentTypes.Action;
import com.community.portal.bill.IncidentTypes.Update;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import com.community.portal.web.BusinessList;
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
public class MobileAdminBillController {
  private static final DateTimeFormatter DATE_TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

  private final UtilityBills bills;
  private final BillQueries queries;
  private final IncidentCases cases;
  private final ZoneId zone;

  MobileAdminBillController(
      UtilityBills bills, BillQueries queries, IncidentCases cases, ZoneId zone) {
    this.bills = bills;
    this.queries = queries;
    this.cases = cases;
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

  record FeedbackRow(
      long id,
      int versionNo,
      BigDecimal amount,
      String submitter,
      String submittedAt,
      String note,
      String decision,
      String basis) {}

  record BillDetail(BillRow bill, List<FeedbackRow> feedbacks) {}

  record BillReviewInput(int version, long feedbackId, Decision decision, String basis) {}

  record IncidentSummary(
      long id,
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

  record IncidentList(List<IncidentSummary> incidents) {}

  record IncidentActionOption(String id, String label, boolean requiresPublic) {}

  record IncidentEventView(String actionLabel, String actorName, String happenedAt, String note) {}

  record IncidentDetail(
      IncidentSummary incident,
      int revision,
      List<IncidentActionOption> actions,
      List<IncidentEventView> events) {}

  record IncidentActionInput(int revision, Action action, String publicNote, String internalNote) {}

  @GetMapping("/bills")
  BillPage listBills(
      @RequestParam(defaultValue = "1") int page, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    var res =
        queries.list(
            new Filter(null, null, null, null),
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
  IncidentList listIncidents(@ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    var list =
        cases.list(new IncidentTypes.Filter(null, null, null, null, null, null), actor).stream()
            .map(this::incidentSummary)
            .toList();
    return new IncidentList(list);
  }

  @GetMapping("/incidents/{id}")
  IncidentDetail incidentDetail(
      @PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    return loadIncidentDetail(id, actor);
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
    Long handlerId = input.action().selectsHandler() ? actor.accountId() : null;
    cases.update(
        id,
        new Update(
            input.revision(),
            input.action(),
            handlerId,
            input.publicNote() == null ? "" : input.publicNote(),
            input.internalNote() == null ? "" : input.internalNote()),
        actor);
    return loadIncidentDetail(id, actor);
  }

  private BillDetail loadBillDetail(long id, Actor actor) {
    var detail = bills.detail(id, actor);
    var feedbacks =
        detail.history().stream()
            .flatMap(
                h ->
                    h.feedback().stream()
                        .map(
                            f ->
                                new FeedbackRow(
                                    f.id(),
                                    h.version().versionNo(),
                                    f.reportedAmount(),
                                    f.submitter(),
                                    format(f.submittedAt()),
                                    f.note(),
                                    f.decision() == null ? "" : f.decision().label,
                                    f.reviewBasis())))
            .toList();
    return new BillDetail(billRow(detail.bill()), feedbacks);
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
    var actions =
        d.incident().status().available().stream()
            .map(a -> new IncidentActionOption(a.name(), a.label, a.requiresPublic()))
            .toList();
    var events =
        d.events().stream()
            .map(
                e ->
                    new IncidentEventView(
                        e.action().label,
                        e.actorName(),
                        format(e.happenedAt()),
                        e.publicNote() != null && !e.publicNote().isBlank()
                            ? e.publicNote()
                            : (e.internalNote() == null ? "" : e.internalNote())))
            .toList();
    return new IncidentDetail(
        incidentSummary(d.incident()), d.incident().revision(), actions, events);
  }

  private IncidentSummary incidentSummary(IncidentCases.Incident s) {
    return new IncidentSummary(
        s.id(),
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

  private String format(OffsetDateTime time) {
    return time == null ? "" : time.atZoneSameInstant(zone).format(DATE_TIME);
  }
}
