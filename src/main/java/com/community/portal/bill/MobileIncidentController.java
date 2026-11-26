package com.community.portal.bill;

import com.community.portal.bill.IncidentTypes.Filter;
import com.community.portal.bill.IncidentTypes.Outcome;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import com.community.portal.web.ImageStorage;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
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
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/incidents")
public class MobileIncidentController {
  private static final DateTimeFormatter DATE_TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

  private final IncidentCases cases;
  private final ImageStorage images;
  private final ZoneId zone;

  MobileIncidentController(IncidentCases cases, ImageStorage images, ZoneId zone) {
    this.cases = cases;
    this.images = images;
    this.zone = zone;
  }

  record Option(String id, String label) {}

  record OriginView(
      String sourceLabel,
      long sourceId,
      String status,
      String targetKind,
      Long targetId,
      String targetLabel) {}

  record Summary(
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
      String todo,
      String result,
      boolean hasAttachment) {}

  record EventView(
      String actionLabel,
      String actorName,
      String happenedAt,
      String oldStatusLabel,
      String newStatusLabel,
      String publicNote,
      String feedbackOutcomeLabel) {}

  record Detail(
      Summary incident,
      int revision,
      String accountNumber,
      OriginView origin,
      List<EventView> events,
      boolean feedbackAllowed,
      List<Option> outcomes) {}

  record IncidentList(List<Summary> incidents) {}

  record FeedbackInput(int revision, Outcome outcome, String note) {}

  @GetMapping
  IncidentList list(@ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    var entries =
        cases.list(new Filter(null, null, null, null, null, null), actor).stream()
            .map(this::summary)
            .toList();
    return new IncidentList(entries);
  }

  @GetMapping("/{id}")
  Detail detail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return detailView(id, actor);
  }

  @PostMapping("/{id}/feedback")
  Detail feedback(
      @PathVariable long id,
      @RequestBody FeedbackInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (input == null || input.outcome() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择反馈结果。");
    }
    cases.feedback(id, input.revision(), input.outcome(), input.note(), actor);
    return detailView(id, actor);
  }

  @GetMapping("/{id}/attachment")
  ResponseEntity<Resource> attachment(
      @PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    var attachment = cases.attachment(id, actor);
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(attachment.mediaType()))
        .cacheControl(CacheControl.noStore())
        .body(images.read(attachment.key()));
  }

  private Detail detailView(long id, Actor actor) {
    var d = cases.detail(id, actor);
    var inc = d.incident();
    OriginView origin = null;
    if (d.origin() != null) {
      var o = d.origin();
      String kind = null;
      Long targetId = null;
      String label = null;
      switch (o.source()) {
        case MEAL -> {
          kind = "MEAL";
          targetId = o.sourceId();
          label = "查看助餐订单 #" + targetId;
        }
        case PET -> {
          kind = "PET";
          targetId = o.sourceId();
          label = "查看宠物照护 #" + targetId;
        }
        case REPAIR -> {
          kind = "REPAIR";
          targetId = o.sourceId();
          label = "查看报修工单 #" + targetId;
        }
        case UTILITY_BILL -> {
          if (o.billId() != null) {
            kind = "BILL";
            targetId = o.billId();
            label = "查看水电账单 #" + targetId;
          }
        }
        case RECURRING -> {
          if (o.planId() != null) {
            kind = "PLAN";
            targetId = o.planId();
            label = "查看周期计划 #" + targetId;
          }
        }
        case UTILITY_MANUAL -> {}
      }
      origin = new OriginView(o.source().label, o.sourceId(), o.status(), kind, targetId, label);
    }
    var events =
        d.events().stream()
            .map(
                e ->
                    new EventView(
                        e.action().label,
                        e.actorName(),
                        format(e.happenedAt()),
                        e.oldStatus() == null ? null : e.oldStatus().label,
                        e.newStatus() == null ? null : e.newStatus().label,
                        e.publicNote(),
                        e.feedbackOutcome() == null ? null : e.feedbackOutcome().label))
            .toList();
    return new Detail(
        summary(inc),
        inc.revision(),
        inc.accountNumber(),
        origin,
        events,
        cases.feedbackAllowed(inc, actor),
        Arrays.stream(Outcome.values()).map(o -> new Option(o.name(), o.label)).toList());
  }

  private Summary summary(IncidentCases.Incident inc) {
    return new Summary(
        inc.id(),
        inc.source().label,
        inc.category().label,
        inc.severity().name(),
        inc.severity().label,
        inc.status().name(),
        inc.status().label,
        format(inc.detectedAt()),
        inc.description(),
        inc.handler(),
        inc.todo(),
        inc.result(),
        inc.attachmentKey() != null);
  }

  private String format(OffsetDateTime value) {
    return value == null ? null : DATE_TIME.format(value.atZoneSameInstant(zone));
  }
}
