package com.community.portal.bill;

import com.community.portal.bill.IncidentTypes.Registration;
import com.community.portal.bill.IncidentTypes.Severity;
import com.community.portal.bill.IncidentTypes.Source;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/admin/incidents/origins")
public class MobileIncidentOriginController {
  private final IncidentSources sources;
  private final IncidentCases cases;
  private final ZoneId zone;

  MobileIncidentOriginController(IncidentSources sources, IncidentCases cases, ZoneId zone) {
    this.sources = sources;
    this.cases = cases;
    this.zone = zone;
  }

  record Option(String id, String label) {}

  record IncidentLink(long id, String categoryLabel) {}

  record FormOptions(
      List<Option> categories, List<Option> severities, String defaultCategory, String localTime) {}

  record Lookup(
      Source source,
      String sourceLabel,
      long sourceId,
      String status,
      Long planId,
      LocalDate originalDate,
      String failure,
      Long billId,
      Integer billVersion,
      List<IncidentLink> incidents,
      String blockedReason,
      FormOptions form) {}

  record TransferResult(long incidentId, boolean existing) {}

  @GetMapping("/{source}/{id}")
  Lookup lookup(
      @PathVariable Source source,
      @PathVariable long id,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    requireSupported(source);
    var record = sources.record(source, id, actor, false);
    var origin = sources.origin(source, record, actor);
    var linked =
        cases.references(source.name(), id, actor).stream()
            .map(r -> new IncidentLink(r.id(), r.category().label))
            .toList();
    boolean transferable = source != Source.UTILITY_BILL && sources.transferable(source, record);
    return new Lookup(
        source,
        source.label,
        id,
        origin.status(),
        origin.planId(),
        origin.originalDate(),
        origin.failure(),
        origin.billId(),
        origin.billVersion(),
        linked,
        source != Source.UTILITY_BILL && !transferable ? sources.blockedReason(source) : null,
        transferable ? formOptions(source) : null);
  }

  @PostMapping(value = "/{source}/{id}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  TransferResult transfer(
      @PathVariable Source source,
      @PathVariable long id,
      @ModelAttribute Registration form,
      @RequestParam(required = false) MultipartFile attachment,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    requireSupported(source);
    if (source == Source.UTILITY_BILL) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请从原账单反馈办理。");
    }
    var created = cases.create(source, id, form, attachment, actor);
    return new TransferResult(created.id(), created.existing());
  }

  private FormOptions formOptions(Source source) {
    var categories = source.categories();
    return new FormOptions(
        categories.stream().map(c -> new Option(c.name(), c.label)).toList(),
        Arrays.stream(Severity.values()).map(s -> new Option(s.name(), s.label)).toList(),
        categories.getFirst().name(),
        LocalDateTime.now(zone).truncatedTo(ChronoUnit.MINUTES).toString());
  }

  private static void requireSupported(Source source) {
    if (source == Source.UTILITY_MANUAL) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请从人工提醒办理。");
    }
  }
}
