package com.community.portal.pet;

import com.community.portal.calendar.CalendarEntry;
import com.community.portal.calendar.CalendarMonth;
import com.community.portal.calendar.CalendarSource;
import com.community.portal.household.FamilyPermission.Action;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.pet.PetTypes.FeeBasis;
import com.community.portal.pet.PetTypes.Item;
import com.community.portal.pet.PetTypes.KeyStep;
import com.community.portal.pet.PetTypes.Kind;
import com.community.portal.pet.PetTypes.Meeting;
import com.community.portal.pet.PetTypes.State;
import com.community.portal.web.BusinessList;
import com.community.portal.web.FormText;
import com.community.portal.web.ImageStorage;
import java.math.BigDecimal;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.core.io.Resource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PetCare implements CalendarSource {
  private static final String PETS =
      """
      SELECT i.id, i.household_id, i.name, i.notes FROM household_item i
      JOIN household h ON h.id = i.household_id
      WHERE i.kind = 'PET' AND h.community_id = :community AND h.archived_at IS NULL
        AND (h.owner_account_id = :actor OR EXISTS (
        SELECT 1 FROM family_grant g WHERE g.household_id = h.id AND g.item_id = i.id
          AND g.grantee_account_id = :actor AND g.area = 'PET_CARE' AND g.action = :action
          AND g.revoked_at IS NULL
      ))
      """;
  private static final String TASKS =
      """
      SELECT t.id, c.name AS community_name, t.pet_type, t.window_start, t.window_end,
        t.duration_minutes, t.fee, t.fee_basis, t.state,
        (SELECT string_agg(CASE i.item WHEN 'FEED' THEN '添粮' WHEN 'WATER' THEN '换水' ELSE '清洁' END,
          '、' ORDER BY i.item) FROM pet_task_item i WHERE i.task_id = t.id) AS services
      FROM pet_task t JOIN community c ON c.id = t.community_id
      WHERE t.community_id = :community
      """;
  private static final String RESIDENT_SCOPE =
      """
      EXISTS (
        SELECT 1 FROM household h
        JOIN household_item i ON i.household_id = h.id AND i.id = t.pet_id AND i.kind = 'PET'
        WHERE h.id = t.household_id AND h.community_id = t.community_id
          AND (h.owner_account_id = :account OR EXISTS (
            SELECT 1 FROM family_grant g WHERE g.household_id = h.id AND g.item_id = t.pet_id
              AND g.area = 'PET_CARE' AND g.grantee_account_id = :account AND g.revoked_at IS NULL
              AND (g.action IN ('VIEW_RECORD', 'CONFIRM') OR
                (g.action = 'CREATE_SERVICE' AND t.publisher_id = :account))
          ))
      )
      """;
  /** 取消预约须在约定到访时间前若干小时完成。 */
  private static final long CANCEL_CUTOFF_HOURS = 2;

  private static final String APPLICATIONS =
      """
      SELECT p.id, p.carer_id, a.display_name, p.starts_at, p.ends_at, p.note, q.experience,
        p.meeting_kind, p.meeting_start, p.meeting_end, p.meeting_note, p.trial_allowed, p.owner_met, p.carer_met,
        p.owner_declined_at AS declined_at,        (SELECT min(e.occurred_at) FROM pet_event e
         WHERE e.task_id=p.task_id AND e.actor_id=p.carer_id AND e.note='提交照护申请。') AS applied_at
      FROM pet_application p JOIN portal_account a ON a.id = p.carer_id
      JOIN pet_task t ON t.id = p.task_id
      JOIN pet_qualification q ON q.account_id = p.carer_id AND q.community_id = t.community_id
        AND q.pet_type = t.pet_type WHERE p.task_id = :id
      """;

  public record Pet(long id, long householdId, String name, String notes) {}

  public record PublishForm(
      long petId,
      Kind petType,
      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
      @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) LocalTime start,
      @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) LocalTime end,
      int durationMinutes,
      List<Item> items,
      BigDecimal fee,
      FeeBasis feeBasis,
      String careCard,
      String address,
      String contact,
      String handover) {}

  public record Summary(
      long id,
      String communityName,
      Kind petType,
      OffsetDateTime windowStart,
      OffsetDateTime windowEnd,
      int durationMinutes,
      BigDecimal fee,
      FeeBasis feeBasis,
      State state,
      String services) {}

  public record CarerTaskStatus(boolean applied, boolean selected, boolean otherSelected) {}

  private record CarerTaskRow(long id, State state, Long selectedId, Long applicationId) {}

  record Task(
      long id,
      long petId,
      long publisherId,
      String petName,
      Kind petType,
      String petNotes,
      String careCard,
      OffsetDateTime windowStart,
      OffsetDateTime windowEnd,
      int durationMinutes,
      BigDecimal fee,
      FeeBasis feeBasis,
      String privateAddress,
      String privateContact,
      String privateHandover,
      State state,
      Long selectedId,
      OffsetDateTime ownerConfirmedAt,
      OffsetDateTime carerConfirmedAt,
      String receiptNote,
      UUID photoKey,
      String photoType) {}

  public record Application(
      long id,
      long carerId,
      String displayName,
      OffsetDateTime startsAt,
      OffsetDateTime endsAt,
      String note,
      String experience,
      Meeting meetingKind,
      OffsetDateTime meetingStart,
      OffsetDateTime meetingEnd,
      String meetingNote,
      boolean trialAllowed,
      boolean ownerMet,
      boolean carerMet,
      OffsetDateTime declinedAt,
      OffsetDateTime appliedAt) {}

  public record Entry(Application application, List<Message> messages, String selectionBlock) {}

  public record Message(String name, String note, OffsetDateTime sentAt) {}

  public record Event(String actorName, String note, OffsetDateTime occurredAt) {}

  public record Checklist(Item item, OffsetDateTime doneAt) {}

  public record Agreement(
      int version,
      OffsetDateTime startsAt,
      OffsetDateTime endsAt,
      String careSnapshot,
      String checklistSnapshot,
      BigDecimal fee,
      FeeBasis feeBasis) {}

  public record KeyRecord(
      int handoverRound, KeyStep step, String side, String name, OffsetDateTime occurredAt) {}

  public record AccessInfo(String address, String contact, String handover, String title) {}

  public record KeyProgress(
      boolean pending, boolean receivedBoth, boolean canReceive, boolean canReturn) {}

  record ProgressFacts(
      State state, boolean hasApplications, boolean keysPending, OffsetDateTime changedAt) {}

  public record Detail(
      Summary task,
      String petName,
      String petNotes,
      List<Entry> entries,
      boolean canManage,
      boolean canApply,
      boolean selectedCarer,
      Long selectedId,
      boolean ownerConfirmed,
      boolean carerConfirmed,
      AccessInfo access,
      Agreement agreement,
      List<Checklist> checklist,
      List<KeyRecord> keys,
      List<Event> history,
      String receipt,
      boolean hasPhoto,
      boolean recurring,
      boolean canTerminate,
      KeyProgress keyProgress,
      PetDossier.Qualification qualification,
      String selectedCarerName,
      Review review) {}

  public record Review(int rating, String note, OffsetDateTime writtenAt) {}

  public record Attachment(Resource resource, String mediaType) {}

  private final JdbcClient jdbc;
  private final PetDossier dossier;
  private final ImageStorage images;
  private final ZoneId zone;

  PetCare(JdbcClient jdbc, PetDossier dossier, ImageStorage images, ZoneId zone) {
    this.jdbc = jdbc;
    this.dossier = dossier;
    this.images = images;
    this.zone = zone;
  }

  List<Pet> pets(Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return petAccess(PETS + " ORDER BY i.id", Action.CREATE_SERVICE, actor).query(Pet.class).list();
  }

  private JdbcClient.StatementSpec petAccess(String sql, Action action, Actor actor) {
    return jdbc.sql(sql)
        .param("community", actor.communityId())
        .param("actor", actor.accountId())
        .param("action", action.name());
  }

  boolean allowed(Task task, Action action, Actor actor) {
    return actor.role() == Role.RESIDENT
        && petAccess(PETS + " AND i.id = :pet", action, actor)
            .param("pet", task.petId())
            .query(Pet.class)
            .optional()
            .isPresent();
  }

  @Transactional(readOnly = true)
  public java.util.Map<Long, CarerTaskStatus> carerStatuses(List<Long> taskIds, Actor actor) {
    if (actor.role() != Role.CARER || taskIds == null || taskIds.isEmpty()) {
      return java.util.Map.of();
    }
    var rows =
        jdbc.sql(
                """
                SELECT t.id, t.state, t.selected_id, p.id AS application_id
                FROM pet_task t
                LEFT JOIN pet_application p ON p.task_id = t.id AND p.carer_id = :actor
                WHERE t.community_id = :community AND t.id IN (:ids)
                """)
            .param("community", actor.communityId())
            .param("actor", actor.accountId())
            .param("ids", taskIds)
            .query(CarerTaskRow.class)
            .list();
    var map = new java.util.HashMap<Long, CarerTaskStatus>(rows.size());
    for (var row : rows) {
      boolean applied = row.applicationId() != null;
      boolean selected = applied && Objects.equals(row.selectedId(), row.applicationId());
      boolean otherSelected =
          applied && !selected && row.state() != State.OPEN && row.state() != State.TERMINATED;
      map.put(row.id(), new CarerTaskStatus(applied, selected, otherSelected));
    }
    return map;
  }

  public boolean residentCanView(long taskId, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return jdbc.sql(
            "SELECT 1 FROM pet_task t WHERE t.id = :id AND t.community_id = :community AND "
                + RESIDENT_SCOPE)
        .param("id", taskId)
        .param("community", actor.communityId())
        .param("account", actor.accountId())
        .query(Integer.class)
        .optional()
        .isPresent();
  }

  private boolean ownerRead(Task task, Actor actor) {
    return residentCanView(task.id(), actor);
  }

  void ownerAction(Task task, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (!allowed(task, Action.CONFIRM, actor)) {
      throw new AccessDeniedException("当前账号没有该宠物的确认权限。");
    }
  }

  @Transactional(
      readOnly = true,
      isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  public BusinessList.Page<Summary> list(BusinessList.Request request, Actor actor, String work) {
    String scope;
    if (actor.role() == Role.CARER) {
      scope =
          """
          AND (t.state = 'OPEN' OR EXISTS (
            SELECT 1 FROM pet_application p WHERE p.task_id = t.id AND p.carer_id = :account))
          """;
    } else {
      actor.requireRole(Role.RESIDENT);
      scope = " AND " + RESIDENT_SCOPE;
    }
    if (work != null && actor.role() == Role.CARER) {
      scope +=
          switch (work) {
            case "visits" ->
                """
          AND t.state IN ('CONFIRMED','ARRIVED') AND EXISTS
            (SELECT 1 FROM pet_application p WHERE p.id=t.selected_id AND p.carer_id=:account)
          """;
            case "applications" ->
                """
          AND t.state='OPEN' AND EXISTS
            (SELECT 1 FROM pet_application p WHERE p.task_id=t.id AND p.carer_id=:account)
          """;
            case "reschedule" ->
                """
          AND t.state='CONFIRMED' AND EXISTS (
            SELECT 1 FROM pet_agreement a JOIN pet_reschedule q ON q.task_id=a.task_id
            WHERE a.task_id=t.id AND a.carer_id=:account AND a.starts_at>CURRENT_TIMESTAMP
              AND q.decision IS NULL AND q.proposer_role='RESIDENT')
          """;
            default -> throw bad("请选择有效的照护待办。");
          };
    }
    boolean residentWork = work != null && actor.role() == Role.RESIDENT;
    if (residentWork) {
      scope += " AND EXISTS (" + PETS + " AND i.id = t.pet_id)";
      scope +=
          switch (work) {
            case "changes" ->
                """
          AND t.state='CONFIRMED' AND EXISTS (
            SELECT 1 FROM pet_agreement a JOIN pet_reschedule q ON q.task_id=a.task_id
            WHERE a.task_id=t.id AND a.starts_at>CURRENT_TIMESTAMP
              AND q.decision IS NULL AND q.proposer_role='CARER')
          AND NOT EXISTS (SELECT 1 FROM recurring_occurrence o WHERE o.pet_task_id=t.id)
          """;
            case "review" ->
                """
          AND t.state='OPEN' AND EXISTS (SELECT 1 FROM pet_application p WHERE p.task_id=t.id)
          """;
            case "evaluate" ->
                """
          AND t.state='VERIFIED' AND NOT EXISTS (SELECT 1 FROM pet_review r WHERE r.task_id=t.id)
          """;
            case "verify" ->
                """
          AND t.state='LEFT' AND NOT EXISTS (
            SELECT 1 FROM pet_key_event k WHERE k.task_id=t.id
              AND k.handover_round=1+(SELECT count(*) FROM pet_replacement x
                                    WHERE x.task_id=t.id AND x.effective_at IS NOT NULL)
            HAVING count(*) > 0 AND count(*) FILTER (WHERE k.step='RETURN') <> 2)
          """;
            default -> throw bad("请选择有效的照护待办。");
          };
    }
    return BusinessList.read(
        sql -> {
          var query =
              jdbc.sql(sql)
                  .param("community", actor.communityId())
                  .param("account", actor.accountId())
                  .param("browseZone", zone.getId());
          if (residentWork)
            query
                .param("actor", actor.accountId())
                .param(
                    "action", ("changes".equals(work) ? Action.RESCHEDULE : Action.CONFIRM).name());
          return query;
        },
        TASKS + scope,
        null,
        new BusinessList.Fields(
            "concat(id,' ',community_name,' ',services)",
            "timezone(:browseZone,window_start)::date",
            "可到访日期",
            "state",
            java.util.Arrays.stream(State.values())
                .map(s -> new BusinessList.Option(s.name(), s.label))
                .toList(),
            "state NOT IN ('VERIFIED','TERMINATED')",
            "id DESC",
            "搜索任务编号、社区或照护服务"),
        request,
        Summary.class);
  }

  private record CalendarVisit(
      long id,
      long petId,
      String petName,
      State state,
      OffsetDateTime startsAt,
      OffsetDateTime endsAt) {
    CalendarEntry entry(ZoneId zone) {
      String next =
          switch (state) {
            case CONFIRMED -> "等待照护者到访";
            case LEFT -> "查看照护回执";
            default -> "";
          };
      return new CalendarEntry(
          CalendarEntry.Category.PET,
          id,
          "宠物到访照护",
          new CalendarEntry.Subject("pet-" + petId, petName),
          state.label,
          com.community.portal.web.PortalView.classify("pet", state.name()),
          next,
          startsAt.atZoneSameInstant(zone).toLocalDateTime(),
          endsAt.atZoneSameInstant(zone).toLocalDateTime());
    }
  }

  @Override
  public List<CalendarEntry> calendarEntries(CalendarMonth month, Actor resident) {
    resident.requireRole(Role.RESIDENT);
    return jdbc
        .sql(
            """
            SELECT t.id, t.pet_id, i.name AS pet_name, t.state, a.starts_at, a.ends_at
            FROM pet_task t JOIN pet_agreement a ON a.task_id = t.id AND a.application_id = t.selected_id
            JOIN household_item i ON i.id = t.pet_id
            WHERE t.community_id = :community
              AND t.state IN ('CONFIRMED', 'ARRIVED', 'LEFT', 'VERIFIED')
              AND a.starts_at < :end AND a.ends_at > :start AND
            """
                + RESIDENT_SCOPE)
        .param("community", resident.communityId())
        .param("account", resident.accountId())
        .param("start", month.startsAt())
        .param("end", month.endsAt())
        .query(CalendarVisit.class)
        .list()
        .stream()
        .map(row -> row.entry(month.zone()))
        .toList();
  }

  @Transactional
  public long publish(PublishForm form, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (!dossier.verifiedResident(actor)) {
      throw new AccessDeniedException("请先由社区核验住户资料。");
    }
    Pet pet =
        petAccess(PETS + " AND i.id = :pet FOR SHARE OF h", Action.CREATE_SERVICE, actor)
            .param("pet", form.petId())
            .query(Pet.class)
            .optional()
            .orElseThrow(() -> new AccessDeniedException("无权为该宠物发布照护需求。"));
    validatePlan(form);
    if (form.date() == null
        || !zoned(form.date().atTime(form.start())).isAfter(OffsetDateTime.now(zone))) {
      throw bad("请选择未来的照护日期和时段。");
    }
    OffsetDateTime start = zoned(form.date().atTime(form.start()));
    OffsetDateTime end = zoned(form.date().atTime(form.end()));
    long id =
        jdbc.sql(
                """
        INSERT INTO pet_task (community_id, household_id, pet_id, publisher_id, pet_name, pet_type,
          pet_notes, care_card, window_start, window_end, duration_minutes, fee, fee_basis,
          private_address, private_contact, private_handover)
        VALUES (:community, :family, :pet, :publisher, :name, :kind, :notes, :card, :start, :end,
          :duration, :fee, :basis, :address, :contact, :handover) RETURNING id
        """)
            .param("community", actor.communityId())
            .param("family", pet.householdId())
            .param("pet", pet.id())
            .param("publisher", actor.accountId())
            .param("name", pet.name())
            .param("kind", form.petType().name())
            .param("notes", pet.notes())
            .param("card", form.careCard().strip())
            .param("start", start)
            .param("end", end)
            .param("duration", form.durationMinutes())
            .param("fee", form.fee())
            .param("basis", form.feeBasis().name())
            .param("address", form.address().strip())
            .param("contact", form.contact().strip())
            .param("handover", form.handover().strip())
            .query(Long.class)
            .single();
    for (Item item : form.items().stream().distinct().toList()) {
      jdbc.sql("INSERT INTO pet_task_item (task_id, item) VALUES (:id, :item)")
          .param("id", id)
          .param("item", item.name())
          .update();
    }
    event(id, actor, "发布单次宠物照护需求。");
    return id;
  }

  public void validatePlan(PublishForm form) {
    if (form.start() == null
        || form.end() == null
        || form.petType() == null
        || form.feeBasis() == null
        || form.items() == null
        || form.items().isEmpty()) {
      throw bad("请选择宠物类型、服务时段、照护清单和计费方式。");
    }
    if (form.durationMinutes() < 15
        || form.durationMinutes() > 180
        || java.time.Duration.between(form.start(), form.end()).toMinutes()
            < form.durationMinutes()) {
      throw bad("请选择未来时段，预计 15 至 180 分钟且在时段内完成。");
    }
    if (form.fee() == null
        || form.fee().signum() < 0
        || form.fee().stripTrailingZeros().scale() > 2
        || form.fee().compareTo(new BigDecimal("99999999.99")) > 0) {
      throw bad("请输入有效的报酬，最多两位小数。");
    }
    FormText.required(form.careCard(), "照护卡", 1200);
    FormText.required(form.address(), "照护地址", 250);
    FormText.required(form.contact(), "联系方式", 100);
    FormText.required(form.handover(), "交接说明", 500);
  }

  @Transactional(readOnly = true)
  public Detail detail(long id, Actor actor) {
    Task task = task(id, actor, false);
    boolean resident = actor.role() == Role.RESIDENT;
    List<Application> visible = visibleApplications(task, actor);
    Application own = resident || visible.isEmpty() ? null : visible.getFirst();
    boolean selected = own != null && Objects.equals(task.selectedId(), own.id());
    boolean participant = resident || selected;
    boolean managing = resident && allowed(task, Action.CONFIRM, actor);
    boolean recurring = resident && recurring(id);
    var qualification =
        resident
            ? null
            : dossier.qualification(actor.accountId(), actor.communityId(), task.petType());
    boolean qualified = qualification != null && qualification.approvedFor(task.petType());
    var summary =
        jdbc.sql(TASKS + " AND t.id = :id")
            .param("community", actor.communityId())
            .param("id", id)
            .query(Summary.class)
            .single();
    return new Detail(
        summary,
        participant ? task.petName() : null,
        participant ? task.petNotes() : null,
        visible.stream()
            .map(
                application ->
                    new Entry(
                        application,
                        messages(application.id()),
                        managing && task.state() == State.OPEN
                            ? appointmentBlock(
                                task,
                                application.carerId(),
                                application.startsAt(),
                                application.endsAt(),
                                actor)
                            : null))
            .toList(),
        managing,
        !resident
            && task.state() == State.OPEN
            && own == null
            && qualified
            && task.windowEnd()
                .minusMinutes(task.durationMinutes())
                .isAfter(OffsetDateTime.now(zone)),
        selected,
        participant ? task.selectedId() : null,
        participant && task.ownerConfirmedAt() != null,
        participant && task.carerConfirmedAt() != null,
        accessInfo(task, managing, selected, qualified),
        participant ? agreement(id) : null,
        participant ? checklist(id) : List.of(),
        participant ? keys(id) : List.of(),
        participant ? history(id) : List.of(),
        participant ? task.receiptNote() : null,
        participant && task.photoKey() != null,
        recurring,
        !recurring
            && !task.state().closed()
            && allowed(task, Action.CANCEL, actor)
            && cancellableByDeadline(id),
        keyProgress(task, actor, managing || selected),
        qualification,
        participant ? selectedCarerName(task) : null,
        participant ? review(id) : null);
  }

  ProgressFacts progressFacts(long id, Actor actor) {
    var fact =
        jdbc.sql(
                """
        SELECT t.state, EXISTS (SELECT 1 FROM pet_application a WHERE a.task_id=t.id) AS has_applications,
          false AS keys_pending,
          GREATEST(t.created_at, (SELECT max(e.occurred_at) FROM pet_event e WHERE e.task_id=t.id)) AS changed_at
        FROM pet_task t WHERE t.id=:task AND t.community_id=:community
        """)
            .param("task", id)
            .param("community", actor.communityId())
            .query(ProgressFacts.class)
            .optional()
            .orElseThrow(this::missing);
    if (fact.state() != State.LEFT) return fact;
    var records = currentKeys(id);
    boolean pending =
        !records.isEmpty() && records.stream().filter(k -> k.step() == KeyStep.RETURN).count() != 2;
    return new ProgressFacts(fact.state(), fact.hasApplications(), pending, fact.changedAt());
  }

  private KeyProgress keyProgress(Task task, Actor actor, boolean participant) {
    if (!participant || !task.state().liveVisit())
      return new KeyProgress(false, false, false, false);
    var records = currentKeys(task.id());
    var side = actor.role() == Role.RESIDENT ? "OWNER" : "CARER";
    boolean receivedBoth = records.stream().filter(k -> k.step() == KeyStep.RECEIVE).count() == 2;
    boolean pending =
        !records.isEmpty() && records.stream().filter(k -> k.step() == KeyStep.RETURN).count() != 2;
    return new KeyProgress(
        pending,
        receivedBoth,
        task.state() != State.LEFT
            && records.stream()
                .noneMatch(k -> k.step() == KeyStep.RECEIVE && side.equals(k.side())),
        receivedBoth
            && records.stream()
                .noneMatch(k -> k.step() == KeyStep.RETURN && side.equals(k.side())));
  }

  private String selectedCarerName(Task task) {
    if (task.selectedId() == null) return null;
    return jdbc.sql(
            """
        SELECT a.display_name FROM pet_application p JOIN portal_account a ON a.id = p.carer_id
        WHERE p.id = :app
        """)
        .param("app", task.selectedId())
        .query(String.class)
        .optional()
        .orElse(null);
  }

  private Review review(long id) {
    return jdbc.sql(
            """
        SELECT rating, note, written_at FROM pet_review WHERE task_id = :id ORDER BY id LIMIT 1
        """)
        .param("id", id)
        .query(Review.class)
        .optional()
        .orElse(null);
  }

  @Transactional(readOnly = true)
  public String applicationWarning(long id, LocalTime startTime, Actor actor) {
    actor.requireRole(Role.CARER);
    var task = task(id, actor, false);
    visibleApplications(task, actor);
    requireState(task, State.OPEN);
    var start = applicationStart(task, startTime);
    return appointmentBlock(
        task, actor.accountId(), start, start.plusMinutes(task.durationMinutes()), actor);
  }

  private OffsetDateTime applicationStart(Task task, LocalTime requested) {
    if (requested == null) throw bad("请选择可到访时间。");
    var start = zoned(task.windowStart().atZoneSameInstant(zone).toLocalDate().atTime(requested));
    if (start.isBefore(task.windowStart())
        || start.plusMinutes(task.durationMinutes()).isAfter(task.windowEnd())
        || !start.isAfter(OffsetDateTime.now(zone))) {
      throw bad("申请时段必须在需求允许的到访范围内。");
    }
    return start;
  }

  @Transactional
  public void apply(long id, LocalTime startTime, String note, Actor actor) {
    actor.requireRole(Role.CARER);
    Task task = task(id, actor, true);
    requireState(task, State.OPEN);
    dossier.requireQualified(actor.accountId(), actor.communityId(), task.petType());
    OffsetDateTime start = applicationStart(task, startTime);
    OffsetDateTime end = start.plusMinutes(task.durationMinutes());
    if (jdbc.sql(
                """
        INSERT INTO pet_application (task_id, carer_id, starts_at, ends_at, note)
        VALUES (:id, :actor, :start, :end, :note) ON CONFLICT (task_id, carer_id) DO NOTHING
        """)
            .param("id", id)
            .param("actor", actor.accountId())
            .param("start", start)
            .param("end", end)
            .param("note", FormText.required(note, "申请说明", 500))
            .update()
        != 1) {
      throw conflict("你已经对此需求提交申请。");
    }
    event(id, actor, "提交照护申请。");
  }

  @Transactional
  public void message(long id, long candidate, String note, Actor actor) {
    Task task = task(id, actor, true);
    Application application = application(task, candidate);
    ownThread(task, application, actor);
    if (task.state().closed()) {
      throw conflict("照护已结束，沟通记录可继续查看。");
    }
    jdbc.sql(
            """
        INSERT INTO pet_message (application_id, account_id, note) VALUES (:app, :actor, :note)
        """)
        .param("app", candidate)
        .param("actor", actor.accountId())
        .param("note", FormText.required(note, "沟通内容", 600))
        .update();
  }

  @Transactional
  public void select(long id, long candidate, Actor actor) {
    Task task = task(id, actor, true);
    ownerAction(task, actor);
    requireState(task, State.OPEN);
    Application app = application(task, candidate);
    checkAppointment(task, app, actor);
    String items =
        String.join("、", checklist(id).stream().map(entry -> entry.item().label).toList());
    jdbc.sql(
            """
        INSERT INTO pet_agreement (task_id, application_id, carer_id, starts_at, ends_at,
          care_snapshot, checklist_snapshot, fee, fee_basis)
        VALUES (:id, :app, :carer, :start, :end, :card, :items, :fee, :basis)
        """)
        .param("id", id)
        .param("app", app.id())
        .param("carer", app.carerId())
        .param("start", app.startsAt())
        .param("end", app.endsAt())
        .param("card", task.careCard())
        .param("items", items)
        .param("fee", task.fee())
        .param("basis", task.feeBasis().name())
        .update();
    jdbc.sql(
            "UPDATE pet_task SET selected_id = :app, state = 'CONFIRMED', owner_confirmed_at = clock_timestamp() WHERE id = :id")
        .param("id", id)
        .param("app", candidate)
        .update();
    event(id, actor, "雇主同意申请，照护预约已确认。");
    declineOthers(task, app, actor);
  }

  /** 同意某条申请后，其余候选申请自动置为未同意，并向对应照护者发送站内提醒。 */
  private void declineOthers(Task task, Application chosen, Actor actor) {
    var others =
        jdbc.sql(
                """
            UPDATE pet_application SET owner_declined_at = clock_timestamp()
            WHERE task_id = :task AND id <> :chosen AND owner_declined_at IS NULL
            RETURNING id, carer_id
            """)
            .param("task", task.id())
            .param("chosen", chosen.id())
            .query((rs, rowNum) -> new long[] {rs.getLong("id"), rs.getLong("carer_id")})
            .list();
    for (long[] row : others) {
      notifyCarer(
          actor.communityId(),
          "pet:declined:" + row[0],
          "雇主已同意他人申请",
          "/staff/carer/pets/" + task.id() + "?tab=applications",
          row[1]);
    }
  }

  private void notifyCarer(long communityId, String key, String title, String url, long carer) {
    jdbc.sql("SELECT portal_notify(:community, :key, :title, :url, 'CARER', :carer)")
        .param("community", communityId)
        .param("key", key)
        .param("title", title)
        .param("url", url)
        .param("carer", carer)
        .query((rs, rowNum) -> 1)
        .list();
  }

  /** 居民主动拒绝某条照护申请，并向该照护者发送站内提醒。 */
  @Transactional
  public void decline(long id, long candidate, Actor actor) {
    Task task = task(id, actor, true);
    ownerAction(task, actor);
    requireState(task, State.OPEN);
    Application app = application(task, candidate);
    int updated =
        jdbc.sql(
                """
            UPDATE pet_application SET owner_declined_at = clock_timestamp()
            WHERE id = :app AND task_id = :task AND owner_declined_at IS NULL
            """)
            .param("app", app.id())
            .param("task", id)
            .update();
    if (updated != 1) {
      throw conflict("该申请已处理，无需重复拒绝。");
    }
    event(id, actor, "雇主未同意一条照护申请。");
    notifyCarer(
        actor.communityId(),
        "pet:declined:" + app.id(),
        "雇主未同意您的照护申请",
        "/staff/carer/pets/" + id + "?tab=applications",
        app.carerId());
  }

  void checkAppointment(Task task, Application app, Actor actor) {
    checkAppointment(task, app.carerId(), app.startsAt(), app.endsAt(), actor);
  }

  void checkAppointment(
      Task task, long carer, OffsetDateTime start, OffsetDateTime end, Actor actor) {
    checkAppointment(task, carer, start, end, actor, true);
  }

  String appointmentBlock(
      Task task, long carer, OffsetDateTime start, OffsetDateTime end, Actor actor) {
    try {
      checkAppointment(task, carer, start, end, actor, false);
      return null;
    } catch (AccessDeniedException denied) {
      return denied.getMessage();
    } catch (ResponseStatusException conflict) {
      return conflict.getReason();
    }
  }

  private void checkAppointment(
      Task task, long carer, OffsetDateTime start, OffsetDateTime end, Actor actor, boolean lock) {
    dossier.requireQualified(carer, actor.communityId(), task.petType());
    if (!start.isAfter(OffsetDateTime.now(zone))) {
      throw conflict("所选到访时段已开始，请重新安排需求。");
    }
    if (lock) {
      jdbc.sql("SELECT id FROM portal_account WHERE id = :carer FOR NO KEY UPDATE")
          .param("carer", carer)
          .query(Long.class)
          .single();
      jdbc.sql("SELECT id FROM household_item WHERE id = :pet FOR NO KEY UPDATE")
          .param("pet", task.petId())
          .query(Long.class)
          .single();
    }
    if (jdbc.sql(
            """
        SELECT EXISTS (SELECT 1 FROM pet_agreement a JOIN pet_task t ON t.id = a.task_id
          WHERE a.task_id <> :id AND t.state IN ('SELECTED','CONFIRMED','ARRIVED','LEFT')
            AND (a.carer_id = :carer OR t.pet_id = :pet)
            AND a.starts_at < :end AND a.ends_at > :start)
        """)
        .param("id", task.id())
        .param("carer", carer)
        .param("pet", task.petId())
        .param("end", end)
        .param("start", start)
        .query(Boolean.class)
        .single()) {
      throw conflict("宠物或照护者已有重叠的照护安排。");
    }
  }

  @Transactional
  public void arrive(long id, Actor actor) {
    Task task = task(id, actor, true);
    selected(task, actor);
    requireState(task, State.CONFIRMED);
    state(id, State.ARRIVED);
    event(id, actor, "照护者登记到达。");
  }

  @Transactional
  public void complete(long id, Item item, Actor actor) {
    Task task = task(id, actor, true);
    selected(task, actor);
    requireState(task, State.ARRIVED);
    if (jdbc.sql(
                """
        UPDATE pet_task_item SET done_at = CURRENT_TIMESTAMP
        WHERE task_id = :id AND item = :item AND done_at IS NULL
        """)
            .param("id", id)
            .param("item", item.name())
            .update()
        != 1) {
      throw conflict("清单事项不存在或已完成。");
    }
    event(id, actor, "完成" + item.label + "。");
  }

  @Transactional
  public void leave(
      long id, boolean doors, boolean petSafe, String note, MultipartFile photo, Actor actor) {
    Task task = task(id, actor, true);
    selected(task, actor);
    requireState(task, State.ARRIVED);
    if (!doors || !petSafe || checklist(id).stream().anyMatch(item -> item.doneAt() == null)) {
      throw conflict("请完成所有清单，并确认门窗、门锁及宠物安全。");
    }
    String receipt = FormText.optional(note, "回执备注", 1000);
    var saved = photo != null && !photo.isEmpty() ? images.save(photo) : null;
    if (receipt.isEmpty() && saved == null) {
      throw bad("请填写回执备注或上传照护照片。");
    }
    jdbc.sql(
            """
        UPDATE pet_task SET state = 'LEFT', receipt_note = :receipt, photo_key = :photo, photo_type = :type
        WHERE id = :id
        """)
        .param("id", id)
        .param("receipt", receipt)
        .param("photo", saved == null ? null : saved.key(), Types.OTHER)
        .param("type", saved == null ? null : saved.mediaType(), Types.VARCHAR)
        .update();
    event(id, actor, "离开检查通过，已提交照护回执。");
  }

  @Transactional
  public void key(long id, KeyStep step, Actor actor) {
    Task task = task(id, actor, true);
    boolean resident = actor.role() == Role.RESIDENT;
    if (resident) {
      ownerAction(task, actor);
    } else {
      selected(task, actor);
    }
    if (!task.state().liveVisit() || (step == KeyStep.RECEIVE && task.state() == State.LEFT)) {
      throw conflict("当前状态无法登记钥匙交接。");
    }
    if (step == KeyStep.RETURN
        && currentKeys(id).stream().filter(k -> k.step() == KeyStep.RECEIVE).count() != 2) {
      throw conflict("双方确认领取后方可登记归还。");
    }
    if (jdbc.sql(
                """
        INSERT INTO pet_key_event (task_id, handover_round, step, side, actor_id)
        VALUES (:id, :round, :step, :side, :actor) ON CONFLICT DO NOTHING
        """)
            .param("id", id)
            .param("round", handoverRound(id))
            .param("step", step.name())
            .param("side", resident ? "OWNER" : "CARER")
            .param("actor", actor.accountId())
            .update()
        != 1) {
      throw conflict("本方已登记此钥匙动作。");
    }
    event(id, actor, "确认实体钥匙" + step.label + "。");
  }

  @Transactional
  public void verify(long id, String note, Actor actor) {
    Task task = task(id, actor, true);
    ownerAction(task, actor);
    requireState(task, State.LEFT);
    List<KeyRecord> records = currentKeys(id);
    if (!records.isEmpty()
        && records.stream().filter(k -> k.step() == KeyStep.RETURN).count() != 2) {
      throw conflict("双方确认实体钥匙归还后可验收。");
    }
    state(id, State.VERIFIED);
    event(id, actor, "主人验收（服务结算）：" + FormText.required(note, "验收说明", 300));
  }

  @Transactional
  public void terminate(long id, String note, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    Task task = task(id, actor, true);
    if (!allowed(task, Action.CANCEL, actor)) {
      throw new AccessDeniedException("当前账号没有该宠物的取消权限。");
    }
    if (recurring(id)) {
      throw conflict("请在周期计划中取消本次安排；已确认的安排须由照护者确认变更。");
    }
    if (task.state().closed()) {
      throw conflict("该任务已结束。");
    }
    if (!cancellableByDeadline(id)) {
      throw conflict("距约定到访时间不足 2 小时，取消预约入口已关闭，请联系社区管理员协调。");
    }
    state(id, State.TERMINATED);
    event(id, actor, "取消预约：" + FormText.required(note, "取消原因", 300));
  }

  /** 取消预约须在约定到访时间前 2 小时完成；尚未形成约定的需求不受此限制。 */
  private boolean cancellableByDeadline(long id) {
    var startsAt =
        jdbc.sql("SELECT starts_at FROM pet_agreement WHERE task_id = :id")
            .param("id", id)
            .query(OffsetDateTime.class)
            .optional()
            .orElse(null);
    return startsAt == null || startsAt.minusHours(CANCEL_CUTOFF_HOURS).isAfter(OffsetDateTime.now(zone));
  }

  private boolean recurring(long id) {
    return jdbc.sql("SELECT EXISTS (SELECT 1 FROM recurring_occurrence WHERE pet_task_id = :id)")
        .param("id", id)
        .query(Boolean.class)
        .single();
  }

  @Transactional
  public boolean changeOccurrence(
      long id,
      boolean reschedule,
      LocalDate date,
      LocalTime startTime,
      LocalTime endTime,
      String reason,
      Actor resident,
      Actor approver) {
    Task task = task(id, resident, true);
    if (!allowed(task, reschedule ? Action.RESCHEDULE : Action.CANCEL, resident)) {
      throw new AccessDeniedException("当前账号无权变更本次宠物照护。");
    }
    if (task.state() != State.OPEN
        && task.state() != State.SELECTED
        && task.state() != State.CONFIRMED) {
      throw conflict("已到访或已结束的照护不能在周期计划中变更。");
    }
    boolean confirmed = task.state() == State.CONFIRMED;
    if (confirmed && !agreement(id).startsAt().isAfter(OffsetDateTime.now(zone))) {
      throw conflict("约定的到访时间已开始。");
    }
    if (confirmed && approver == null) {
      return false;
    }
    Actor operator = approver == null ? resident : approver;
    if (approver != null) {
      selected(task, approver);
    }
    if (!reschedule) {
      state(id, State.TERMINATED);
      event(id, operator, "周期照护取消：" + reason);
      return true;
    }
    if (!confirmed
        && jdbc.sql("SELECT EXISTS (SELECT 1 FROM pet_application WHERE task_id = :id)")
            .param("id", id)
            .query(Boolean.class)
            .single()) {
      throw conflict("本次已有候选申请。请先确定照护者再申请改约，或取消本次需求。");
    }
    var start = zoned(date.atTime(startTime));
    var end = zoned(date.atTime(endTime));
    var visitEnd = start.plusMinutes(task.durationMinutes());
    if (!start.isAfter(OffsetDateTime.now(zone)) || visitEnd.isAfter(end)) {
      throw bad("新到访窗口须在未来，且容纳原照护时长。");
    }
    if (confirmed) {
      var app = application(task, task.selectedId());
      checkAppointment(task, app.carerId(), start, visitEnd, resident);
      rescheduleAgreement(task, start, visitEnd, end);
    } else {
      setWindow(id, start, end);
    }
    event(id, operator, "周期照护改约：" + reason);
    return true;
  }

  void rescheduleAgreement(
      Task task, OffsetDateTime start, OffsetDateTime end, OffsetDateTime windowEnd) {
    jdbc.sql(
            """
        UPDATE pet_agreement SET starts_at = :start, ends_at = :end, version = version + 1 WHERE task_id = :id
        """)
        .param("id", task.id())
        .param("start", start)
        .param("end", end)
        .update();
    jdbc.sql("UPDATE pet_application SET starts_at = :start, ends_at = :end WHERE id = :id")
        .param("id", task.selectedId())
        .param("start", start)
        .param("end", end)
        .update();
    setWindow(task.id(), start, windowEnd);
  }

  private void setWindow(long id, OffsetDateTime start, OffsetDateTime end) {
    jdbc.sql("UPDATE pet_task SET window_start = :start, window_end = :end WHERE id = :id")
        .param("id", id)
        .param("start", start)
        .param("end", end)
        .update();
  }

  public boolean caseParticipant(long id, Actor actor) {
    Task task = task(id, actor, false);
    if (actor.role() == Role.RESIDENT) {
      return ownerRead(task, actor);
    }
    return actor.role() == Role.CARER
        && task.selectedId() != null
        && application(task, task.selectedId()).carerId() == actor.accountId();
  }

  void requireCaseAction(Task task, Actor actor) {
    if (actor.role() == Role.RESIDENT) {
      ownerAction(task, actor);
      if (!ownerRead(task, actor)) {
        throw missing();
      }
    } else {
      selected(task, actor);
    }
  }

  @Transactional(readOnly = true)
  public Attachment photo(long id, Actor actor) {
    Task task = task(id, actor, false);
    if (actor.role() == Role.RESIDENT) {
      if (!ownerRead(task, actor)) {
        throw missing();
      }
    } else {
      selected(task, actor);
    }
    if (task.photoKey() == null) {
      throw missing();
    }
    return new Attachment(images.read(task.photoKey()), task.photoType());
  }

  private void ownThread(Task task, Application app, Actor actor) {
    if (actor.role() == Role.RESIDENT) {
      ownerAction(task, actor);
    } else {
      actor.requireRole(Role.CARER);
      if (app.carerId() != actor.accountId()) {
        throw missing();
      }
    }
  }

  void selected(Task task, Actor actor) {
    actor.requireRole(Role.CARER);
    if (task.selectedId() == null
        || application(task, task.selectedId()).carerId() != actor.accountId()) {
      throw missing();
    }
  }

  private void requireState(Task task, State expected) {
    if (task.state() != expected) {
      throw conflict("照护状态已变化，请刷新后重试。");
    }
  }

  private void state(long id, State next) {
    jdbc.sql("UPDATE pet_task SET state = :state WHERE id = :id")
        .param("state", next.name())
        .param("id", id)
        .update();
  }

  private List<Application> visibleApplications(Task task, Actor actor) {
    if (actor.role() == Role.RESIDENT && ownerRead(task, actor)) {
      return jdbc.sql(APPLICATIONS + " ORDER BY p.id")
          .param("id", task.id())
          .query(Application.class)
          .list();
    }
    if (actor.role() == Role.CARER) {
      List<Application> own =
          jdbc.sql(APPLICATIONS + " AND p.carer_id = :actor")
              .param("id", task.id())
              .param("actor", actor.accountId())
              .query(Application.class)
              .list();
      if (task.state() == State.OPEN || !own.isEmpty()) {
        return own;
      }
    }
    throw missing();
  }

  private AccessInfo accessInfo(Task task, boolean resident, boolean selected, boolean qualified) {
    if ((!task.state().closed() && resident) || (selected && task.state().liveVisit())) {
      return new AccessInfo(
          task.privateAddress(), task.privateContact(), task.privateHandover(), "入户与交接");
    }
    if (task.state() == State.OPEN && qualified) {
      return new AccessInfo(null, task.privateContact(), null, "联系雇主");
    }
    return null;
  }

  public void requireVisible(long id, Actor actor) {
    visibleApplications(task(id, actor, false), actor);
  }

  Task task(long id, Actor actor, boolean lock) {
    return jdbc.sql(
            """
        SELECT id, pet_id, publisher_id, pet_name, pet_type, pet_notes, care_card, window_start, window_end,
          duration_minutes, fee, fee_basis, private_address, private_contact, private_handover, state,
          selected_id, owner_confirmed_at, carer_confirmed_at, receipt_note, photo_key, photo_type
        FROM pet_task WHERE id = :id AND community_id = :community
        """
                + (lock ? " FOR UPDATE" : ""))
        .param("id", id)
        .param("community", actor.communityId())
        .query(Task.class)
        .optional()
        .orElseThrow(this::missing);
  }

  Application application(Task task, long id) {
    return jdbc.sql(APPLICATIONS + " AND p.id = :application")
        .param("id", task.id())
        .param("application", id)
        .query(Application.class)
        .optional()
        .orElseThrow(this::missing);
  }

  private List<Message> messages(long application) {
    return jdbc.sql(
            """
        SELECT a.display_name AS name, m.note, m.sent_at FROM pet_message m
        JOIN portal_account a ON a.id = m.account_id WHERE m.application_id = :id ORDER BY m.id
        """)
        .param("id", application)
        .query(Message.class)
        .list();
  }

  Agreement agreement(long id) {
    return jdbc.sql(
            """
        SELECT version, starts_at, ends_at, care_snapshot, checklist_snapshot, fee, fee_basis
        FROM pet_agreement WHERE task_id = :id
        """)
        .param("id", id)
        .query(Agreement.class)
        .optional()
        .orElse(null);
  }

  private List<Checklist> checklist(long id) {
    return jdbc.sql("SELECT item, done_at FROM pet_task_item WHERE task_id = :id ORDER BY item")
        .param("id", id)
        .query(Checklist.class)
        .list();
  }

  private int handoverRound(long id) {
    return jdbc.sql(
            "SELECT 1 + count(*) FROM pet_replacement WHERE task_id = :id AND effective_at IS NOT NULL")
        .param("id", id)
        .query(Integer.class)
        .single();
  }

  private List<KeyRecord> currentKeys(long id) {
    int round = handoverRound(id);
    return keys(id).stream().filter(record -> record.handoverRound() == round).toList();
  }

  private List<KeyRecord> keys(long id) {
    return jdbc.sql(
            """
        SELECT k.handover_round, k.step, k.side, a.display_name AS name, k.occurred_at FROM pet_key_event k
        JOIN portal_account a ON a.id = k.actor_id WHERE k.task_id = :id ORDER BY k.occurred_at
        """)
        .param("id", id)
        .query(KeyRecord.class)
        .list();
  }

  private List<Event> history(long id) {
    return jdbc.sql(
            "SELECT actor_name, note, occurred_at FROM pet_event WHERE task_id = :id ORDER BY id")
        .param("id", id)
        .query(Event.class)
        .list();
  }

  void event(long id, Actor actor, String note) {
    jdbc.sql(
            """
        INSERT INTO pet_event (task_id, actor_id, actor_name, note) VALUES (:id, :actor, :name, :note)
        """)
        .param("id", id)
        .param("actor", actor.accountId())
        .param("name", actor.displayName())
        .param("note", note)
        .update();
  }

  OffsetDateTime zoned(LocalDateTime value) {
    return value.atZone(zone).toOffsetDateTime();
  }

  ResponseStatusException missing() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到可访问的照护记录。");
  }

  static ResponseStatusException conflict(String text) {
    return new ResponseStatusException(HttpStatus.CONFLICT, text);
  }

  private ResponseStatusException bad(String text) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, text);
  }
}
