package com.community.portal.bill;

import com.community.portal.household.FamilyPermission.UtilityKind;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.FormText;
import java.math.BigDecimal;
import java.sql.Types;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class ManualUtilityReminders {
  enum Category {
    LOW_BALANCE("余额不足"),
    OUTAGE_CHECK("停电待核实"),
    OTHER("其他水电提醒");

    public final String label;

    Category(String label) {
      this.label = label;
    }
  }

  enum Status {
    OPEN("待处理"),
    CHECK("待核查"),
    FOLLOW_UP("需跟进"),
    RESOLVED("已处理");

    public final String label;

    Status(String label) {
      this.label = label;
    }
  }

  enum Outcome {
    HANDLED("已处理"),
    MISMATCH("情况不符"),
    HELP("需要帮助");

    public final String label;

    Outcome(String label) {
      this.label = label;
    }
  }

  record Registration(
      long accountId,
      Category category,
      String reason,
      String note,
      LocalDateTime informationAt,
      String source,
      BigDecimal balance,
      LocalDateTime balanceAt,
      String balanceSource) {}

  record CheckForm(Status status, long handlerId, String basis, String note, String result) {}

  record Person(long id, String username, String displayName) {}

  record Reminder(
      long id,
      long accountId,
      UtilityKind kind,
      String accountNumber,
      Category category,
      String reason,
      String note,
      OffsetDateTime informationAt,
      String source,
      BigDecimal balance,
      OffsetDateTime balanceAt,
      String balanceSource,
      Status status,
      long handlerId,
      String handler,
      String creator,
      OffsetDateTime createdAt) {}

  record Feedback(Outcome outcome, String note, String sender, OffsetDateTime submittedAt) {}

  record Dispatch(
      long id, String sender, OffsetDateTime sentAt, int eligibleCount, long deliveredCount) {}

  record Delivery(
      long messageId,
      long dispatchId,
      String username,
      String recipient,
      OffsetDateTime deliveredAt,
      OffsetDateTime readAt) {}

  record Check(
      Status status,
      String basis,
      String note,
      String result,
      String handler,
      String recorder,
      OffsetDateTime recordedAt) {}

  record Detail(
      Reminder reminder,
      List<Person> preview,
      List<Dispatch> dispatches,
      List<Delivery> deliveries,
      List<Feedback> feedback,
      List<Check> checks) {}

  record SendResult(int eligible, int delivered) {}

  private static final String REMINDERS =
      """
      SELECT m.id, u.id AS account_id, u.kind, u.account_number, m.category, m.reason, m.note,
             m.information_at, m.source, m.balance, m.balance_at, m.balance_source, m.status,
             m.handler_id, h.display_name AS handler, c.display_name AS creator, m.created_at
      FROM utility_manual_reminder m JOIN utility_account u ON u.id = m.utility_account_id
      JOIN portal_account h ON h.id = m.handler_id JOIN portal_account c ON c.id = m.created_by
      """;
  private static final String PEOPLE =
      """
      SELECT a.id, a.username, a.display_name FROM portal_account a
      JOIN community_role r ON r.account_id = a.id WHERE a.account_status = 'ENABLED'
      """;
  private static final String RECIPIENTS =
      """
      SELECT a.id, a.username, a.display_name FROM utility_account u
      JOIN community_role r ON r.community_id = u.community_id AND r.role = 'RESIDENT'
      JOIN portal_account a ON a.id = r.account_id AND a.account_status = 'ENABLED'
      WHERE u.id = :account AND
      """
          + BillQueries.residentScope("a.id", "'RECEIVE_BILL'")
          + " ORDER BY a.id";
  private static final String FEEDBACK =
      """
      SELECT f.outcome, f.note, a.display_name AS sender, f.submitted_at
      FROM utility_manual_feedback f JOIN portal_message m ON m.id = f.message_id
      JOIN portal_account a ON a.id = m.recipient_id
      """;

  private final JdbcClient jdbc;
  private final BillQueries bills;
  private final ResidentInbox inbox;
  private final ZoneId zone;

  ManualUtilityReminders(JdbcClient jdbc, BillQueries bills, ResidentInbox inbox, ZoneId zone) {
    this.jdbc = jdbc;
    this.bills = bills;
    this.inbox = inbox;
    this.zone = zone;
  }

  List<Reminder> list(Long account, Category category, Status status, Actor actor) {
    actor.requireRole(Role.ADMIN);
    return jdbc.sql(
            REMINDERS
                + """
        WHERE u.community_id = :community AND (:account IS NULL OR u.id = :account)
          AND (:category IS NULL OR m.category = :category)
          AND (:status IS NULL OR m.status = :status) ORDER BY m.id DESC
        """)
        .param("community", actor.communityId())
        .param("account", account, Types.BIGINT)
        .param("category", category == null ? null : category.name(), Types.VARCHAR)
        .param("status", status == null ? null : status.name(), Types.VARCHAR)
        .query(Reminder.class)
        .list();
  }

  List<Person> handlers(Actor actor) {
    actor.requireRole(Role.ADMIN);
    return jdbc.sql(PEOPLE + " AND r.community_id = :community AND r.role = 'ADMIN' ORDER BY a.id")
        .param("community", actor.communityId())
        .query(Person.class)
        .list();
  }

  record Draft(long id, boolean created) {}

  @Transactional
  public Draft batchDraft(
      java.util.UUID request,
      com.community.portal.household.HouseholdService.Utility expected,
      Registration original,
      Actor actor) {
    actor.requireRole(Role.ADMIN);
    var current = bills.batchAccount(expected.id(), actor, true);
    if (!current.equals(expected)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "确认后户号资料已有更新。");
    }
    var prior =
        jdbc.sql(
                """
        SELECT reminder_id FROM utility_reminder_batch_draft
        WHERE actor_id=:actor AND request_key=:request AND account_id=:account
        """)
            .param("actor", actor.accountId())
            .param("request", request)
            .param("account", current.id())
            .query(Long.class)
            .optional();
    if (prior.isPresent()) return new Draft(prior.get(), false);
    var form =
        new Registration(
            current.id(),
            original.category(),
            original.reason(),
            original.note(),
            original.informationAt(),
            original.source(),
            original.balance(),
            original.balanceAt(),
            original.balanceSource());
    long id = register(form, actor);
    jdbc.sql(
            """
        INSERT INTO utility_reminder_batch_draft(actor_id, request_key, account_id, reminder_id)
        VALUES (:actor,:request,:account,:draft)
        """)
        .param("actor", actor.accountId())
        .param("request", request)
        .param("account", current.id())
        .param("draft", id)
        .update();
    return new Draft(id, true);
  }

  @Transactional
  public long register(Registration form, Actor actor) {
    actor.requireRole(Role.ADMIN);
    bills.requireAccount(form.accountId(), actor);
    if (form.category() == null || form.informationAt() == null) {
      throw invalid("请选择提醒类型并填写核实或反馈时间。");
    }
    if (form.category() == Category.OUTAGE_CHECK
        && jdbc.sql("SELECT kind FROM utility_account WHERE id = :id")
                .param("id", form.accountId())
                .query(UtilityKind.class)
                .single()
            != UtilityKind.ELECTRICITY) {
      throw invalid("停电待核实只能关联电费户号。");
    }
    String balanceSource = FormText.optional(form.balanceSource(), "余额来源", 400);
    validateBalance(form, balanceSource);
    return jdbc.sql(
            """
        INSERT INTO utility_manual_reminder (utility_account_id, category, reason, note,
          information_at, source, balance, balance_at, balance_source, status, handler_id, created_by)
        VALUES (:account, :category, :reason, :note, :information, :source, :balance, :balanceAt,
          :balanceSource, :status, :actor, :actor) RETURNING id
        """)
        .param("account", form.accountId())
        .param("category", form.category().name())
        .param("reason", FormText.required(form.reason(), "原因", 120))
        .param("note", FormText.optional(form.note(), "说明", 600))
        .param("information", timestamp(form.informationAt()))
        .param("source", FormText.required(form.source(), "资料来源", 400))
        .param("balance", form.balance(), Types.NUMERIC)
        .param("balanceAt", timestamp(form.balanceAt()), Types.TIMESTAMP_WITH_TIMEZONE)
        .param("balanceSource", balanceSource.isEmpty() ? null : balanceSource, Types.VARCHAR)
        .param(
            "status",
            form.category() == Category.OUTAGE_CHECK ? Status.CHECK.name() : Status.OPEN.name())
        .param("actor", actor.accountId())
        .query(Long.class)
        .single();
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Detail detail(long id, Actor actor) {
    var reminder = adminReminder(id, actor, false);
    return new Detail(
        reminder,
        recipients(reminder.accountId(), false),
        jdbc.sql(
                """
            SELECT d.id, a.display_name AS sender, d.sent_at, d.eligible_count, COUNT(m.id) AS delivered_count
            FROM utility_manual_dispatch d JOIN portal_account a ON a.id = d.sent_by
            LEFT JOIN portal_message m ON m.manual_dispatch_id = d.id
            WHERE d.reminder_id = :id GROUP BY d.id, a.display_name ORDER BY d.id DESC
            """)
            .param("id", id)
            .query(Dispatch.class)
            .list(),
        jdbc.sql(
                """
            SELECT m.id AS message_id, m.manual_dispatch_id AS dispatch_id, a.username,
                   a.display_name AS recipient, m.delivered_at, m.read_at
            FROM portal_message m JOIN portal_account a ON a.id = m.recipient_id
            WHERE m.manual_reminder_id = :id ORDER BY m.id DESC
            """)
            .param("id", id)
            .query(Delivery.class)
            .list(),
        jdbc.sql(FEEDBACK + " WHERE m.manual_reminder_id = :id ORDER BY f.id DESC")
            .param("id", id)
            .query(Feedback.class)
            .list(),
        jdbc.sql(
                """
            SELECT k.status, k.basis, k.note, k.result, h.display_name AS handler,
                   a.display_name AS recorder, k.recorded_at
            FROM utility_manual_check k JOIN portal_account h ON h.id = k.handler_id
            JOIN portal_account a ON a.id = k.recorded_by
            WHERE k.reminder_id = :id ORDER BY k.id DESC
            """)
            .param("id", id)
            .query(Check.class)
            .list());
  }

  @Transactional
  public SendResult send(long id, Actor actor) {
    var reminder = adminReminder(id, actor, true);
    // Take the same utility-account lock as automated delivery before resolving recipients.
    jdbc.sql("SELECT id FROM utility_account WHERE id = :id FOR SHARE")
        .param("id", reminder.accountId())
        .query(Long.class)
        .single();
    var recipients = recipients(reminder.accountId(), true);
    long dispatch =
        jdbc.sql(
                """
        INSERT INTO utility_manual_dispatch (reminder_id, sent_by, eligible_count)
        VALUES (:id, :actor, :count) RETURNING id
        """)
            .param("id", id)
            .param("actor", actor.accountId())
            .param("count", recipients.size())
            .query(Long.class)
            .single();
    if (recipients.isEmpty()) {
      return new SendResult(0, 0);
    }
    int delivered =
        jdbc.sql(
                """
        INSERT INTO portal_message (recipient_id, kind, manual_reminder_id, manual_dispatch_id)
        SELECT a.id, 'UTILITY_MANUAL', :id, :dispatch FROM portal_account a WHERE a.id IN (:recipients)
        ON CONFLICT (manual_reminder_id, recipient_id) DO NOTHING
        """)
            .param("id", id)
            .param("dispatch", dispatch)
            .param("recipients", recipients.stream().map(Person::id).toList())
            .update();
    return new SendResult(recipients.size(), delivered);
  }

  @Transactional
  public void check(long id, CheckForm form, Actor actor) {
    adminReminder(id, actor, true);
    if (form.status() == null
        || handlers(actor).stream().noneMatch(p -> p.id() == form.handlerId())) {
      throw invalid("请选择处理状态和本社区的有效管理员作为负责人。");
    }
    jdbc.sql(
            """
        INSERT INTO utility_manual_check (reminder_id, status, basis, note, result, handler_id, recorded_by)
        VALUES (:id, :status, :basis, :note, :result, :handler, :actor)
        """)
        .param("id", id)
        .param("status", form.status().name())
        .param("basis", FormText.required(form.basis(), "核查依据", 400))
        .param("note", FormText.required(form.note(), "处理记录", 600))
        .param("result", FormText.required(form.result(), "结果或阶段结论", 400))
        .param("handler", form.handlerId())
        .param("actor", actor.accountId())
        .update();
    jdbc.sql(
            "UPDATE utility_manual_reminder SET status = :status, handler_id = :handler WHERE id = :id")
        .param("status", form.status().name())
        .param("handler", form.handlerId())
        .param("id", id)
        .update();
  }

  Reminder residentReminder(long id) {
    return jdbc.sql(REMINDERS + " WHERE m.id = :id").param("id", id).query(Reminder.class).single();
  }

  List<Feedback> residentFeedback(long message) {
    return jdbc.sql(FEEDBACK + " WHERE m.id = :id ORDER BY f.id DESC")
        .param("id", message)
        .query(Feedback.class)
        .list();
  }

  @Transactional
  public void feedback(long message, Outcome outcome, String note, Actor actor) {
    var item = inbox.detail(message, actor);
    if (!item.manual()) {
      throw ResidentInbox.notFound();
    }
    jdbc.sql("SELECT id FROM utility_account WHERE id = :id FOR SHARE")
        .param("id", item.utilityId())
        .query(Long.class)
        .single();
    inbox.detail(message, actor);
    jdbc.sql(
            """
        INSERT INTO utility_manual_feedback (message_id, outcome, note) VALUES (:id, :outcome, :note)
        ON CONFLICT (message_id, outcome, note) DO NOTHING
        """)
        .param("id", message)
        .param("outcome", outcome.name())
        .param("note", FormText.required(note, "反馈说明", 600))
        .update();
  }

  Reminder adminReminder(long id, Actor actor, boolean lock) {
    actor.requireRole(Role.ADMIN);
    return jdbc.sql(
            REMINDERS
                + " WHERE m.id = :id AND u.community_id = :community"
                + (lock ? " FOR UPDATE OF m" : ""))
        .param("id", id)
        .param("community", actor.communityId())
        .query(Reminder.class)
        .optional()
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到本社区的人工提醒。"));
  }

  private List<Person> recipients(long account, boolean lock) {
    return jdbc.sql(RECIPIENTS + (lock ? " FOR SHARE OF a, r" : ""))
        .param("account", account)
        .query(Person.class)
        .list();
  }

  private OffsetDateTime timestamp(LocalDateTime value) {
    return value == null ? null : value.atZone(zone).toOffsetDateTime();
  }

  private void validateBalance(Registration form, String source) {
    if (form.balance() == null) {
      if (form.balanceAt() != null || !source.isEmpty()) {
        throw invalid("余额未知时请将余额、余额时点和余额来源全部留空。");
      }
    } else if (form.balanceAt() == null
        || source.isEmpty()
        || form.balance().scale() > 2
        || form.balance().abs().compareTo(new BigDecimal("10000000000")) >= 0) {
      throw invalid("请录入最多两位小数的有效余额，并填写余额时点和来源。");
    }
  }

  private static ResponseStatusException invalid(String message) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
  }
}
