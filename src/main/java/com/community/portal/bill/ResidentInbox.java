package com.community.portal.bill;

import com.community.portal.bill.BillTypes.Status;
import com.community.portal.household.FamilyPermission.UtilityKind;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.repair.RepairHandoffs;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

@Repository
public class ResidentInbox {
  private static final String SOURCE_LINK =
      """
      LEFT JOIN utility_bill b ON b.id = m.bill_id
      LEFT JOIN utility_manual_reminder n ON n.id = m.manual_reminder_id
      LEFT JOIN utility_account u ON u.id = COALESCE(b.utility_account_id, n.utility_account_id)
      LEFT JOIN meal_substitution ms ON ms.id = m.meal_substitution_id
      LEFT JOIN meal_order mo ON mo.id = ms.order_id
      LEFT JOIN household mh ON mh.id = mo.household_id
      LEFT JOIN repair_assignment ha ON ha.id = m.repair_assignment_id
      LEFT JOIN repair_order ho ON ho.id = ha.order_id
      """;

  private static String mealGrant(String action) {
    return """
      EXISTS (SELECT 1 FROM family_grant g WHERE g.household_id = mo.household_id AND g.item_id = mo.diner_id
        AND g.grantee_account_id = :actor AND g.area = 'MEAL' AND g.action = '%s'
        AND g.revoked_at IS NULL)
      """
        .formatted(action);
  }

  private static final String INBOX_FROM =
      " FROM portal_message m "
          + SOURCE_LINK
          + """
      JOIN portal_account a ON a.id = m.recipient_id AND a.account_status = 'ENABLED'
      JOIN community_role r ON r.account_id = a.id AND r.role = 'RESIDENT'
        AND r.community_id = COALESCE(u.community_id, mo.community_id, ho.community_id)
      """;
  private static final String INBOX_SCOPE =
      "m.recipient_id = :actor AND ((u.community_id = :community AND "
          + BillQueries.residentScope(":actor", "'RECEIVE_BILL'")
          + ") OR (mo.community_id = :community AND (mo.created_by = :actor OR "
          + mealGrant("RECEIVE_ALERT")
          + ")) OR (ho.community_id = :community AND "
          + RepairHandoffs.residentScope("ho.id", ":actor")
          + "))";
  private static final String SELECT_MESSAGE =
      """
      SELECT m.id, m.bill_id, m.manual_reminder_id, n.category AS manual_category, u.id AS utility_id,
             m.scheduled_for, m.generated_at, m.delivered_at, m.read_at, m.invalidated_at,
             u.kind, u.account_number, b.period_start, b.period_end, v.due_date, v.amount_due,
             COALESCE(v.sample, false) AS sample, %s,
             (b.id IS NOT NULL AND m.invalidated_at IS NULL AND %s) AS can_view_bill,
             m.meal_substitution_id,
             CASE WHEN mh.owner_account_id = :actor OR %s THEN mo.id END AS meal_order_id,
             ho.id AS repair_order_id, COALESCE(ho.facility_id IS NOT NULL, false) AS public_repair
      """
              .formatted(
                  BillQueries.STATUS,
                  BillQueries.residentScope(":actor", "'VIEW_BILL'"),
                  mealGrant("VIEW_RECORD"))
          + INBOX_FROM
          + " LEFT JOIN "
          + BillQueries.CURRENT_VERSION_DETAILS
          + " WHERE "
          + INBOX_SCOPE;

  public enum Filter {
    ALL("全部"),
    UNREAD("未读"),
    READ("已读");

    public final String label;

    Filter(String label) {
      this.label = label;
    }
  }

  public record Message(
      long id,
      Long billId,
      Long manualReminderId,
      ManualUtilityReminders.Category manualCategory,
      Long utilityId,
      LocalDate scheduledFor,
      OffsetDateTime generatedAt,
      OffsetDateTime deliveredAt,
      OffsetDateTime readAt,
      OffsetDateTime invalidatedAt,
      UtilityKind kind,
      String accountNumber,
      LocalDate periodStart,
      LocalDate periodEnd,
      LocalDate dueDate,
      BigDecimal amountDue,
      boolean sample,
      Status status,
      boolean canViewBill,
      Long mealSubstitutionId,
      Long mealOrderId,
      Long repairOrderId,
      boolean publicRepair) {

    public boolean expired() {
      return invalidatedAt != null;
    }

    public boolean unread() {
      return !expired() && readAt == null;
    }

    public boolean repair() {
      return repairOrderId != null;
    }

    public String title() {
      if (repair()) {
        return "报修便民任务交接提醒";
      }
      if (meal()) {
        return "助餐菜品替换提醒";
      }
      if (manual()) {
        return "社区人工提醒 · " + manualCategory.label;
      }
      return expired() ? "水电账单到期提醒（已失效）" : kind.label + "账单到期提醒";
    }

    public boolean meal() {
      return mealSubstitutionId != null;
    }

    public boolean manual() {
      return manualReminderId != null;
    }

    public boolean overdue(LocalDate today) {
      return !expired() && status != Status.CONFIRMED && dueDate.isBefore(today);
    }
  }

  private final JdbcClient jdbc;

  ResidentInbox(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public long unreadCount(Actor actor) {
    return scoped(
            "SELECT COUNT(*) "
                + INBOX_FROM
                + " WHERE "
                + INBOX_SCOPE
                + " AND m.invalidated_at IS NULL AND m.read_at IS NULL",
            actor)
        .query(Long.class)
        .single();
  }

  List<Message> list(Filter filter, Actor actor) {
    String condition =
        switch (filter) {
          case ALL -> "";
          case UNREAD -> " AND m.invalidated_at IS NULL AND m.read_at IS NULL";
          case READ -> " AND m.read_at IS NOT NULL";
        };
    return scoped(SELECT_MESSAGE + condition + " ORDER BY m.delivered_at DESC, m.id DESC", actor)
        .query(Message.class)
        .list();
  }

  Message detail(long id, Actor actor) {
    return scoped(SELECT_MESSAGE + " AND m.id = :id", actor)
        .param("id", id)
        .query(Message.class)
        .optional()
        .orElseThrow(ResidentInbox::notFound);
  }

  void markRead(long id, Actor actor) {
    int changed =
        scoped(
                """
                UPDATE portal_message m SET read_at = COALESCE(m.read_at, clock_timestamp())
                WHERE m.id = (
                  SELECT m.id
                """
                    + INBOX_FROM
                    + " WHERE m.id = :id AND m.invalidated_at IS NULL AND "
                    + INBOX_SCOPE
                    + ") AND m.invalidated_at IS NULL",
                actor)
            .param("id", id)
            .update();
    if (changed != 1) {
      throw notFound();
    }
  }

  private JdbcClient.StatementSpec scoped(String sql, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return jdbc.sql(sql).param("actor", actor.accountId()).param("community", actor.communityId());
  }

  static ResponseStatusException notFound() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到可操作的站内消息。");
  }
}
