package com.community.portal.pet;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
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
@RequestMapping(SecurityConfig.MOBILE + "/pet-cases")
public class MobilePetCaseController {
  private static final DateTimeFormatter DATE_TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

  private final PetCare pets;
  private final PetReplacements replacements;
  private final PetCaseRecords records;
  private final ZoneId zone;

  MobilePetCaseController(
      PetCare pets, PetReplacements replacements, PetCaseRecords records, ZoneId zone) {
    this.pets = pets;
    this.replacements = replacements;
    this.records = records;
    this.zone = zone;
  }

  record CandidateView(long id, String name) {}

  record ReplacementView(
      long id,
      String former,
      String candidate,
      String reason,
      String handover,
      String keyFollowup,
      String proposedAt,
      boolean pending,
      boolean ownerConfirmed,
      boolean candidateConfirmed,
      String effectiveAt,
      String withdrawnAt,
      boolean canConfirm,
      boolean canWithdraw,
      boolean canHandover) {}

  record ReplacementBoard(
      boolean canPropose, List<CandidateView> candidates, List<ReplacementView> history) {}

  record ProposeReplacementInput(
      long candidateId, String startTime, String reason, String handover) {}

  record NoteInput(String note) {}

  record ReviewView(int rating, String note, String writer, String writtenAt) {}

  record EntryView(
      long id,
      String kind,
      String kindLabel,
      String author,
      String note,
      String recordedAt,
      boolean hasPhoto,
      boolean reviewed) {}

  record ReportView(
      long id,
      long incidentId,
      String kind,
      String kindLabel,
      String status,
      String result,
      boolean resolved,
      boolean canAppeal,
      List<EntryView> entries) {}

  record CaseBoard(
      long taskId,
      boolean canWrite,
      boolean canReview,
      List<ReviewView> reviews,
      List<ReportView> reports) {}

  record ReviewInput(int rating, String note) {}

  @GetMapping("/{taskId}/replacements")
  ReplacementBoard replacements(
      @PathVariable long taskId, @ModelAttribute("currentActor") Actor actor) {
    requireParticipantRole(actor);
    return loadReplacements(taskId, actor);
  }

  @PostMapping("/{taskId}/replacements")
  ReplacementBoard proposeReplacement(
      @PathVariable long taskId,
      @RequestBody ProposeReplacementInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (input == null || input.candidateId() <= 0) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择候选照护者。");
    }
    LocalTime start = null;
    if (input.startTime() != null && !input.startTime().isBlank()) {
      try {
        start = LocalTime.parse(input.startTime().trim());
      } catch (java.time.format.DateTimeParseException ex) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "开始时间格式不正确，请使用 HH:mm。");
      }
    }
    replacements.propose(
        taskId,
        new PetReplacements.Form(
            input.candidateId(),
            start,
            input.reason() == null ? "" : input.reason(),
            input.handover() == null ? "" : input.handover()),
        actor);
    return loadReplacements(taskId, actor);
  }

  @PostMapping("/{taskId}/replacements/{replacement}/confirm")
  ReplacementBoard confirmReplacement(
      @PathVariable long taskId,
      @PathVariable long replacement,
      @ModelAttribute("currentActor") Actor actor) {
    requireParticipantRole(actor);
    replacements.confirm(taskId, replacement, actor);
    return loadReplacements(taskId, actor);
  }

  @PostMapping("/{taskId}/replacements/{replacement}/withdraw")
  ReplacementBoard withdrawReplacement(
      @PathVariable long taskId,
      @PathVariable long replacement,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    replacements.withdraw(taskId, replacement, actor);
    return loadReplacements(taskId, actor);
  }

  @PostMapping("/{taskId}/replacements/{replacement}/handover")
  ReplacementBoard handoverReplacement(
      @PathVariable long taskId,
      @PathVariable long replacement,
      @RequestBody NoteInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    replacements.recordHandover(
        taskId, replacement, input == null || input.note() == null ? "" : input.note(), actor);
    return loadReplacements(taskId, actor);
  }

  @GetMapping("/{taskId}/records")
  CaseBoard records(@PathVariable long taskId, @ModelAttribute("currentActor") Actor actor) {
    requireParticipantRole(actor);
    return mapBoard(records.page(taskId, actor));
  }

  @PostMapping("/{taskId}/records/review")
  CaseBoard review(
      @PathVariable long taskId,
      @RequestBody ReviewInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (input == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写评分和评价内容。");
    }
    records.evaluate(taskId, input.rating(), input.note() == null ? "" : input.note(), actor);
    return mapBoard(records.page(taskId, actor));
  }

  @PostMapping(path = "/{taskId}/records/report", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  CaseBoard report(
      @PathVariable long taskId,
      @RequestParam PetCaseRecords.Kind kind,
      @RequestParam String note,
      @RequestParam(required = false) MultipartFile photo,
      @ModelAttribute("currentActor") Actor actor) {
    requireParticipantRole(actor);
    records.report(taskId, kind, note, photo, actor);
    return mapBoard(records.page(taskId, actor));
  }

  @PostMapping(path = "/{taskId}/records/{report}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  CaseBoard submitEntry(
      @PathVariable long taskId,
      @PathVariable long report,
      @RequestParam PetCaseRecords.EntryKind kind,
      @RequestParam String note,
      @RequestParam(required = false) MultipartFile photo,
      @ModelAttribute("currentActor") Actor actor) {
    requireParticipantRole(actor);
    records.submit(taskId, report, kind, note, photo, actor);
    return mapBoard(records.page(taskId, actor));
  }

  @GetMapping("/admin/incidents/{incidentId}")
  CaseBoard adminRecords(
      @PathVariable long incidentId, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    return mapBoard(records.admin(incidentId, actor));
  }

  @PostMapping("/admin/incidents/{incidentId}/appeals/{appeal}/review")
  CaseBoard reconsiderAppeal(
      @PathVariable long incidentId,
      @PathVariable long appeal,
      @RequestBody NoteInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    records.reconsider(
        incidentId, appeal, input == null || input.note() == null ? "" : input.note(), actor);
    return mapBoard(records.admin(incidentId, actor));
  }

  private ReplacementBoard loadReplacements(long taskId, Actor actor) {
    var detail = pets.detail(taskId, actor);
    var candidates =
        replacements.candidates(detail, actor).stream()
            .map(c -> new CandidateView(c.id(), c.name()))
            .toList();
    boolean isResident = actor.role() == Role.RESIDENT;
    var history =
        replacements.visible(detail, actor).stream()
            .map(
                h -> {
                  var p = h.proposal();
                  boolean canConfirm =
                      p.pending()
                          && ((isResident && p.ownerAt() == null)
                              || (!isResident
                                  && p.candidateAccount() == actor.accountId()
                                  && p.candidateAt() == null));
                  return new ReplacementView(
                      p.id(),
                      p.former(),
                      p.candidate(),
                      p.reason(),
                      p.handover(),
                      p.keyFollowup(),
                      format(p.proposedAt()),
                      p.pending(),
                      p.ownerAt() != null,
                      p.candidateAt() != null,
                      format(p.effectiveAt()),
                      format(p.withdrawnAt()),
                      canConfirm,
                      isResident && p.pending(),
                      isResident && p.effectiveAt() != null);
                })
            .toList();
    return new ReplacementBoard(isResident && !candidates.isEmpty(), candidates, history);
  }

  private CaseBoard mapBoard(PetCaseRecords.Page p) {
    return new CaseBoard(
        p.taskId(),
        p.canWrite(),
        p.canReview(),
        p.reviews().stream()
            .map(r -> new ReviewView(r.rating(), r.note(), r.writer(), format(r.writtenAt())))
            .toList(),
        p.reports().stream()
            .map(
                t -> {
                  var r = t.report();
                  return new ReportView(
                      r.id(),
                      r.incidentId(),
                      r.kind().name(),
                      r.kind().label,
                      r.status(),
                      r.result() == null ? "" : r.result(),
                      r.resolved(),
                      r.canAppeal(),
                      t.entries().stream()
                          .map(
                              e ->
                                  new EntryView(
                                      e.id(),
                                      e.kind().name(),
                                      e.kind().label,
                                      e.author(),
                                      e.note(),
                                      format(e.recordedAt()),
                                      e.hasPhoto(),
                                      e.reviewed()))
                          .toList());
                })
            .toList());
  }

  private static void requireParticipantRole(Actor actor) {
    if (actor.role() != Role.RESIDENT && actor.role() != Role.CARER) {
      throw new AccessDeniedException("仅居民或照护者可办理宠物换人与评价申诉。");
    }
  }

  private String format(OffsetDateTime time) {
    return time == null ? "" : DATE_TIME.format(time.atZoneSameInstant(zone));
  }
}
