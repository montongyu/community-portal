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
import java.util.Map;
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
  private final PetRescheduling rescheduling;
  private final PetReplacements replacements;
  private final ZoneId zone;

  MobileStaffPetController(
      PetCare pets,
      PetRefusals refusals,
      PetDossier dossier,
      PetRescheduling rescheduling,
      PetReplacements replacements,
      ZoneId zone) {
    this.pets = pets;
    this.refusals = refusals;
    this.dossier = dossier;
    this.rescheduling = rescheduling;
    this.replacements = replacements;
    this.zone = zone;
  }

  record Summary(
      long id,
      String communityName,
      String kind,
      String state,
      String status,
      String start,
      String end,
      int duration,
      BigDecimal fee,
      String feeBasis,
      String services,
      boolean applied,
      boolean selected,
      boolean otherSelected) {}

  record Page(List<Summary> entries, int page, int lastPage) {}

  record CheckItem(String id, String label, String doneAt) {}

  record Event(String actorName, String note, String occurredAt) {}

  record MessageView(String name, String note, String at) {}

  record ApplicationView(
      long id,
      String displayName,
      String start,
      String end,
      String note,
      String experience,
      String appliedAt,
      boolean chosen,
      String statusLabel,
      boolean canMessage,
      List<MessageView> messages,
      String meetingLabel,
      String meetingTime,
      String meetingNote,
      boolean ownerMet,
      boolean carerMet) {}

  record AgreementView(
      int version,
      String start,
      String end,
      String careSnapshot,
      String checklistSnapshot,
      BigDecimal fee,
      String feeBasis,
      boolean carerConfirmed) {}

  record KeyRecordView(int handoverRound, String label, String side, String name, String at) {}

  record RescheduleChangeView(
      long id,
      String status,
      String proposer,
      String reason,
      String oldStart,
      String oldEnd,
      String start,
      String end,
      String responder,
      String note,
      String decidedAt,
      boolean canDecide,
      boolean canWithdraw) {}

  record ReschedulePanelView(boolean canPropose, List<RescheduleChangeView> history) {}

  record RefusalView(
      long id,
      String status,
      String carer,
      String reason,
      String submittedAt,
      String reviewer,
      String reviewNote,
      String reviewedAt) {}

  record QualificationReviewView(
      String label, String reason, String note, String reviewer, String reviewedAt) {}

  record QualificationItem(
      String kind,
      String kindLabel,
      String status,
      String statusLabel,
      String experience,
      String submittedAt,
      boolean canSubmit,
      List<QualificationReviewView> reviews) {}

  record QualificationBoard(List<QualificationItem> items) {}

  record Detail(
      Summary task,
      String progressState,
      String progressDetail,
      String petName,
      String petNotes,
      String settlementLabel,
      String qualificationStatus,
      String qualificationLabel,
      String applyHint,
      AgreementView agreement,
      String careCard,
      String accessTitle,
      String address,
      String contact,
      String handover,
      boolean accessClosed,
      boolean selectedCarer,
      boolean otherCarerSelected,
      boolean canApply,
      boolean canArrive,
      boolean canCheck,
      boolean allChecklistDone,
      boolean canLeave,
      boolean canRefuse,
      boolean canReceiveKey,
      boolean canReturnKey,
      boolean keysPending,
      List<KeyRecordView> keys,
      List<CheckItem> checklist,
      String receipt,
      boolean hasPhoto,
      List<ApplicationView> applications,
      ReschedulePanelView rescheduling,
      List<RefusalView> refusals,
      List<Event> history) {}

  record ApplyInput(String startTime, String note) {}

  record NoteInput(String note) {}

  record RefusalInput(String reason) {}

  record RescheduleDecisionInput(PetRescheduling.Decision decision, String note) {}

  record QualificationInput(PetTypes.Kind kind, String experience) {}

  @GetMapping
  Page list(
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(required = false) PetTypes.State state,
      @RequestParam(required = false) String work,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.CARER);
    var result =
        pets.list(
            new BusinessList.Request(
                null,
                state == null ? null : state.name(),
                null,
                null,
                BusinessList.Sort.DEFAULT,
                page,
                20),
            actor,
            work == null || work.isBlank() ? null : work);
    var ids = result.entries().stream().map(PetCare.Summary::id).toList();
    var statuses = pets.carerStatuses(ids, actor);
    if (statuses == null) statuses = Map.of();
    var finalStatuses = statuses;
    return new Page(
        result.entries().stream().map(s -> summary(s, finalStatuses.get(s.id()))).toList(),
        result.page(),
        result.lastPage());
  }

  @GetMapping("/qualifications")
  QualificationBoard qualifications(@ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.CARER);
    return loadQualifications(actor);
  }

  @PostMapping("/qualifications")
  QualificationBoard submitQualification(
      @RequestBody QualificationInput input, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.CARER);
    if (input == null || input.kind() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择宠物类型。");
    }
    dossier.apply(input.kind(), input.experience() == null ? "" : input.experience(), actor);
    return loadQualifications(actor);
  }

  @PostMapping("/qualification")
  Page applyQualification(
      @RequestBody QualificationInput input, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.CARER);
    if (input == null || input.kind() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择宠物类型。");
    }
    dossier.apply(input.kind(), input.experience() == null ? "" : input.experience(), actor);
    return list(1, null, null, actor);
  }

  @GetMapping("/{id}")
  Detail detail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.CARER);
    return loadDetail(id, actor);
  }

  @GetMapping("/{id}/photo")
  ResponseEntity<Resource> photo(
      @PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.CARER);
    var photo = pets.photo(id, actor);
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .contentType(MediaType.parseMediaType(photo.mediaType()))
        .body(photo.resource());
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

  @PostMapping("/{id}/applications/{applicationId}/message")
  Detail message(
      @PathVariable long id,
      @PathVariable long applicationId,
      @RequestBody NoteInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.CARER);
    pets.message(
        id, applicationId, input == null || input.note() == null ? "" : input.note(), actor);
    return loadDetail(id, actor);
  }

  @PostMapping("/{id}/reschedule")
  Detail proposeReschedule(
      @PathVariable long id,
      @RequestBody PetRescheduling.Form input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.CARER);
    if (input == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写改约时间与原因。");
    }
    rescheduling.propose(id, input, actor);
    return loadDetail(id, actor);
  }

  @PostMapping("/{id}/reschedule/{changeId}")
  Detail decideReschedule(
      @PathVariable long id,
      @PathVariable long changeId,
      @RequestBody RescheduleDecisionInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.CARER);
    if (input == null || input.decision() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择改约处理方式。");
    }
    rescheduling.decide(
        id, changeId, input.decision(), input.note() == null ? "" : input.note(), actor);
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

  private QualificationBoard loadQualifications(Actor actor) {
    var items =
        java.util.Arrays.stream(PetTypes.Kind.values())
            .map(
                kind -> {
                  var q = dossier.qualification(actor.accountId(), actor.communityId(), kind);
                  var status = q == null ? "NONE" : q.status();
                  var statusLabel = qualificationStatusLabel(status);
                  var reviews = dossier.reviews(actor.accountId(), kind, actor);
                  return new QualificationItem(
                      kind.name(),
                      kind.label,
                      status,
                      statusLabel,
                      q == null ? "" : nullToEmpty(q.experience()),
                      q == null ? "" : nullToEmpty(format(q.submittedAt())),
                      q == null || "REJECTED".equals(status),
                      (reviews == null ? List.<PetDossier.Review>of() : reviews)
                          .stream()
                              .map(
                                  r ->
                                      new QualificationReviewView(
                                          r.label(),
                                          nullToEmpty(r.reason()),
                                          nullToEmpty(r.note()),
                                          nullToEmpty(r.reviewer()),
                                          nullToEmpty(format(r.reviewedAt()))))
                              .toList());
                })
            .toList();
    return new QualificationBoard(items);
  }

  private Detail loadDetail(long id, Actor actor) {
    var d = pets.detail(id, actor);
    var t = d.task();
    var access = d.access();
    var refusalList = refusals.history(d, actor);
    if (refusalList == null) refusalList = List.of();
    var reschedulePanel = rescheduling.panel(d, actor);
    if (reschedulePanel == null) {
      reschedulePanel = new PetRescheduling.Panel(List.of(), false, false, false, false);
    }
    var changes = replacements.visible(d, actor);
    if (changes == null) changes = List.of();
    var facts = pets.progressFacts(id, actor);
    var progress =
        PetProgress.detail(d, facts, actor, reschedulePanel, changes, refusalList, Map.of());

    boolean hasOwnApplication = !d.entries().isEmpty();
    boolean otherCarerSelected =
        hasOwnApplication
            && !d.selectedCarer()
            && t.state() != PetTypes.State.OPEN
            && t.state() != PetTypes.State.TERMINATED;
    var carerStatus =
        new PetCare.CarerTaskStatus(hasOwnApplication, d.selectedCarer(), otherCarerSelected);

    var qual = d.qualification();
    String qualStatus = qual == null ? "NONE" : qual.status();
    String qualLabel = qualificationStatusLabel(qualStatus);
    String applyHint =
        d.canApply()
            ? "当前可以提交照护申请。"
            : hasOwnApplication ? "您已提交申请，可在下方查看及沟通。" : "当前不可申请，请核对本类别接单资格、任务状态及可到访时段。";

    String settlementLabel =
        switch (t.state()) {
          case VERIFIED -> "模拟 · 已验收";
          case TERMINATED -> "模拟 · 已终止";
          default -> "模拟 · 待验收";
        };

    var agreement =
        d.agreement() == null
            ? null
            : new AgreementView(
                d.agreement().version(),
                format(d.agreement().startsAt()),
                format(d.agreement().endsAt()),
                nullToEmpty(d.agreement().careSnapshot()),
                nullToEmpty(d.agreement().checklistSnapshot()),
                d.agreement().fee(),
                d.agreement().feeBasis().label,
                d.carerConfirmed());

    boolean allChecklistDone = d.checklist().stream().allMatch(c -> c.doneAt() != null);
    boolean canLeave = d.selectedCarer() && t.state() == PetTypes.State.ARRIVED && allChecklistDone;
    boolean canRefuse =
        d.selectedCarer()
            && (t.state() == PetTypes.State.CONFIRMED || t.state() == PetTypes.State.ARRIVED)
            && refusalList.stream().noneMatch(r -> r.decision() == null);

    var applicationViews =
        d.entries().stream()
            .map(
                entry -> {
                  var app = entry.application();
                  boolean chosen = Objects.equals(d.selectedId(), app.id());
                  String appStatusLabel =
                      chosen
                          ? "已选定"
                          : t.state() == PetTypes.State.OPEN
                              ? "等待雇主处理"
                              : t.state() == PetTypes.State.TERMINATED ? "预约已终止" : "雇主已同意他人申请";
                  return new ApplicationView(
                      app.id(),
                      app.displayName(),
                      nullToEmpty(format(app.startsAt())),
                      nullToEmpty(format(app.endsAt())),
                      nullToEmpty(app.note()),
                      nullToEmpty(app.experience()),
                      nullToEmpty(format(app.appliedAt())),
                      chosen,
                      appStatusLabel,
                      !t.state().closed() && !otherCarerSelected,
                      entry.messages().stream()
                          .map(
                              m ->
                                  new MessageView(
                                      m.name(),
                                      nullToEmpty(m.note()),
                                      nullToEmpty(format(m.sentAt()))))
                          .toList(),
                      app.meetingKind() == null ? "" : app.meetingKind().label,
                      nullToEmpty(format(app.meetingStart())),
                      nullToEmpty(app.meetingNote()),
                      app.ownerMet(),
                      app.carerMet());
                })
            .toList();

    var finalPanel = reschedulePanel;
    var rescheduleView =
        new ReschedulePanelView(
            finalPanel.canPropose(),
            finalPanel.history().stream()
                .map(
                    ch ->
                        new RescheduleChangeView(
                            ch.id(),
                            ch.decision() == null
                                ? (ch.proposerRole() == Role.CARER ? "等待雇主处理" : "等待照护者处理")
                                : ch.decision().label,
                            ch.proposer(),
                            nullToEmpty(ch.reason()),
                            nullToEmpty(format(ch.oldStart())),
                            nullToEmpty(format(ch.oldEnd())),
                            nullToEmpty(format(ch.startsAt())),
                            nullToEmpty(format(ch.endsAt())),
                            nullToEmpty(ch.responder()),
                            nullToEmpty(ch.decisionNote()),
                            nullToEmpty(format(ch.decidedAt())),
                            ch.decision() == null && finalPanel.canDecide(),
                            ch.decision() == null && finalPanel.canWithdraw()))
                .toList());

    var refusalViews =
        refusalList.stream()
            .map(
                r ->
                    new RefusalView(
                        r.id(),
                        r.status(),
                        r.carer(),
                        nullToEmpty(r.reason()),
                        nullToEmpty(format(r.submittedAt())),
                        nullToEmpty(r.reviewer()),
                        nullToEmpty(r.reviewNote()),
                        nullToEmpty(format(r.reviewedAt()))))
            .toList();

    return new Detail(
        summary(t, carerStatus),
        progress.state(),
        nullToEmpty(progress.explanation()),
        nullToEmpty(d.petName()),
        nullToEmpty(d.petNotes()),
        settlementLabel,
        qualStatus,
        qualLabel,
        applyHint,
        agreement,
        d.agreement() == null ? "" : nullToEmpty(d.agreement().careSnapshot()),
        access == null ? "" : nullToEmpty(access.title()),
        access == null ? null : access.address(),
        access == null ? null : access.contact(),
        access == null ? null : access.handover(),
        t.state().closed() && d.selectedCarer(),
        d.selectedCarer(),
        otherCarerSelected,
        d.canApply(),
        d.selectedCarer() && t.state() == PetTypes.State.CONFIRMED,
        d.selectedCarer() && t.state() == PetTypes.State.ARRIVED,
        allChecklistDone,
        canLeave,
        canRefuse,
        d.keyProgress().canReceive(),
        d.keyProgress().canReturn(),
        d.keyProgress().pending(),
        d.keys().stream()
            .map(
                k ->
                    new KeyRecordView(
                        k.handoverRound(),
                        k.step().label,
                        k.side(),
                        k.name(),
                        nullToEmpty(format(k.occurredAt()))))
            .toList(),
        d.checklist().stream()
            .map(c -> new CheckItem(c.item().name(), c.item().label, format(c.doneAt())))
            .toList(),
        nullToEmpty(d.receipt()),
        d.hasPhoto(),
        applicationViews,
        rescheduleView,
        refusalViews,
        d.history().stream()
            .map(e -> new Event(e.actorName(), e.note(), format(e.occurredAt())))
            .toList());
  }

  private Summary summary(PetCare.Summary s, PetCare.CarerTaskStatus carerStatus) {
    boolean applied = carerStatus != null && carerStatus.applied();
    boolean selected = carerStatus != null && carerStatus.selected();
    boolean otherSelected = carerStatus != null && carerStatus.otherSelected();
    String statusLabel =
        otherSelected
            ? "雇主已同意他人申请"
            : s.state() == PetTypes.State.OPEN && applied ? "已提交申请" : s.state().label;
    return new Summary(
        s.id(),
        nullToEmpty(s.communityName()),
        s.petType().label,
        s.state().name(),
        statusLabel,
        format(s.windowStart()),
        format(s.windowEnd()),
        s.durationMinutes(),
        s.fee(),
        s.feeBasis().label,
        nullToEmpty(s.services()),
        applied,
        selected,
        otherSelected);
  }

  private static String qualificationStatusLabel(String status) {
    return switch (status) {
      case "APPROVED" -> "资格已通过";
      case "PENDING" -> "资格待审核";
      case "REJECTED" -> "资格未通过";
      default -> "尚未申请本类别资格";
    };
  }

  private static String nullToEmpty(String text) {
    return text == null ? "" : text;
  }

  private String format(OffsetDateTime value) {
    return value == null ? null : DATE_TIME.format(value.atZoneSameInstant(zone));
  }
}
