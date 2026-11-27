package com.community.portal.household;

import com.community.portal.household.FamilyPermission.UtilityKind;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/admin/households")
public class MobileAdminHouseholdController {
  private static final DateTimeFormatter DATE_TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

  private final HouseholdService households;
  private final FamilyHandoffs handoffs;
  private final UtilityLinkRequests utilityRequests;
  private final ZoneId zone;

  MobileAdminHouseholdController(
      HouseholdService households,
      FamilyHandoffs handoffs,
      UtilityLinkRequests utilityRequests,
      ZoneId zone) {
    this.households = households;
    this.handoffs = handoffs;
    this.utilityRequests = utilityRequests;
    this.zone = zone;
  }

  record HandoffView(
      long id,
      String household,
      String kindLabel,
      long originalId,
      String todo,
      String previous,
      String receiver,
      String createdAt,
      boolean claimed,
      String claimant,
      boolean completed,
      String result) {}

  record HandoffList(List<HandoffView> entries) {}

  record HandoffInput(boolean complete, String result) {}

  record ConflictView(
      long accountId,
      String username,
      String displayName,
      long householdId,
      String householdName) {}

  record HouseholdView(long id, String name, String ownerName) {}

  record UtilityLinkView(
      long id,
      String householdName,
      String requesterName,
      String kindLabel,
      String accountNumber,
      String address,
      String status,
      String statusLabel,
      String submittedAt,
      String reviewNote) {}

  record UtilityLinkDecisionInput(UtilityLinkRequests.Decision decision, String note) {}

  record UtilityKindOption(String id, String label) {}

  record ManualUtilityLinkInput(
      long householdId, UtilityKind kind, String number, String address) {}

  record AuditSummary(
      List<ConflictView> conflicts,
      List<HouseholdView> households,
      long pendingUtilityLinks,
      List<UtilityLinkView> utilityLinks,
      List<UtilityKindOption> utilityKinds) {}

  @GetMapping("/handoffs")
  HandoffList handoffs(@ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    return new HandoffList(
        handoffs.list(null, actor).stream()
            .map(
                h ->
                    new HandoffView(
                        h.id(),
                        h.household(),
                        h.kind().label,
                        h.originalId(),
                        h.todo(),
                        h.previous(),
                        h.receiver(),
                        format(h.createdAt()),
                        h.claimedBy() != null,
                        h.claimant(),
                        h.completedAt() != null,
                        h.result()))
            .toList());
  }

  @PostMapping("/handoffs/{id}")
  HandoffList handleHandoff(
      @PathVariable long id,
      @RequestBody HandoffInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    handoffs.handle(
        id,
        null,
        input != null && input.complete(),
        input == null || input.result() == null ? "" : input.result(),
        actor);
    return handoffs(actor);
  }

  @GetMapping("/audit")
  AuditSummary audit(@ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    var conflicts =
        households.membershipConflicts(actor).stream()
            .map(
                c ->
                    new ConflictView(
                        c.accountId(),
                        c.username(),
                        c.displayName(),
                        c.householdId(),
                        c.householdName()))
            .toList();
    var homes =
        households.adminList(actor).stream()
            .map(h -> new HouseholdView(h.id(), h.name(), h.ownerName()))
            .toList();
    var allLinks =
        utilityRequests.list(actor, null).stream()
            .map(
                q ->
                    new UtilityLinkView(
                        q.id(),
                        q.householdName(),
                        q.requesterName(),
                        q.kind().label,
                        q.accountNumber(),
                        q.address(),
                        q.status().name(),
                        q.status().label,
                        format(q.submittedAt()),
                        q.reviewNote()))
            .toList();
    long pendingLinks = allLinks.stream().filter(q -> "PENDING".equals(q.status())).count();
    var kinds =
        Arrays.stream(UtilityKind.values())
            .map(k -> new UtilityKindOption(k.name(), k.label))
            .toList();
    return new AuditSummary(conflicts, homes, pendingLinks, allLinks, kinds);
  }

  @PostMapping("/utility-links")
  AuditSummary linkUtility(
      @RequestBody ManualUtilityLinkInput input, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    if (input == null || input.householdId() <= 0 || input.kind() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择家庭和费用类型。");
    }
    households.linkUtility(
        input.householdId(), input.kind(), input.number(), input.address(), actor);
    return audit(actor);
  }

  @PostMapping("/utility-links/{id}")
  AuditSummary reviewUtilityLink(
      @PathVariable long id,
      @RequestBody UtilityLinkDecisionInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    if (input == null || input.decision() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择审核结论。");
    }
    utilityRequests.review(id, input.decision(), input.note() == null ? "" : input.note(), actor);
    return audit(actor);
  }

  private String format(OffsetDateTime time) {
    return time == null ? "" : time.atZoneSameInstant(zone).format(DATE_TIME);
  }
}
