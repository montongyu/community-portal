package com.community.portal.bill;

import com.community.portal.bill.BillTypes.Feedback;
import com.community.portal.bill.BillTypes.Filter;
import com.community.portal.bill.BillTypes.Issue;
import com.community.portal.bill.BillTypes.Receipt;
import com.community.portal.bill.BillTypes.Summary;
import com.community.portal.bill.BillTypes.Version;
import com.community.portal.calendar.CalendarEntry;
import com.community.portal.calendar.CalendarMonth;
import com.community.portal.household.FamilyPermission.Action;
import com.community.portal.household.FamilyPermission.UtilityKind;
import com.community.portal.household.HouseholdService.Utility;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.BusinessList;
import java.sql.Types;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

@Repository
public class BillQueries {
  private static final String ACCOUNT_SCOPE =
      "u.community_id = :community AND (:admin OR " + residentScope(":actor", ":permission") + ")";

  // Calls supply only fixed SQL aliases, parameters or literals. The utility account is aliased u.
  static String residentScope(String account, String permission) {
    return """
        EXISTS (
          SELECT 1
          FROM household_utility hu JOIN household h ON h.id = hu.household_id
          WHERE hu.utility_account_id = u.id AND h.community_id = u.community_id
            AND h.archived_at IS NULL
            AND (h.owner_account_id = %1$s OR EXISTS (
              SELECT 1 FROM family_grant g
              WHERE g.household_id = h.id AND g.utility_account_id = u.id
                AND g.grantee_account_id = %1$s AND g.area = 'UTILITY'
                AND g.action = %2$s AND g.revoked_at IS NULL
            ))
        )
      """
        .formatted(account, permission);
  }

  static final String STATUS =
      """
      CASE
        WHEN p.decision IS NOT NULL THEN p.decision
        WHEN p.id IS NOT NULL THEN 'PENDING'
        WHEN v.needs_recheck THEN 'RECHECK'
        ELSE 'WAITING'
      END AS status
      """;
  static final String CURRENT_VERSION_DETAILS =
      """
      LATERAL (
        SELECT * FROM utility_bill_version WHERE bill_id = b.id
        ORDER BY version_no DESC LIMIT 1
      ) v ON true
      LEFT JOIN LATERAL (
        SELECT * FROM utility_payment_feedback WHERE bill_id = b.id AND version_no = v.version_no
        ORDER BY id DESC LIMIT 1
      ) p ON true
      """;
  static final String JOIN_CURRENT_VERSION =
      "FROM utility_bill b JOIN utility_account u ON u.id = b.utility_account_id JOIN "
          + CURRENT_VERSION_DETAILS;
  private static final String CURRENT_BILL =
      """
      SELECT b.id, b.utility_account_id, u.kind, u.account_number, u.address, b.period_start, b.period_end,
             v.version_no, v.due_date, v.amount_due, v.sample, %s,
             p.id AS latest_feedback,
             COALESCE(p.reviewed_at, p.submitted_at, v.recorded_at) AS updated_at,
             (NOT :admin AND %s) AS feedback_allowed
      """
              .formatted(STATUS, residentScope(":actor", "'PAYMENT_FEEDBACK'"))
          + JOIN_CURRENT_VERSION
          + " WHERE ";

  private final JdbcClient jdbc;

  BillQueries(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  List<Utility> accounts(Actor actor) {
    return scoped(
            "SELECT u.id, u.kind, u.account_number, u.address FROM utility_account u WHERE "
                + ACCOUNT_SCOPE
                + " ORDER BY u.kind, u.account_number",
            actor,
            Action.VIEW_BILL)
        .query(Utility.class)
        .list();
  }

  Utility batchAccount(long id, Actor actor, boolean lock) {
    actor.requireRole(Role.ADMIN);
    return scoped(
            "SELECT u.id, u.kind, u.account_number, u.address FROM utility_account u WHERE u.id=:id AND "
                + ACCOUNT_SCOPE
                + (lock ? " FOR UPDATE OF u" : ""),
            actor,
            Action.VIEW_BILL)
        .param("id", id)
        .query(Utility.class)
        .optional()
        .orElseThrow(BillQueries::notFound);
  }

  void requireAccount(long id, Actor actor) {
    scoped(
            "SELECT u.id FROM utility_account u WHERE u.id = :id AND " + ACCOUNT_SCOPE,
            actor,
            Action.VIEW_BILL)
        .param("id", id)
        .query(Long.class)
        .optional()
        .orElseThrow(BillQueries::notFound);
  }

  @org.springframework.transaction.annotation.Transactional(
      readOnly = true,
      isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  BusinessList.Page<Summary> list(Filter filter, BusinessList.Request browse, Actor actor) {
    return list(filter, browse, actor, false);
  }

  public BusinessList.Page<Summary> list(
      Filter filter, BusinessList.Request browse, Actor actor, boolean feedbackOnly) {
    if (feedbackOnly) actor.requireRole(Role.RESIDENT);
    var month = filter.month();
    var sql = CURRENT_BILL + ACCOUNT_SCOPE;
    return BusinessList.read(
        statement ->
            scoped(statement, actor, Action.VIEW_BILL)
                .param("kind", filter.kind() == null ? null : filter.kind().name(), Types.VARCHAR)
                .param("account", filter.accountId(), Types.BIGINT)
                .param("start", month == null ? null : month.atDay(1), Types.DATE)
                .param("end", month == null ? null : month.atEndOfMonth(), Types.DATE)
                .param(
                    "status",
                    filter.status() == null ? null : filter.status().name(),
                    Types.VARCHAR),
        sql,
        "(:kind IS NULL OR kind=:kind) AND (:account IS NULL OR utility_account_id=:account)"
            + " AND (:start IS NULL OR period_end>=:start) AND (:end IS NULL OR period_start<=:end)"
            + " AND (:status IS NULL OR status=:status)"
            + (feedbackOnly
                ? " AND feedback_allowed AND status IN ('WAITING','RETURNED','RECHECK')"
                : ""),
        new BusinessList.Fields(
            "concat(id,' ',account_number,' ',address)",
            "period_start",
            "账期开始日期",
            null,
            List.of(),
            actor.role() == Role.ADMIN
                ? "status='PENDING'"
                : "status IN ('WAITING','RETURNED','RECHECK')",
            "period_start DESC,id DESC",
            "搜索账单编号、户号或地址"),
        browse,
        Summary.class);
  }

  @org.springframework.transaction.annotation.Transactional(readOnly = true)
  public long pendingReviews(Actor actor) {
    actor.requireRole(Role.ADMIN);
    return list(
            new Filter(null, null, null, BillTypes.Status.PENDING),
            new BusinessList.Request(null, null, null, null, null, 1, 1),
            actor)
        .matches();
  }

  public record WorkbenchBill(long id, String label, String context) {}

  public BusinessList.Page<WorkbenchBill> workbenchQueue(BusinessList.Request browse, Actor actor) {
    boolean resident = actor.role() == Role.RESIDENT;
    if (!resident) actor.requireRole(Role.ADMIN);
    var page =
        list(
            new Filter(null, null, null, resident ? null : BillTypes.Status.PENDING),
            browse,
            actor,
            resident);
    return new BusinessList.Page<>(
        page.entries().stream()
            .map(
                row ->
                    new WorkbenchBill(
                        row.id(),
                        row.kind().label,
                        row.status().label
                            + (row.dueDate() == null ? "" : " · 截止 " + row.dueDate())))
            .toList(),
        page.total(),
        page.matches(),
        page.pending(),
        page.page(),
        page.size(),
        page.lastPage(),
        page.request(),
        page.fields());
  }

  public record PaymentWork(long total, Long singleId, LocalDate deadline) {}

  public PaymentWork paymentWork(Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return scoped(
            "SELECT count(*) AS total,min(id) AS single_id,min(due_date) AS deadline FROM ("
                + CURRENT_BILL
                + ACCOUNT_SCOPE
                + ") bills WHERE feedback_allowed AND status IN ('WAITING','RETURNED','RECHECK')",
            actor,
            Action.VIEW_BILL)
        .query(PaymentWork.class)
        .single();
  }

  public record Identifier(long id, UtilityKind kind, String accountNumber) {}

  public List<Identifier> findAccounts(String accountNumber, Actor actor) {
    return scoped(
            "SELECT u.id,u.kind,u.account_number FROM utility_account u WHERE "
                + ACCOUNT_SCOPE
                + " AND u.account_number=:number ORDER BY u.kind,u.id LIMIT 10",
            actor,
            Action.VIEW_BILL)
        .param("number", accountNumber)
        .query(Identifier.class)
        .list();
  }

  public List<Identifier> findExact(String accountNumber, Long id, int page, Actor actor) {
    return scoped(
            "SELECT b.id,u.kind,u.account_number "
                + JOIN_CURRENT_VERSION
                + " WHERE "
                + ACCOUNT_SCOPE
                + " AND (u.account_number = :number OR b.id = :id)"
                + " ORDER BY b.period_start DESC, b.id DESC LIMIT 11 OFFSET :offset",
            actor,
            Action.VIEW_BILL)
        .param("number", accountNumber)
        .param("id", id, Types.BIGINT)
        .param("offset", (page - 1) * 10)
        .query(Identifier.class)
        .list();
  }

  Summary current(long id, Actor actor) {
    return scoped(CURRENT_BILL + ACCOUNT_SCOPE + " AND b.id = :id", actor, Action.VIEW_BILL)
        .param("id", id)
        .query(Summary.class)
        .optional()
        .orElseThrow(BillQueries::notFound);
  }

  private record DueDate(
      long id,
      long utilityId,
      UtilityKind kind,
      String accountNumber,
      LocalDate dueDate,
      BillTypes.Status status) {
    CalendarEntry entry() {
      String next =
          switch (status) {
            case WAITING -> "缴费后可在账单详情提交反馈";
            case PENDING -> "等待社区核对";
            case RETURNED -> "等待补充缴费反馈";
            case RECHECK -> "按更正版本补充反馈";
            case CONFIRMED -> "";
          };
      return new CalendarEntry(
          CalendarEntry.Category.BILL,
          id,
          kind.label + "截止",
          new CalendarEntry.Subject("utility-" + utilityId, accountNumber),
          status.label,
          com.community.portal.web.PortalView.classify("bill", status.name()),
          next,
          dueDate.atStartOfDay(),
          null);
    }
  }

  List<CalendarEntry> calendarEntries(CalendarMonth month, Actor resident) {
    return scoped(
            "SELECT b.id, u.id AS utility_id, u.kind, u.account_number, v.due_date, "
                + STATUS
                + JOIN_CURRENT_VERSION
                + " WHERE "
                + ACCOUNT_SCOPE
                + " AND v.due_date >= :start AND v.due_date < :end",
            resident,
            Action.VIEW_BILL)
        .param("start", month.firstDay())
        .param("end", month.nextMonthFirstDay())
        .query(DueDate.class)
        .list()
        .stream()
        .map(DueDate::entry)
        .toList();
  }

  void lock(long id, Actor actor) {
    scoped(
            """
            SELECT b.id FROM utility_bill b JOIN utility_account u ON u.id = b.utility_account_id
            WHERE b.id = :id AND
            """
                + ACCOUNT_SCOPE
                + " FOR UPDATE OF b",
            actor,
            Action.VIEW_BILL)
        .param("id", id)
        .query(Long.class)
        .optional()
        .orElseThrow(BillQueries::notFound);
  }

  boolean canFeedback(long id, Actor actor) {
    if (actor.role() != Role.RESIDENT) {
      return false;
    }
    return scoped(
            """
            SELECT b.id FROM utility_bill b JOIN utility_account u ON u.id = b.utility_account_id
            WHERE b.id = :id AND
            """
                + ACCOUNT_SCOPE,
            actor,
            Action.PAYMENT_FEEDBACK)
        .param("id", id)
        .query(Long.class)
        .optional()
        .isPresent();
  }

  List<Version> versions(long id) {
    return jdbc.sql(
            """
            SELECT v.version_no, v.amount_due, v.due_date, v.source, v.sample, v.correction_reason,
                   a.display_name AS recorder, v.recorded_at
            FROM utility_bill_version v JOIN portal_account a ON a.id = v.recorded_by
            WHERE v.bill_id = :id ORDER BY v.version_no DESC
            """)
        .param("id", id)
        .query(Version.class)
        .list();
  }

  List<Feedback> feedback(long id) {
    return jdbc.sql(
            """
            SELECT p.id, p.version_no, p.paid_at, p.reported_amount, p.note, p.receipt_key,
                   a.display_name AS submitter, p.submitted_at, p.decision, p.review_basis,
                   r.display_name AS reviewer, p.reviewed_at
            FROM utility_payment_feedback p JOIN portal_account a ON a.id = p.submitted_by
            LEFT JOIN portal_account r ON r.id = p.reviewed_by
            WHERE p.bill_id = :id ORDER BY p.id DESC
            """)
        .param("id", id)
        .query(Feedback.class)
        .list();
  }

  List<Issue> issues(long id) {
    return jdbc.sql(
            """
            SELECT i.id, i.version_no, i.note, a.display_name AS reporter, i.reported_at, c.id AS incident_id
            FROM utility_bill_issue i JOIN portal_account a ON a.id = i.reported_by
            LEFT JOIN incident_case c ON c.utility_bill_issue_id = i.id
            WHERE i.bill_id = :id ORDER BY i.id DESC
            """)
        .param("id", id)
        .query(Issue.class)
        .list();
  }

  Receipt receipt(long id, long feedback, Actor actor) {
    return scoped(
            """
            SELECT p.receipt_key AS key, p.receipt_type AS media_type
            FROM utility_payment_feedback p JOIN utility_bill b ON b.id = p.bill_id
            JOIN utility_account u ON u.id = b.utility_account_id
            WHERE b.id = :id AND p.id = :feedback AND p.receipt_key IS NOT NULL AND
            """
                + ACCOUNT_SCOPE,
            actor,
            Action.VIEW_BILL)
        .param("id", id)
        .param("feedback", feedback)
        .query(Receipt.class)
        .optional()
        .orElseThrow(BillQueries::notFound);
  }

  private JdbcClient.StatementSpec scoped(String sql, Actor actor, Action permission) {
    boolean admin = actor.role() == Role.ADMIN;
    if (!admin) {
      actor.requireRole(Role.RESIDENT);
    }
    return jdbc.sql(sql)
        .param("community", actor.communityId())
        .param("actor", actor.accountId())
        .param("admin", admin)
        .param("permission", permission.name());
  }

  private static ResponseStatusException notFound() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到可访问的户号、账单或凭证。");
  }
}
