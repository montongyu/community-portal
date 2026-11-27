package com.community.portal.bill;

import com.community.portal.bill.IncidentTypes.Action;
import com.community.portal.bill.IncidentTypes.Category;
import com.community.portal.bill.IncidentTypes.Filter;
import com.community.portal.bill.IncidentTypes.Outcome;
import com.community.portal.bill.IncidentTypes.Registration;
import com.community.portal.bill.IncidentTypes.Severity;
import com.community.portal.bill.IncidentTypes.Source;
import com.community.portal.bill.IncidentTypes.Status;
import com.community.portal.bill.IncidentTypes.Update;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.meal.MealOrders;
import com.community.portal.web.FormText;
import com.community.portal.web.ImageStorage;
import com.community.portal.web.ImageStorage.StoredPhoto;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class IncidentCases {
  private static final String CASES =
      """
      SELECT c.id, c.source, c.manual_reminder_id, c.utility_account_id, u.account_number,
             COALESCE(c.manual_reminder_id, c.meal_order_id, c.pet_task_id, c.repair_order_id,
                      c.recurring_occurrence_id, c.utility_bill_issue_id) AS source_id, c.source_context,
             person.display_name AS related_person,
             c.category, c.detected_at, c.description, c.severity, c.status, c.handler_id,
             h.display_name AS handler, c.todo, c.result, c.revision, c.attachment_key,
             c.attachment_type, origin.id AS message_id, c.created_at, a.display_name AS creator
      FROM incident_case c LEFT JOIN utility_account u ON u.id = c.utility_account_id
      JOIN portal_account a ON a.id = c.created_by
      LEFT JOIN portal_account h ON h.id = c.handler_id
      LEFT JOIN portal_account person ON person.id = c.related_account_id
      LEFT JOIN portal_message origin ON origin.manual_reminder_id = c.manual_reminder_id
        AND origin.recipient_id = :actor
      """;
  private static final String SCOPE =
      """
      WHERE c.community_id = :community AND (c.source <> 'UTILITY_MANUAL'
        OR (u.community_id = c.community_id AND (:admin OR (origin.id IS NOT NULL AND %s))))
      """
          .formatted(BillQueries.residentScope(":actor", "'RECEIVE_BILL'"));

  record Incident(
      long id,
      Source source,
      Long manualReminderId,
      Long utilityAccountId,
      String accountNumber,
      long sourceId,
      String sourceContext,
      String relatedPerson,
      Category category,
      OffsetDateTime detectedAt,
      String description,
      Severity severity,
      Status status,
      Long handlerId,
      String handler,
      String todo,
      String result,
      int revision,
      UUID attachmentKey,
      String attachmentType,
      Long messageId,
      OffsetDateTime createdAt,
      String creator) {}

  record Event(
      Action action,
      String actorName,
      OffsetDateTime happenedAt,
      Status oldStatus,
      Status newStatus,
      String oldHandler,
      String newHandler,
      String publicNote,
      String internalNote,
      Outcome feedbackOutcome) {}

  record Detail(Incident incident, List<Event> events, IncidentSources.Origin origin) {}

  public record Reference(long id, Category category) {}

  public record StaffMealReference(long id, Category category, Status status) {}

  record Created(long id, boolean existing) {}

  private final JdbcClient jdbc;
  private final ManualUtilityReminders reminders;
  private final IncidentSources sources;
  private final ImageStorage images;
  private final ZoneId zone;
  private final MealOrders meals;

  IncidentCases(
      JdbcClient jdbc,
      ManualUtilityReminders reminders,
      IncidentSources sources,
      ImageStorage images,
      ZoneId zone,
      MealOrders meals) {
    this.jdbc = jdbc;
    this.reminders = reminders;
    this.sources = sources;
    this.images = images;
    this.zone = zone;
    this.meals = meals;
  }

  Long linked(long reminderId, Actor actor) {
    return scoped(
            "SELECT incident.id FROM ("
                + CASES
                + SCOPE
                + " AND c.manual_reminder_id = :id) incident",
            actor)
        .param("id", reminderId)
        .query(Long.class)
        .optional()
        .orElse(null);
  }

  public List<Reference> references(String kind, long sourceId, Actor actor) {
    Source source = Source.valueOf(kind);
    if (actor.role() != Role.ADMIN
        && (actor.role() != Role.RESIDENT || !sources.visible(source, sourceId, actor))) {
      return List.of();
    }
    return sourceReferences(source, sourceId, actor);
  }

  private List<Reference> sourceReferences(Source source, long sourceId, Actor actor) {
    return jdbc.sql(
            "SELECT id, category FROM incident_case WHERE community_id = :community AND "
                + source.column
                + " = :source ORDER BY id")
        .param("community", actor.communityId())
        .param("source", sourceId)
        .query(Reference.class)
        .list();
  }

  public Map<Long, List<Reference>> planReferences(long planId, Actor actor) {
    if (!sources.visiblePlan(planId, actor)) {
      return Map.of();
    }
    record OccurrenceReference(long occurrenceId, long id, Category category) {}
    return jdbc
        .sql(
            """
        SELECT o.id AS occurrence_id, c.id, c.category FROM recurring_occurrence o
        JOIN incident_case c ON c.recurring_occurrence_id = o.id
        WHERE o.plan_id = :plan AND c.community_id = :community ORDER BY c.id
        """)
        .param("plan", planId)
        .param("community", actor.communityId())
        .query(OccurrenceReference.class)
        .list()
        .stream()
        .collect(
            Collectors.groupingBy(
                OccurrenceReference::occurrenceId,
                Collectors.mapping(
                    row -> new Reference(row.id(), row.category()), Collectors.toList())));
  }

  public record WorkbenchUpdate(long id, String title, String progress, OffsetDateTime at) {}

  public List<WorkbenchUpdate> openUpdates(Actor actor) {
    actor.requireRole(Role.ADMIN);
    return scoped(
            """
        SELECT item.id, item.category, item.status, event.public_note, event.action,
          coalesce(event.happened_at, item.detected_at) AS updated
        FROM (%s) item
        LEFT JOIN LATERAL (
          SELECT public_note, action, happened_at FROM incident_event WHERE incident_id=item.id
          ORDER BY revision DESC LIMIT 1
        ) event ON true
        WHERE item.status NOT IN ('RESOLVED','CLOSED')
        ORDER BY updated DESC, item.id DESC LIMIT 5
        """
                .formatted(CASES + SCOPE),
            actor)
        .query(
            (row, index) -> {
              var action = row.getString("action");
              var note = row.getString("public_note");
              String progress =
                  note != null && !note.isBlank()
                      ? note
                      : action != null
                          ? Action.valueOf(action).label
                          : Status.valueOf(row.getString("status")).label;
              return new WorkbenchUpdate(
                  row.getLong("id"),
                  Category.valueOf(row.getString("category")).label,
                  progress,
                  row.getObject("updated", OffsetDateTime.class));
            })
        .list();
  }

  List<Incident> list(Filter filter, Actor actor) {
    if (filter.from() != null
        && filter.through() != null
        && filter.from().isAfter(filter.through())) {
      throw invalid("发现时间的起始日须早于或等于截止日。");
    }
    return scoped(
            CASES
                + SCOPE
                + """
        AND (:source IS NULL OR c.source = :source)
        AND (CAST(:start AS timestamptz) IS NULL OR c.detected_at >= :start)
        AND (CAST(:end AS timestamptz) IS NULL OR c.detected_at < :end)
        AND (:severity IS NULL OR c.severity = :severity)
        AND (:handler IS NULL OR c.handler_id = :handler)
        AND (:status IS NULL OR c.status = :status)
        ORDER BY c.detected_at DESC, c.id DESC
        """,
            actor)
        .param("source", name(filter.source()), Types.VARCHAR)
        .param("start", startOf(filter.from()), Types.TIMESTAMP_WITH_TIMEZONE)
        .param(
            "end",
            startOf(filter.through() == null ? null : filter.through().plusDays(1)),
            Types.TIMESTAMP_WITH_TIMEZONE)
        .param("severity", name(filter.severity()), Types.VARCHAR)
        .param("handler", filter.handlerId(), Types.BIGINT)
        .param("status", name(filter.status()), Types.VARCHAR)
        .query(Incident.class)
        .list()
        .stream()
        .filter(entry -> canView(entry, actor))
        .toList();
  }

  List<ManualUtilityReminders.Person> historicalHandlers(Actor actor) {
    actor.requireRole(Role.ADMIN);
    return jdbc.sql(
            """
        SELECT DISTINCT a.id, a.username, a.display_name
        FROM incident_case c JOIN portal_account a ON a.id = c.handler_id
        WHERE c.community_id = :community ORDER BY a.display_name, a.id
        """)
        .param("community", actor.communityId())
        .query(ManualUtilityReminders.Person.class)
        .list();
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Detail detail(long id, Actor actor) {
    Incident incident = find(id, actor, false);
    boolean admin = actor.role() == Role.ADMIN;
    var events =
        jdbc.sql(
                """
        SELECT e.action, CASE WHEN :admin OR e.actor_id = :actor THEN a.display_name END AS actor_name,
               e.happened_at, e.old_status, e.new_status, old.display_name AS old_handler,
               next.display_name AS new_handler, e.public_note,
               CASE WHEN :admin THEN e.internal_note END AS internal_note, e.feedback_outcome
        FROM incident_event e JOIN portal_account a ON a.id = e.actor_id
        LEFT JOIN portal_account old ON old.id = e.old_handler_id
        LEFT JOIN portal_account next ON next.id = e.new_handler_id
        WHERE e.incident_id = :id AND (:admin OR (
          (e.action <> 'FEEDBACK' OR e.actor_id = :actor)
          AND (e.action NOT IN ('CHECK', 'CONTACT', 'FOLLOW_UP') OR e.public_note <> '')
        ))
        ORDER BY e.revision
        """)
            .param("id", id)
            .param("admin", admin)
            .param("actor", actor.accountId())
            .query(Event.class)
            .list();
    var origin =
        incident.source() == Source.UTILITY_MANUAL
            ? null
            : sources.origin(
                incident.source(),
                sources.record(incident.source(), incident.sourceId(), actor, false),
                actor);
    return new Detail(incident, events, origin);
  }

  @Transactional
  public Created create(
      Source source, long sourceId, Registration form, MultipartFile attachment, Actor actor) {
    actor.requireRole(Role.ADMIN);
    return createCase(source, sourceId, form, attachment, actor);
  }

  @Transactional
  public long reportMeal(long id, Category category, String description, Actor actor) {
    if (!meals.reportKinds(id, actor, true).contains(category)) {
      throw conflict("当前订单状态或角色不能上报此类异常，请刷新后再试。");
    }
    return createCase(
            Source.MEAL,
            id,
            new Registration(category, LocalDateTime.now(zone), description, Severity.NORMAL),
            null,
            actor)
        .id();
  }

  public List<StaffMealReference> staffMealReferences(long id, Actor actor) {
    if ((actor.role() != Role.RESTAURANT && actor.role() != Role.COURIER)
        || !sources.visible(Source.MEAL, id, actor)) return List.of();
    return jdbc.sql(
            """
        SELECT id,category,status FROM incident_case
        WHERE community_id=:community AND meal_order_id=:order ORDER BY id DESC
        """)
        .param("community", actor.communityId())
        .param("order", id)
        .query(StaffMealReference.class)
        .list();
  }

  @Transactional
  public long reportMealSubstitution(long id, String description, Actor actor) {
    actor.requireRole(Role.RESTAURANT);
    if (!sources.visible(Source.MEAL, id, actor)) {
      throw notFound();
    }
    return createCase(
            Source.MEAL,
            id,
            new Registration(
                Category.SOLD_OUT, LocalDateTime.now(zone), description, Severity.NORMAL),
            null,
            actor)
        .id();
  }

  @Transactional
  public long reportPet(long id, Actor actor) {
    if (!sources.petParticipant(id, actor)) {
      throw notFound();
    }
    return createCase(
            Source.PET,
            id,
            new Registration(
                Category.CARE_ISSUE,
                LocalDateTime.now(zone),
                "订单参与者提交了照护举报或争议。请在照护材料中核查。",
                Severity.NORMAL),
            null,
            actor)
        .id();
  }

  @Transactional
  public long openBillIssue(long billId, long issueId, Actor actor) {
    actor.requireRole(Role.ADMIN);
    var issue = sources.billIssue(issueId, actor, false);
    if (issue.billId() != billId) {
      throw notFound();
    }
    return createCase(
            Source.UTILITY_BILL,
            issueId,
            new Registration(
                Category.BILL_DISPUTE,
                issue.reportedAt().atZoneSameInstant(zone).toLocalDateTime(),
                "居民报告账单信息有误，请核对对应版本和原说明。",
                Severity.NORMAL),
            null,
            actor)
        .id();
  }

  boolean feedbackAllowed(Incident incident, Actor actor) {
    return incident.source() != Source.UTILITY_BILL
        || sources.billFeedbackAllowed(incident.sourceId(), actor);
  }

  private Created createCase(
      Source source, long sourceId, Registration form, MultipartFile attachment, Actor actor) {
    boolean manual = source == Source.UTILITY_MANUAL;
    var reminder = manual ? reminders.adminReminder(sourceId, actor, true) : null;
    var business = manual ? null : sources.record(source, sourceId, actor, true);
    var issue = source == Source.UTILITY_BILL ? sources.billIssue(sourceId, actor, false) : null;
    if (!manual && (form.category() == null || !source.categories().contains(form.category()))) {
      throw invalid("请选择与业务来源相符的异常类型。");
    }
    Long existing =
        manual
            ? linked(sourceId, actor)
            : sourceReferences(source, sourceId, actor).stream()
                .filter(entry -> entry.category() == form.category())
                .map(Reference::id)
                .findFirst()
                .orElse(null);
    if (existing != null) {
      return new Created(existing, true);
    }
    if (form.category() == null || form.severity() == null || form.detectedAt() == null) {
      throw invalid("请填写异常类型、发现时间和严重程度。");
    }
    if (manual) {
      requireTransferable(reminder);
      if (!source.categories().contains(form.category())) {
        throw invalid("请选择与人工提醒相符的异常类型。");
      }
    } else {
      sources.requireTransferable(source, business);
      sources.requireCategory(source, business, form.category());
    }
    String description = FormText.required(form.description(), "异常描述", 1000);
    StoredPhoto photo = attachment == null || attachment.isEmpty() ? null : images.save(attachment);
    Long utilityAccount = null;
    if (manual) {
      utilityAccount = reminder.accountId();
    } else if (issue != null) {
      utilityAccount = issue.accountId();
    }
    long id =
        jdbc.sql(
                """
        INSERT INTO incident_case (community_id, source, %s, utility_account_id,
          category, detected_at, description, severity, status, created_by, attachment_key,
          attachment_type, source_context, related_account_id, utility_bill_id, utility_bill_version)
        VALUES (:community, :kind, :source, :account, :category, :detected, :description,
          :severity, 'PENDING', :actor, :attachment, :mediaType, :context, :related, :bill, :version) RETURNING id
        """
                    .formatted(source.column))
            .param("community", actor.communityId())
            .param("kind", source.name())
            .param("source", sourceId)
            .param("account", utilityAccount, Types.BIGINT)
            .param("bill", issue == null ? null : issue.billId(), Types.BIGINT)
            .param("version", issue == null ? null : issue.versionNo(), Types.INTEGER)
            .param("context", manual ? null : business.failure(), Types.VARCHAR)
            .param("related", manual ? null : business.relatedAccountId(), Types.BIGINT)
            .param("category", form.category().name())
            .param("detected", form.detectedAt().atZone(zone).toOffsetDateTime())
            .param("description", description)
            .param("severity", form.severity().name())
            .param("actor", actor.accountId())
            .param("attachment", photo == null ? null : photo.key(), Types.OTHER)
            .param("mediaType", photo == null ? null : photo.mediaType(), Types.VARCHAR)
            .query(Long.class)
            .single();
    append(id, 0, Action.CREATE, null, Status.PENDING, null, null, "", "", null, actor);
    return new Created(id, false);
  }

  void requireTransferable(ManualUtilityReminders.Reminder reminder) {
    if (!transferable(reminder)) {
      throw conflict("仅待核查或需跟进的人工提醒可以转入异常中心。");
    }
  }

  static boolean transferable(ManualUtilityReminders.Reminder reminder) {
    return reminder.status() == ManualUtilityReminders.Status.CHECK
        || reminder.status() == ManualUtilityReminders.Status.FOLLOW_UP;
  }

  static Category manualDefaultCategory(ManualUtilityReminders.Reminder reminder) {
    return reminder.category() == ManualUtilityReminders.Category.OUTAGE_CHECK
        ? Category.OUTAGE_CHECK
        : Category.ASSISTANCE;
  }

  @Transactional
  public void update(long id, Update form, Actor actor) {
    actor.requireRole(Role.ADMIN);
    Incident current = find(id, actor, true);
    checkRevision(current, form.revision());
    if (form.action() == null || !current.status().available().contains(form.action())) {
      throw conflict("当前状态下无法执行该操作，请刷新后重试。");
    }
    Action action = form.action();
    String internalNote =
        action.requiresInternal()
            ? FormText.required(
                form.internalNote(), action == Action.TRANSFER ? "转交原因" : "内部记录", 1000)
            : FormText.optional(form.internalNote(), "内部记录", 1000);
    String publicNote =
        action.requiresPublic()
            ? FormText.required(form.publicNote(), action.publicLabel(), 800)
            : FormText.optional(form.publicNote(), "公开说明", 800);
    Long handler = current.handlerId();
    if (action.selectsHandler()) {
      handler = form.handlerId();
      if (handler == null
          || !eligibleHandler(handler, actor)
          || handler.equals(current.handlerId())) {
        throw invalid("请选择其他已启用且有本社区处理权限的负责人。");
      }
    }
    if (action == Action.REOPEN && !eligibleHandler(handler, actor)) {
      handler = null;
    }
    Status next =
        switch (action) {
          case ASSIGN, RESUME -> Status.PROCESSING;
          case WAIT_RESIDENT -> Status.WAITING_RESIDENT;
          case WAIT_PARTNER -> Status.WAITING_PARTNER;
          case SOLVE -> Status.RESOLVED;
          case CLOSE -> Status.CLOSED;
          case REOPEN -> handler == null ? Status.PENDING : Status.PROCESSING;
          default -> current.status();
        };
    String todo =
        next == Status.WAITING_RESIDENT
            ? (action == Action.WAIT_RESIDENT ? publicNote : current.todo())
            : "";
    String result =
        switch (action) {
          case SOLVE -> publicNote;
          case REOPEN -> "";
          default -> current.result();
        };
    saveProgress(current, next, handler, todo, result);
    append(
        id,
        current.revision() + 1,
        action,
        current.status(),
        next,
        current.handlerId(),
        handler,
        publicNote,
        internalNote,
        null,
        actor);
  }

  @Transactional
  public void feedback(long id, int revision, Outcome outcome, String note, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    var incident = find(id, actor, true);
    // This lock serializes feedback with revocation of the utility account's receive grant.
    if (incident.source() == Source.UTILITY_MANUAL) {
      jdbc.sql("SELECT id FROM utility_account WHERE id = :id FOR SHARE")
          .param("id", incident.utilityAccountId())
          .query(Long.class)
          .single();
    } else {
      sources.lockGrants(incident.source(), incident.sourceId(), actor);
    }
    find(id, actor, false);
    if (!feedbackAllowed(incident, actor)) {
      throw new org.springframework.security.access.AccessDeniedException("当前账号没有此户号的反馈权限。");
    }
    checkRevision(incident, revision);
    if (incident.status() != Status.WAITING_RESIDENT) {
      throw conflict("异常当前未在等待居民反馈，请刷新后查看最新进度。");
    }
    String feedback = FormText.required(note, "反馈说明", 800);
    saveProgress(
        incident, incident.status(), incident.handlerId(), incident.todo(), incident.result());
    append(
        id,
        revision + 1,
        Action.FEEDBACK,
        incident.status(),
        incident.status(),
        incident.handlerId(),
        incident.handlerId(),
        feedback,
        "",
        outcome,
        actor);
  }

  StoredPhoto attachment(long id, Actor actor) {
    var incident = find(id, actor, false);
    if (incident.attachmentKey() == null) {
      throw notFound();
    }
    return new StoredPhoto(incident.attachmentKey(), incident.attachmentType());
  }

  private Incident find(long id, Actor actor, boolean lock) {
    return scoped(CASES + SCOPE + " AND c.id = :id" + (lock ? " FOR UPDATE OF c" : ""), actor)
        .param("id", id)
        .query(Incident.class)
        .optional()
        .filter(entry -> canView(entry, actor))
        .orElseThrow(IncidentCases::notFound);
  }

  private boolean canView(Incident incident, Actor actor) {
    return actor.role() == Role.ADMIN
        || incident.source() == Source.UTILITY_MANUAL
        || sources.visible(incident.source(), incident.sourceId(), actor);
  }

  private boolean eligibleHandler(long account, Actor actor) {
    return jdbc.sql(
            """
        SELECT a.id FROM portal_account a JOIN community_role r ON r.account_id = a.id
        WHERE a.id = :id AND a.account_status = 'ENABLED' AND r.community_id = :community
          AND r.role = 'ADMIN' FOR SHARE OF a, r
        """)
        .param("id", account)
        .param("community", actor.communityId())
        .query(Long.class)
        .optional()
        .isPresent();
  }

  private void saveProgress(
      Incident current, Status status, Long handler, String todo, String result) {
    jdbc.sql(
            """
        UPDATE incident_case SET status = :status, handler_id = :handler, todo = :todo,
          result = :result, revision = revision + 1 WHERE id = :id
        """)
        .param("id", current.id())
        .param("status", status.name())
        .param("handler", handler, Types.BIGINT)
        .param("todo", todo)
        .param("result", result)
        .update();
  }

  private void append(
      long id,
      int revision,
      Action action,
      Status previous,
      Status next,
      Long previousHandler,
      Long nextHandler,
      String publicNote,
      String internalNote,
      Outcome outcome,
      Actor actor) {
    jdbc.sql(
            """
        INSERT INTO incident_event (incident_id, revision, action, actor_id, old_status, new_status,
          old_handler_id, new_handler_id, public_note, internal_note, feedback_outcome)
        VALUES (:id, :revision, :action, :actor, :previous, :next, :previousHandler, :nextHandler,
          :publicNote, :internalNote, :outcome)
        """)
        .param("id", id)
        .param("revision", revision)
        .param("action", action.name())
        .param("actor", actor.accountId())
        .param("previous", name(previous), Types.VARCHAR)
        .param("next", next.name())
        .param("previousHandler", previousHandler, Types.BIGINT)
        .param("nextHandler", nextHandler, Types.BIGINT)
        .param("publicNote", publicNote)
        .param("internalNote", internalNote)
        .param("outcome", name(outcome), Types.VARCHAR)
        .update();
  }

  private JdbcClient.StatementSpec scoped(String sql, Actor actor) {
    boolean admin = actor.role() == Role.ADMIN;
    if (!admin) {
      actor.requireRole(Role.RESIDENT);
    }
    return jdbc.sql(sql)
        .param("actor", actor.accountId())
        .param("community", actor.communityId())
        .param("admin", admin);
  }

  private static void checkRevision(Incident incident, int revision) {
    if (incident.revision() != revision) {
      throw conflict("该异常已有新进展，请刷新详情后重试。");
    }
  }

  private OffsetDateTime startOf(LocalDate date) {
    return date == null ? null : date.atStartOfDay(zone).toOffsetDateTime();
  }

  private static String name(Enum<?> value) {
    return value == null ? null : value.name();
  }

  private static ResponseStatusException conflict(String reason) {
    return new ResponseStatusException(HttpStatus.CONFLICT, reason);
  }

  private static ResponseStatusException invalid(String reason) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
  }

  static ResponseStatusException notFound() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到可访问的异常或附件。");
  }
}
