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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/staff/pets")
public class MobileStaffPetController {
  private static final DateTimeFormatter DATE_TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

  private final PetCare pets;
  private final ZoneId zone;

  MobileStaffPetController(PetCare pets, ZoneId zone) {
    this.pets = pets;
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
      boolean canArrive,
      boolean canCheck,
      List<CheckItem> checklist,
      List<Event> history) {}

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
        d.selectedCarer() && t.state() == PetTypes.State.CONFIRMED,
        d.selectedCarer() && t.state() == PetTypes.State.ARRIVED,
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
