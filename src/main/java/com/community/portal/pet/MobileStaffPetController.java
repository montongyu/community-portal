package com.community.portal.pet;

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
import org.springframework.http.MediaType;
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
@RequestMapping(SecurityConfig.MOBILE + "/staff/pets")
public class MobileStaffPetController {
  private static final DateTimeFormatter DATE_TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

  private final PetCare pets;
  private final PetRefusals refusals;
  private final PetDossier dossier;
  private final ZoneId zone;

  MobileStaffPetController(PetCare pets, PetRefusals refusals, PetDossier dossier, ZoneId zone) {
    this.pets = pets;
    this.refusals = refusals;
    this.dossier = dossier;
    this.zone = zone;
  }

  record Summary(
      long id,
      String kind,
      String state,
      String status,
      String start,
      String end,
      int duration,
      BigDecimal fee,
      String feeBasis,
      String services) {}

  record Page(List<Summary> entries, int page, int lastPage) {}

  record CheckItem(String id, String label, String doneAt) {}

  record Event(String actorName, String note, String occurredAt) {}

  record Detail(
      Summary task,
      String petName,
      String careCard,
      String address,
      String contact,
      String handover,
      boolean canApply,
      boolean canArrive,
      boolean canCheck,
      boolean canLeave,
      boolean canRefuse,
      boolean canReceiveKey,
      boolean canReturnKey,
      List<CheckItem> checklist,
      List<Event> history) {}

  record ApplyInput(String startTime, String note) {}

  record RefusalInput(String reason) {}

  record QualificationInput(PetTypes.Kind kind, String experience) {}

  @GetMapping
  Page list(
      @RequestParam(defaultValue = "1") int page, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.CARER);
    var result =
        pets.list(
            new BusinessList.Request(null, null, null, null, BusinessList.Sort.DEFAULT, page, 20),
            actor,
            null);
    return new Page(
        result.entries().stream().map(this::summary).toList(), result.page(), result.lastPage());
  }

  @GetMapping("/{id}")
  Detail detail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.CARER);
    return loadDetail(id, actor);
  }

  @PostMapping("/{id}/arrive")
  Detail arrive(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.CARER);
    pets.arrive(id, actor);
    return loadDetail(id, actor);
  }

  @PostMapping("/{id}/checklist/{item}")
  Detail check(
      @PathVariable long id,
      @PathVariable PetTypes.Item item,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.CARER);
    pets.complete(id, item, actor);
    return loadDetail(id, actor);
  }

  @PostMapping("/{id}/apply")
  Detail apply(
      @PathVariable long id,
      @RequestBody ApplyInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.CARER);
    if (input == null || input.startTime() == null || input.startTime().isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写可上门开始时间（如 09:30）。");
    }
    try {
      var start = java.time.LocalTime.parse(input.startTime().trim());
      pets.apply(id, start, input.note() == null ? "" : input.note(), actor);
    } catch (java.time.format.DateTimeParseException ex) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "时间格式不正确，请使用 HH:mm。");
    }
    return loadDetail(id, actor);
  }

  @PostMapping(path = "/{id}/leave", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  Detail leave(
      @PathVariable long id,
      @RequestParam(defaultValue = "true") boolean doors,
      @RequestParam(defaultValue = "true") boolean petSafe,
      @RequestParam String note,
      @RequestParam(required = false) MultipartFile photo,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.CARER);
    pets.leave(id, doors, petSafe, note, photo, actor);
    return loadDetail(id, actor);
  }

  @PostMapping("/{id}/refusals")
  Detail refuse(
      @PathVariable long id,
      @RequestBody RefusalInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.CARER);
    refusals.submit(id, input == null || input.reason() == null ? "" : input.reason(), actor);
    return loadDetail(id, actor);
  }

  @PostMapping("/{id}/keys/{step}")
  Detail key(
      @PathVariable long id,
      @PathVariable PetTypes.KeyStep step,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.CARER);
    pets.key(id, step, actor);
    return loadDetail(id, actor);
  }

  @PostMapping("/qualification")
  Page applyQualification(
      @RequestBody QualificationInput input, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.CARER);
    if (input == null || input.kind() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择宠物类型。");
    }
    dossier.apply(input.kind(), input.experience() == null ? "" : input.experience(), actor);
    return list(1, actor);
  }

  private Detail loadDetail(long id, Actor actor) {
    var d = pets.detail(id, actor);
    var t = d.task();
    var access = d.access();
    return new Detail(
        summary(t),
        d.petName(),
        d.agreement() == null ? "" : d.agreement().careSnapshot(),
        access == null ? null : access.address(),
        access == null ? null : access.contact(),
        access == null ? null : access.handover(),
        t.state() == PetTypes.State.OPEN && !d.selectedCarer(),
        d.selectedCarer() && t.state() == PetTypes.State.CONFIRMED,
        d.selectedCarer() && t.state() == PetTypes.State.ARRIVED,
        d.selectedCarer() && t.state() == PetTypes.State.ARRIVED,
        d.selectedCarer()
            && (t.state() == PetTypes.State.CONFIRMED || t.state() == PetTypes.State.ARRIVED),
        d.keyProgress().canReceive(),
        d.keyProgress().canReturn(),
        d.checklist().stream()
            .map(c -> new CheckItem(c.item().name(), c.item().label, format(c.doneAt())))
            .toList(),
        d.history().stream()
            .map(e -> new Event(e.actorName(), e.note(), format(e.occurredAt())))
            .toList());
  }

  private Summary summary(PetCare.Summary s) {
    return new Summary(
        s.id(),
        s.petType().label,
        s.state().name(),
        s.state().label,
        format(s.windowStart()),
        format(s.windowEnd()),
        s.durationMinutes(),
        s.fee(),
        s.feeBasis().label,
        s.services());
  }

  private String format(OffsetDateTime value) {
    return value == null ? null : DATE_TIME.format(value.atZoneSameInstant(zone));
  }
}
