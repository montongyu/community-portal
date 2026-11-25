package com.community.portal.household;

import com.community.portal.household.FamilyPermission.UtilityKind;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/bills/link-requests")
public class MobileUtilityLinkController {
  private final UtilityLinkRequests requests;
  private final ZoneId zone;

  MobileUtilityLinkController(UtilityLinkRequests requests, ZoneId zone) {
    this.requests = requests;
    this.zone = zone;
  }

  record Household(long id, String name) {}

  record Input(
      Long household,
      UtilityKind kind,
      String number,
      String address,
      String note,
      Long previous) {}

  record Entry(
      long id,
      long householdId,
      String householdName,
      UtilityKind kind,
      String kindLabel,
      String accountNumber,
      String address,
      String note,
      OffsetDateTime submittedAt,
      String status,
      String statusLabel,
      String reviewNote,
      OffsetDateTime reviewedAt,
      String reviewer,
      Long previousId,
      boolean revised) {}

  record Overview(List<Household> households, List<Entry> entries) {}

  record Created(long id) {}

  @GetMapping
  Overview list(@ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return new Overview(
        requests.owned(actor).stream().map(h -> new Household(h.id(), h.name())).toList(),
        requests.list(actor, null).stream().map(this::entry).toList());
  }

  @GetMapping("/{id}")
  Entry detail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return entry(requests.get(id, actor, false));
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  Created submit(@RequestBody Input input, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (input.household() == null || input.kind() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择家庭及户号类型。");
    }
    return new Created(
        requests.submit(
            input.household(),
            input.kind(),
            input.number(),
            input.address(),
            input.note(),
            input.previous(),
            actor));
  }

  private Entry entry(UtilityLinkRequests.Request row) {
    return new Entry(
        row.id(),
        row.householdId(),
        row.householdName(),
        row.kind(),
        row.kind().label,
        row.accountNumber(),
        row.address(),
        row.note(),
        local(row.submittedAt()),
        row.status().name(),
        row.status().label,
        row.reviewNote(),
        local(row.reviewedAt()),
        row.reviewer(),
        row.previousId(),
        row.revised());
  }

  private OffsetDateTime local(OffsetDateTime time) {
    return time == null ? null : time.atZoneSameInstant(zone).toOffsetDateTime();
  }
}
