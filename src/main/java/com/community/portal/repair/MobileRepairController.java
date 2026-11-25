package com.community.portal.repair;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import com.community.portal.web.BusinessList;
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
      List<Photo> photos) {}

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
            .toList());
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
        List.of());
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
    return value.atZoneSameInstant(zone).toOffsetDateTime();
  }
}
