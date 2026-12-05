package com.community.portal.pet;

import com.community.portal.identity.AccountProfiles;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import com.community.portal.web.BusinessList;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.stream.Stream;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/pets")
public class MobilePetController {
  private final PetCare pets;
  private final PetDossier dossier;
  private final PetRescheduling rescheduling;
  private final PetReplacements replacements;
  private final PetRefusals refusals;
  private final AccountProfiles profiles;
  private final JdbcClient jdbc;
  private final ObjectMapper json;
  private final ZoneId zone;

  MobilePetController(
      PetCare pets,
      PetDossier dossier,
      PetRescheduling rescheduling,
      PetReplacements replacements,
      PetRefusals refusals,
      AccountProfiles profiles,
      JdbcClient jdbc,
      ObjectMapper json,
      ZoneId zone) {
    this.pets = pets;
    this.dossier = dossier;
    this.rescheduling = rescheduling;
    this.replacements = replacements;
    this.refusals = refusals;
    this.profiles = profiles;
    this.jdbc = jdbc;
    this.json = json;
    this.zone = zone;
  }

  record Option(String id, String label) {}

  record PetOption(long id, String name) {}

  record VerificationRequestView(
      long id,
      String status,
      String statusLabel,
      String note,
      String submittedAt,
      String reviewNote,
      String reviewedAt,
      boolean canApply) {}

  record Options(
      boolean verified,
      VerificationRequestView verificationRequest,
      List<PetOption> pets,
      List<Option> kinds,
      List<Option> items,
      List<Option> fees,
      String phone,
      String today) {}

  record Summary(
      long id,
      String kind,
      String state,
      String status,
      OffsetDateTime start,
      OffsetDateTime end,
      int duration,
      java.math.BigDecimal fee,
      String feeBasis,
      String services) {}

  record Page(List<Summary> entries, int page, int lastPage) {}

  record Publish(UUID requestId, PetCare.PublishForm form) {}

  record Published(long id, boolean canView) {}

  record MessageInput(UUID requestId, String note) {}

  record Note(String note) {}

  record Cancel(String note, boolean confirmed) {}

  record Decision(PetRescheduling.Decision decision, String note) {}

  record Step(String owner, String next) {}

  record Message(String name, String note, OffsetDateTime at) {}

  record Application(
      long id,
      String name,
      OffsetDateTime start,
      OffsetDateTime end,
      String note,
      String experience,
      String meeting,
      OffsetDateTime meetingStart,
      String meetingNote,
      boolean ownerMet,
      boolean carerMet,
      boolean selected,
      boolean declined,
      List<Message> messages,
      String selectionBlock,
      boolean canMessage,
      boolean canSelect,
      boolean canDecline) {}

  record Agreement(
      int version,
      OffsetDateTime start,
      OffsetDateTime end,
      String card,
      String checklist,
      java.math.BigDecimal fee,
      String feeBasis,
      boolean historicalConfirmation) {}

  record Check(String label, OffsetDateTime doneAt) {}

  record Key(String label, String side, String name, OffsetDateTime at) {}

  record Change(
      long id,
      String status,
      String proposer,
      String reason,
      OffsetDateTime oldStart,
      OffsetDateTime oldEnd,
      OffsetDateTime start,
      OffsetDateTime end,
      String responder,
      String note,
      boolean canDecide,
      boolean canWithdraw) {}

  record Detail(
      Summary task,
      String petName,
      String petNotes,
      PetCare.AccessInfo access,
      String phase,
      String explanation,
      Step next,
      List<Step> pending,
      List<Application> applications,
      Agreement agreement,
      List<Check> checklist,
      String receipt,
      boolean hasPhoto,
      List<Key> keys,
      PetCare.KeyProgress keyProgress,
      List<Message> history,
      boolean canVerify,
      boolean canTerminate,
      boolean recurring,
      boolean canPropose,
      List<Change> changes) {}

  @GetMapping("/options")
  Options options(@ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    boolean verified = dossier.verifiedResident(actor);
    var latest = dossier.latestResidentVerificationRequest(actor);
    var reqView =
        latest == null
            ? new VerificationRequestView(
                0L,
                verified ? "APPROVED" : "NONE",
                verified ? "已核验" : "未申请",
                "",
                "",
                "",
                "",
                !verified)
            : new VerificationRequestView(
                latest.id(),
                latest.status(),
                switch (latest.status()) {
                  case "PENDING" -> "审核中";
                  case "APPROVED" -> "已通过";
                  case "REJECTED" -> "已驳回";
                  default -> latest.status();
                },
                latest.note(),
                formatTime(local(latest.submittedAt())),
                latest.reviewNote(),
                formatTime(local(latest.reviewedAt())),
                !verified && !"PENDING".equals(latest.status()));
    return new Options(
        verified,
        reqView,
        pets.pets(actor).stream().map(pet -> new PetOption(pet.id(), pet.name())).toList(),
        Stream.of(PetTypes.Kind.values()).map(kind -> new Option(kind.name(), kind.label)).toList(),
        Stream.of(PetTypes.Item.values()).map(item -> new Option(item.name(), item.label)).toList(),
        Stream.of(PetTypes.FeeBasis.values())
            .map(fee -> new Option(fee.name(), fee.label))
            .toList(),
        profiles.profile(actor).phone(),
        java.time.LocalDate.now(zone).toString());
  }

  @PostMapping("/verification-request")
  Options applyVerification(
      @RequestBody(required = false) Note input, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    dossier.applyResidentVerification(
        input == null || input.note() == null ? "" : input.note(), actor);
    return options(actor);
  }

  private static String formatTime(OffsetDateTime time) {
    return time == null
        ? ""
        : time.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
  }

  @GetMapping
  Page list(
      @RequestParam(defaultValue = "1") int page, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    var result =
        pets.list(
            new BusinessList.Request(null, null, null, null, BusinessList.Sort.NEWEST, page, 20),
            actor,
            null);
    return new Page(
        result.entries().stream().map(this::summary).toList(), result.page(), result.lastPage());
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  @Transactional
  Published publish(@RequestBody Publish input, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    var form = input.form();
    if (form == null || form.items() != null && form.items().stream().anyMatch(Objects::isNull)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请核对照护需求及清单。");
    }
    long id = once(input.requestId(), "publish", form, actor, () -> pets.publish(form, actor));
    return new Published(id, pets.residentCanView(id, actor));
  }

  @GetMapping("/{id}")
  @Transactional(readOnly = true)
  Detail detail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    var detail = pets.detail(id, actor);
    var state = detail.task().state();
    var panel = rescheduling.panel(detail, actor);
    var changeOfCarer = replacements.visible(detail, actor);
    var replacementBlocks = new HashMap<Long, String>();
    if (detail.canManage()) {
      for (var change : changeOfCarer) {
        if (change.proposal().pending()) {
          String block = replacements.confirmationBlock(detail, change, actor);
          if (block != null) replacementBlocks.put(change.proposal().id(), block);
        }
      }
    }
    var progress =
        PetProgress.detail(
            detail,
            pets.progressFacts(id, actor),
            actor,
            panel,
            changeOfCarer,
            refusals.history(detail, actor),
            replacementBlocks);
    boolean canMessage = detail.canManage() && !state.closed();
    var applications =
        detail.entries().stream()
            .map(
                entry ->
                    application(
                        entry,
                        detail.selectedId(),
                        canMessage,
                        detail.canManage() && state == PetTypes.State.OPEN))
            .toList();
    var changes =
        panel.history().stream()
            .map(
                change ->
                    new Change(
                        change.id(),
                        change.decision() == null
                            ? (change.proposerRole() == Role.CARER ? "等待雇主处理" : "等待照护者处理")
                            : change.decision().label,
                        change.proposer(),
                        change.reason(),
                        local(change.oldStart()),
                        local(change.oldEnd()),
                        local(change.startsAt()),
                        local(change.endsAt()),
                        change.responder(),
                        change.decisionNote(),
                        change.decision() == null && panel.canDecide(),
                        change.decision() == null && panel.canWithdraw()))
            .toList();
    return new Detail(
        summary(detail.task()),
        detail.petName(),
        detail.petNotes(),
        detail.access(),
        progress.state(),
        progress.explanation(),
        progress.step() == null ? null : new Step(progress.step().owner(), progress.step().next()),
        progress.parallel().stream().map(step -> new Step(step.owner(), step.next())).toList(),
        applications,
        agreement(detail.agreement(), detail.carerConfirmed()),
        detail.checklist().stream()
            .map(entry -> new Check(entry.item().label, local(entry.doneAt())))
            .toList(),
        detail.receipt(),
        detail.hasPhoto(),
        detail.keys().stream()
            .map(key -> new Key(key.step().label, key.side(), key.name(), local(key.occurredAt())))
            .toList(),
        detail.keyProgress(),
        detail.history().stream()
            .map(event -> new Message(event.actorName(), event.note(), local(event.occurredAt())))
            .toList(),
        detail.canManage() && state == PetTypes.State.LEFT && !detail.keyProgress().pending(),
        detail.canTerminate(),
        detail.recurring(),
        panel.canPropose(),
        changes);
  }

  @PostMapping("/{id}/applications/{candidate}/message")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Transactional
  void message(
      @PathVariable long id,
      @PathVariable long candidate,
      @RequestBody MessageInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    once(
        input.requestId(),
        "message:" + id + ":" + candidate,
        input.note(),
        actor,
        () -> {
          pets.message(id, candidate, input.note(), actor);
          return id;
        });
  }

  @PostMapping("/{id}/applications/{candidate}/select")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void select(
      @PathVariable long id,
      @PathVariable long candidate,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    pets.select(id, candidate, actor);
  }

  @PostMapping("/{id}/applications/{candidate}/decline")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void decline(
      @PathVariable long id,
      @PathVariable long candidate,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    pets.decline(id, candidate, actor);
  }

  @PostMapping("/{id}/verify")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void verify(
      @PathVariable long id, @RequestBody Note input, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    pets.verify(id, input.note(), actor);
  }

  @PostMapping("/{id}/cancel")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void cancel(
      @PathVariable long id,
      @RequestBody Cancel input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (!input.confirmed()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请核对取消原因并确认。");
    }
    pets.terminate(id, input.note(), actor);
  }

  @PostMapping("/{id}/reschedule")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void propose(
      @PathVariable long id,
      @RequestBody PetRescheduling.Form input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    rescheduling.propose(id, input, actor);
  }

  @PostMapping("/{id}/reschedule/{change}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void decide(
      @PathVariable long id,
      @PathVariable long change,
      @RequestBody Decision input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    rescheduling.decide(id, change, input.decision(), input.note(), actor);
  }

  @PostMapping("/{id}/keys/{step}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void keys(
      @PathVariable long id,
      @PathVariable PetTypes.KeyStep step,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    pets.key(id, step, actor);
  }

  @GetMapping("/{id}/photo")
  ResponseEntity<Resource> photo(
      @PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    var photo = pets.photo(id, actor);
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .contentType(MediaType.parseMediaType(photo.mediaType()))
        .body(photo.resource());
  }

  private Summary summary(PetCare.Summary row) {
    return new Summary(
        row.id(),
        row.petType().label,
        row.state().name(),
        row.state().label,
        local(row.windowStart()),
        local(row.windowEnd()),
        row.durationMinutes(),
        row.fee(),
        row.feeBasis().label,
        row.services());
  }

  private Application application(
      PetCare.Entry entry, Long selected, boolean canMessage, boolean canSelect) {
    var row = entry.application();
    boolean declined = row.declinedAt() != null;
    boolean isSelected = Objects.equals(selected, row.id());
    return new Application(
        row.id(),
        row.displayName(),
        local(row.startsAt()),
        local(row.endsAt()),
        row.note(),
        row.experience(),
        row.meetingKind() == null ? null : row.meetingKind().label,
        local(row.meetingStart()),
        row.meetingNote(),
        row.ownerMet(),
        row.carerMet(),
        isSelected,
        declined,
        entry.messages().stream()
            .map(m -> new Message(m.name(), m.note(), local(m.sentAt())))
            .toList(),
        entry.selectionBlock(),
        canMessage,
        canSelect && !declined && entry.selectionBlock() == null,
        canSelect && !declined && !isSelected);
  }

  private Agreement agreement(PetCare.Agreement row, boolean historical) {
    if (row == null) return null;
    return new Agreement(
        row.version(),
        local(row.startsAt()),
        local(row.endsAt()),
        row.careSnapshot(),
        row.checklistSnapshot(),
        row.fee(),
        row.feeBasis().label,
        historical);
  }

  private OffsetDateTime local(OffsetDateTime value) {
    return value == null ? null : value.atZoneSameInstant(zone).toOffsetDateTime();
  }

  private long once(UUID token, String action, Object body, Actor actor, LongSupplier write) {
    if (token == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少请求标识，请返回后重试。");
    }
    byte[] fingerprint;
    try {
      fingerprint = MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(body));
    } catch (NoSuchAlgorithmException | JsonProcessingException problem) {
      throw new IllegalStateException(problem);
    }
    int claimed =
        operation(
                """
        INSERT INTO mobile_pet_submission(community_id,account_id,request_id,action,fingerprint)
        VALUES (:community,:account,:request,:action,:fingerprint) ON CONFLICT DO NOTHING
        """,
                token,
                actor)
            .param("action", action)
            .param("fingerprint", fingerprint)
            .update();
    if (claimed == 0) {
      return operation(
              """
          SELECT task_id FROM mobile_pet_submission WHERE community_id=:community AND account_id=:account
            AND request_id=:request AND action=:action AND fingerprint=:fingerprint
          """,
              token,
              actor)
          .param("action", action)
          .param("fingerprint", fingerprint)
          .query(Long.class)
          .optional()
          .orElseThrow(() -> PetCare.conflict("此请求标识已用于其他照护操作，请刷新后再试。"));
    }
    long id = write.getAsLong();
    operation(
            """
        UPDATE mobile_pet_submission SET task_id=:task WHERE community_id=:community AND account_id=:account
          AND request_id=:request
        """,
            token,
            actor)
        .param("task", id)
        .update();
    return id;
  }

  private JdbcClient.StatementSpec operation(String sql, UUID token, Actor actor) {
    return jdbc.sql(sql)
        .param("community", actor.communityId())
        .param("account", actor.accountId())
        .param("request", token);
  }
}
