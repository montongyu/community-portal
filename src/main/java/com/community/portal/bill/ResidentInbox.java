package com.community.portal.bill;

import com.community.portal.bill.BillTypes.Status;
import com.community.portal.household.FamilyPermission.UtilityKind;
import com.community.portal.identity.Actor;
import com.community.portal.repair.RepairHandoffs;
import com.community.portal.web.BusinessList;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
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
      LEFT JOIN service_notice sn ON sn.id = m.service_notice_id
      LEFT JOIN service_notice_source ss ON ss.origin_id = sn.origin_id AND ss.kind = sn.kind
      LEFT JOIN repair_quote nq ON sn.kind = 'REPAIR_QUOTE' AND nq.id = sn.origin_id
      LEFT JOIN pet_reschedule nr ON sn.kind = 'PET_RESCHEDULE' AND nr.id = sn.origin_id
      LEFT JOIN pet_event ne ON sn.kind = 'PET_CANCEL' AND ne.id = sn.origin_id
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
      JOIN community_role r ON r.account_id = a.id AND r.id = :membership
        AND r.community_id = COALESCE(m.event_community_id, u.community_id, mo.community_id,
          ho.community_id, sn.community_id)
      """;
  private static final String INBOX_SCOPE =
      "m.recipient_id = :actor AND (m.event_community_id = :community OR (r.role = 'RESIDENT' AND ((u.community_id = :community AND "
          + BillQueries.residentScope(":actor", "'RECEIVE_BILL'")
          + ") OR (mo.community_id = :community AND (mo.created_by = :actor OR "
          + mealGrant("RECEIVE_ALERT")
          + ")) OR (ho.community_id = :community AND "
          + RepairHandoffs.residentScope("ho.id", ":actor")
          + ") OR (sn.community_id = :community AND "
          + ServiceNoticePolicy.visible("sn", ":actor")
          + "))))";
  private static final String LIVE =
      "m.invalidated_at IS NULL AND (sn.id IS NULL OR ss.origin_id IS NOT NULL)";
  private static final String SELECT_MESSAGE =
      """
      SELECT m.id, m.bill_id, m.bill_version, m.manual_reminder_id, n.category AS manual_category, u.id AS utility_id,
             m.scheduled_for, m.generated_at, m.delivered_at, m.read_at,
             CASE WHEN sn.id IS NOT NULL AND ss.origin_id IS NULL
               THEN COALESCE(m.invalidated_at, CURRENT_TIMESTAMP) ELSE m.invalidated_at END AS invalidated_at,
             u.kind, u.account_number, b.period_start, b.period_end, v.due_date, v.amount_due,
             COALESCE(v.sample, false) AS sample, %s,
             (b.id IS NOT NULL AND %s) AS can_view_bill,
             m.meal_substitution_id,
             CASE WHEN mh.owner_account_id = :actor OR %s THEN mo.id END AS meal_order_id,
             ho.id AS repair_order_id, COALESCE(ho.service_category IN ('LIGHTING','DRAINAGE'), false) AS public_repair,
             sn.kind AS service_kind, COALESCE(ss.cancelled, false) AS service_cancelled,
             CASE WHEN sn.id IS NOT NULL AND %s THEN
               CASE sn.kind
                 WHEN 'FOLLOW_UP' THEN '/resident/incidents/' || ss.incident_id
                 WHEN 'REPAIR_QUOTE' THEN '/resident/repairs/' || COALESCE(ss.repair_id, nq.order_id) || '#quote-' || sn.origin_id
                 WHEN 'RECURRING_CHANGE' THEN '/resident/plans/' || ss.plan_id || '#occurrence-' || ss.occurrence_date
                 WHEN 'PET_RESCHEDULE' THEN '/resident/pets/' || COALESCE(ss.pet_id, nr.task_id)
                 WHEN 'PET_CANCEL' THEN '/resident/pets/' || COALESCE(ss.pet_id, ne.task_id) END
               END AS service_url, m.event_title, m.event_url,
             COALESCE(m.event_key, CASE WHEN sn.id IS NOT NULL THEN sn.kind || ':' || sn.origin_id END) AS progress_key
      """
              .formatted(
                  BillQueries.STATUS,
                  BillQueries.residentScope(":actor", "'VIEW_BILL'"),
                  mealGrant("VIEW_RECORD"),
                  ServiceNoticePolicy.viewScope("sn", ":actor"))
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
      Integer billVersion,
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
      boolean publicRepair,
      ServiceNoticePolicy.Kind serviceKind,
      boolean serviceCancelled,
      String serviceUrl,
      String eventTitle,
      String eventUrl,
      String progressKey) {

    public boolean business() {
      return eventTitle != null;
    }

    public String summary() {
      if (business()) return "业务状态有更新，请查看详情。";
      if (manual()) return "社区发送了一条水电事项提醒。";
      if (repair()) return "工单处理人员有调整。";
      if (meal()) return "餐厅提出了菜品替换。";
      if (service()) return "相关服务有更新。";
      return "请核对账期及截止日期。";
    }

    public boolean expired() {
      return invalidatedAt != null;
    }

    public boolean unread() {
      return !expired() && readAt == null;
    }

    public boolean repair() {
      return repairOrderId != null;
    }

    public boolean service() {
      return serviceKind != null;
    }

    public String title() {
      if (business()) return eventTitle;
      if (service()) {
        if (expired()) {
          return "业务通知（已失效）";
        }
        return serviceCancelled && serviceKind == ServiceNoticePolicy.Kind.RECURRING_CHANGE
            ? "周期预约已取消或暂停"
            : serviceKind.label;
      }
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
  private final ZoneId zone;

  ResidentInbox(JdbcClient jdbc, ZoneId zone) {
    this.jdbc = jdbc;
    this.zone = zone;
  }

  public long unreadCount(Actor actor) {
    return scoped(
            "SELECT COUNT(*) "
                + INBOX_FROM
                + " WHERE "
                + INBOX_SCOPE
                + " AND "
                + LIVE
                + " AND m.read_at IS NULL",
            actor)
        .query(Long.class)
        .single();
  }

  @org.springframework.transaction.annotation.Transactional(
      readOnly = true,
      isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  BusinessList.Page<Message> list(Filter filter, BusinessList.Request browse, Actor actor) {
    return list(filter, browse, actor, false);
  }

  @org.springframework.transaction.annotation.Transactional(
      readOnly = true,
      isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  BusinessList.Page<Message> list(
      Filter filter, BusinessList.Request browse, Actor actor, boolean repairOnly) {
    String condition =
        switch (filter) {
          case ALL -> null;
          case UNREAD -> "invalidated_at IS NULL AND read_at IS NULL";
          case READ -> "read_at IS NOT NULL";
        };
    if (repairOnly) {
      String repairSource =
          """
        (event_url ~ '^/resident/repairs/[0-9]+(/public)?$'
         OR repair_order_id IS NOT NULL OR service_kind = 'REPAIR_QUOTE')
        """;
      condition = condition == null ? repairSource : condition + " AND " + repairSource;
    }
    return BusinessList.read(
        sql -> scoped(sql, actor).param("browseZone", zone.getId()),
        SELECT_MESSAGE,
        condition,
        new BusinessList.Fields(
            """
            concat(id,' ',coalesce(event_title,CASE
              WHEN meal_substitution_id IS NOT NULL THEN '助餐菜品替换提醒'
              WHEN repair_order_id IS NOT NULL THEN '报修便民任务交接提醒'
              WHEN manual_reminder_id IS NOT NULL THEN '社区人工提醒'
              WHEN service_kind='REPAIR_QUOTE' THEN '便民服务费用待确认'
              WHEN service_kind='PET_RESCHEDULE' THEN '宠物照护改约已生效'
              WHEN service_kind='PET_CANCEL' THEN '宠物照护已取消'
              WHEN service_kind='RECURRING_CHANGE' THEN '周期预约已更新'
              WHEN service_kind='FOLLOW_UP' THEN '服务异常待跟进'
              WHEN kind='WATER' THEN '水费账单到期提醒' ELSE '电费账单到期提醒' END))
            """,
            "timezone(:browseZone,delivered_at)::date",
            "入站日期",
            null,
            List.of(),
            "invalidated_at IS NULL AND read_at IS NULL",
            "delivered_at DESC,id DESC",
            "搜索消息标题、编号或摘要"),
        browse,
        Message.class);
  }

  Message detail(long id, Actor actor) {
    return scoped(SELECT_MESSAGE + " AND m.id = :id", actor)
        .param("id", id)
        .query(Message.class)
        .optional()
        .orElseThrow(ResidentInbox::notFound);
  }

  OffsetDateTime markRead(long id, Actor actor) {
    return scoped(
            """
                UPDATE portal_message m SET read_at = COALESCE(m.read_at, clock_timestamp())
                WHERE m.id = (
                  SELECT m.id
                """
                + INBOX_FROM
                + " WHERE m.id = :id AND "
                + LIVE
                + " AND "
                + INBOX_SCOPE
                + ") AND m.invalidated_at IS NULL RETURNING m.read_at",
            actor)
        .param("id", id)
        .query(OffsetDateTime.class)
        .optional()
        .orElseThrow(ResidentInbox::notFound);
  }

  void markAllRead(Actor actor) {
    scoped(
            "UPDATE portal_message SET read_at = clock_timestamp() WHERE id IN (SELECT m.id "
                + INBOX_FROM
                + " WHERE "
                + INBOX_SCOPE
                + " AND "
                + LIVE
                + " AND m.read_at IS NULL)"
                + " AND read_at IS NULL AND invalidated_at IS NULL",
            actor)
        .update();
  }

  private JdbcClient.StatementSpec scoped(String sql, Actor actor) {
    if (actor == null) throw notFound();
    return jdbc.sql(sql)
        .param("actor", actor.accountId())
        .param("community", actor.communityId())
        .param("membership", actor.membershipId());
  }

  static ResponseStatusException notFound() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到可操作的站内消息。");
  }
}
