package com.community.portal.bill;

import com.community.portal.bill.BillTypes.Correction;
import com.community.portal.bill.BillTypes.Decision;
import com.community.portal.bill.BillTypes.Detail;
import com.community.portal.bill.BillTypes.Feedback;
import com.community.portal.bill.BillTypes.FeedbackForm;
import com.community.portal.bill.BillTypes.History;
import com.community.portal.bill.BillTypes.Issue;
import com.community.portal.bill.BillTypes.NewBill;
import com.community.portal.bill.BillTypes.Status;
import com.community.portal.bill.BillTypes.Summary;
import com.community.portal.calendar.CalendarEntry;
import com.community.portal.calendar.CalendarMonth;
import com.community.portal.calendar.CalendarSource;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.FormText;
import com.community.portal.web.ImageStorage;
import com.community.portal.web.ImageStorage.StoredPhoto;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Types;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
class UtilityBills implements CalendarSource {
  private static final BigDecimal AMOUNT_LIMIT = new BigDecimal("10000000000");
  private final JdbcClient jdbc;
  private final BillQueries queries;
  private final ImageStorage photos;
  private final ZoneId zone;

  UtilityBills(JdbcClient jdbc, BillQueries queries, ImageStorage photos, ZoneId zone) {
    this.jdbc = jdbc;
    this.queries = queries;
    this.photos = photos;
    this.zone = zone;
  }

  @Override
  public List<CalendarEntry> calendarEntries(CalendarMonth month, Actor resident) {
    resident.requireRole(Role.RESIDENT);
    return queries.calendarEntries(month, resident);
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Detail detail(long id, Actor actor) {
    Summary bill = queries.current(id, actor);
    var feedback =
        queries.feedback(id).stream().collect(Collectors.groupingBy(Feedback::versionNo));
    var issues = queries.issues(id).stream().collect(Collectors.groupingBy(Issue::versionNo));
    var history =
        queries.versions(id).stream()
            .map(
                version ->
                    new History(
                        version,
                        feedback.getOrDefault(version.versionNo(), List.of()),
                        issues.getOrDefault(version.versionNo(), List.of())))
            .toList();
    return new Detail(bill, history, queries.canFeedback(id, actor));
  }

  @Transactional
  public long enter(NewBill form, Actor actor) {
    actor.requireRole(Role.ADMIN);
    queries.requireAccount(form.accountId(), actor);
    LocalDate start = date(form.periodStart(), "账期起始日期");
    LocalDate end = date(form.periodEnd(), "账期结束日期");
    if (start == null || end == null || end.isBefore(start)) {
      throw invalid("请填写有效的账期起止日期，结束日期不得早于起始日期。");
    }
    long id =
        jdbc.sql(
                """
                INSERT INTO utility_bill (utility_account_id, period_start, period_end)
                VALUES (:account, :start, :end)
                ON CONFLICT ON CONSTRAINT utility_bill_account_period DO NOTHING
                RETURNING id
                """)
            .param("account", form.accountId())
            .param("start", start)
            .param("end", end)
            .query(Long.class)
            .optional()
            .orElseThrow(() -> conflict("该户号的同一账期已有账单，请打开原账单查看或更正。"));
    recordVersion(
        id, 1, form.amount(), form.dueDate(), form.source(), form.sample(), null, false, actor);
    return id;
  }

  @Transactional
  public void correct(long id, Correction form, Actor actor) {
    actor.requireRole(Role.ADMIN);
    Summary bill = lockCurrent(id, form.version(), actor);
    var previous = queries.versions(id).getFirst();
    var amount = money(form.amount(), "应缴金额", false);
    var source = FormText.required(form.source(), "资料来源", 400);
    if (amount.equals(previous.amountDue())
        && Objects.equals(form.dueDate(), previous.dueDate())
        && source.equals(previous.source())
        && form.sample() == previous.sample()) {
      throw invalid("请先修改应缴金额、截止日期、来源或样例标记。");
    }
    recordVersion(
        id,
        bill.versionNo() + 1,
        amount,
        form.dueDate(),
        source,
        form.sample(),
        FormText.required(form.reason(), "更正原因", 400),
        bill.status() != Status.WAITING,
        actor);
    jdbc.sql(
            """
            UPDATE portal_message SET invalidated_at = clock_timestamp()
            WHERE bill_id = :id AND bill_version <= :version AND invalidated_at IS NULL
            """)
        .param("id", id)
        .param("version", bill.versionNo())
        .update();
  }

  @Transactional
  public void pay(long id, FeedbackForm form, MultipartFile attachment, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    Summary bill = feedbackTarget(id, form.version(), actor);
    if (!bill.acceptsPaymentFeedback() || form.previousFeedback() != bill.previousFeedback()) {
      throw conflict("账单已有反馈或核对结果已更新，请刷新详情后再操作。");
    }
    if (form.paidAt() == null) {
      throw invalid("请填写原渠道的缴费时间。");
    }
    date(form.paidAt().toLocalDate(), "缴费日期");
    var paidAt = form.paidAt().atZone(zone).toOffsetDateTime();
    if (paidAt.isAfter(OffsetDateTime.now(zone))) {
      throw invalid("缴费时间不能晚于当前时间。");
    }
    var amount = money(form.amount(), "反馈金额", true);
    var note = FormText.optional(form.note(), "缴费说明", 400);
    StoredPhoto photo = attachment == null || attachment.isEmpty() ? null : photos.save(attachment);
    jdbc.sql(
            """
            INSERT INTO utility_payment_feedback
              (bill_id, version_no, paid_at, reported_amount, note, receipt_key, receipt_type, submitted_by)
            VALUES (:id, :version, :paid, :amount, :note, :key, :media, :actor)
            """)
        .param("id", id)
        .param("version", form.version())
        .param("paid", paidAt)
        .param("amount", amount)
        .param("note", note)
        .param("key", photo == null ? null : photo.key(), Types.OTHER)
        .param("media", photo == null ? null : photo.mediaType(), Types.VARCHAR)
        .param("actor", actor.accountId())
        .update();
  }

  @Transactional
  public void reportIssue(long id, int version, String note, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    feedbackTarget(id, version, actor);
    jdbc.sql(
            """
            INSERT INTO utility_bill_issue (bill_id, version_no, note, reported_by)
            VALUES (:id, :version, :note, :actor) ON CONFLICT DO NOTHING
            """)
        .param("id", id)
        .param("version", version)
        .param("note", FormText.required(note, "账单问题说明", 400))
        .param("actor", actor.accountId())
        .update();
  }

  @Transactional
  public void review(
      long id, int version, long feedbackId, Decision decision, String basis, Actor actor) {
    actor.requireRole(Role.ADMIN);
    Summary bill = lockCurrent(id, version, actor);
    if (bill.status() != Status.PENDING || bill.previousFeedback() != feedbackId) {
      throw conflict("这条反馈已处理或已换版，请刷新详情查看当前待核对记录。");
    }
    int updated =
        jdbc.sql(
                """
                UPDATE utility_payment_feedback
                SET decision = :decision, review_basis = :basis, reviewed_by = :actor,
                    reviewed_at = CURRENT_TIMESTAMP
                WHERE id = :feedback AND bill_id = :id AND version_no = :version AND decision IS NULL
                """)
            .param("decision", decision.name())
            .param("basis", FormText.required(basis, "核对依据或退回理由", 400))
            .param("actor", actor.accountId())
            .param("feedback", feedbackId)
            .param("id", id)
            .param("version", version)
            .update();
    if (updated != 1) {
      throw conflict("这条反馈已处理，请刷新详情。");
    }
  }

  private Summary feedbackTarget(long id, int version, Actor actor) {
    Summary bill = lockCurrent(id, version, actor);
    if (!queries.canFeedback(id, actor)) {
      throw new AccessDeniedException("当前账号没有此户号的缴费反馈权限。");
    }
    return bill;
  }

  private Summary lockCurrent(long id, int version, Actor actor) {
    // Take the bill lock first, then read its current version and feedback in a new statement.
    queries.lock(id, actor);
    Summary bill = queries.current(id, actor);
    if (version != bill.versionNo()) {
      throw conflict("账单版本已更新，请刷新详情并按最新账单操作。");
    }
    return bill;
  }

  private void recordVersion(
      long id,
      int version,
      BigDecimal amount,
      LocalDate dueDate,
      String source,
      boolean sample,
      String reason,
      boolean needsRecheck,
      Actor actor) {
    jdbc.sql(
            """
            INSERT INTO utility_bill_version
              (bill_id, version_no, amount_due, due_date, source, sample, correction_reason,
               needs_recheck, recorded_by)
            VALUES (:id, :version, :amount, :due, :source, :sample, :reason, :recheck, :actor)
            """)
        .param("id", id)
        .param("version", version)
        .param("amount", money(amount, "应缴金额", false))
        .param("due", date(dueDate, "截止日期"), Types.DATE)
        .param("source", FormText.required(source, "资料来源", 400))
        .param("sample", sample)
        .param("reason", reason, Types.VARCHAR)
        .param("recheck", needsRecheck)
        .param("actor", actor.accountId())
        .update();
  }

  private static LocalDate date(LocalDate date, String label) {
    if (date != null && (date.getYear() < 1 || date.getYear() > 9999)) {
      throw invalid(label + "超出可录入范围。");
    }
    return date;
  }

  private static BigDecimal money(BigDecimal amount, String label, boolean positive) {
    if (amount == null
        || amount.signum() < 0
        || (positive && amount.signum() == 0)
        || amount.scale() > 2
        || amount.compareTo(AMOUNT_LIMIT) >= 0) {
      throw invalid(label + "无效，请输入" + (positive ? "大于零" : "非负") + "且最多两位小数的金额。");
    }
    return amount.setScale(2, RoundingMode.UNNECESSARY);
  }

  private static ResponseStatusException invalid(String message) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
  }

  private static ResponseStatusException conflict(String message) {
    return new ResponseStatusException(HttpStatus.CONFLICT, message);
  }
}
