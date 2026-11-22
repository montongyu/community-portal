package com.community.portal.household;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.FormText;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class FamilyHandoffs {
  public enum Kind {
    MEAL("助餐", "/resident/meals/orders/", "/admin/incidents/origins/MEAL/"),
    PET("宠物照护", "/resident/pets/", "/admin/incidents/origins/PET/"),
    REPAIR("便民工单", "/resident/repairs/", "/admin/repairs/"),
    PLAN("周期计划", "/resident/plans/", null),
    BILL("水电账单", "/resident/bills/", "/admin/bills/");

    public final String label;
    private final String residentPrefix;
    private final String adminPrefix;

    Kind(String label, String residentPrefix, String adminPrefix) {
      this.label = label;
      this.residentPrefix = residentPrefix;
      this.adminPrefix = adminPrefix;
    }

    public String url(long id, boolean admin) {
      String prefix = admin ? adminPrefix : residentPrefix;
      return prefix == null ? null : prefix + id;
    }
  }

  public record Item(
      long id,
      long householdId,
      String household,
      long originalId,
      Kind kind,
      String todo,
      String previous,
      String receiver,
      String revokedAction,
      OffsetDateTime createdAt,
      Long claimedBy,
      String claimant,
      OffsetDateTime claimedAt,
      String finisher,
      OffsetDateTime completedAt,
      String result) {}

  private static final String IMPACT =
      """
      WITH revoked AS (
        SELECT g.*,h.owner_account_id,h.archived_at FROM family_grant g JOIN household h ON h.id = g.household_id
        WHERE g.id = :grant AND g.household_id = :household AND g.revoked_at IS NOT NULL
          AND EXISTS (SELECT 1 FROM portal_account a WHERE a.id = g.grantee_account_id AND a.account_status = 'ENABLED')
      ), current_rights AS (
        SELECT other.action FROM family_grant other JOIN revoked g ON other.household_id = g.household_id
          AND other.grantee_account_id = g.grantee_account_id AND other.area = g.area
          AND other.item_id IS NOT DISTINCT FROM g.item_id
          AND other.utility_account_id IS NOT DISTINCT FROM g.utility_account_id
        WHERE other.revoked_at IS NULL
      ), affected AS (
        SELECT 'MEAL' AS kind,o.id AS original_id,
          CASE WHEN EXISTS (SELECT 1 FROM meal_substitution sub WHERE sub.order_id=o.id AND sub.decision='PENDING')
            THEN '处理原预约待确认的菜品替换。'
            WHEN o.status='DELIVERED' THEN '进入原订单核对送达并确认收餐。'
            ELSE '核对预约联系人及领取或送餐安排。' END AS todo, 1 AS priority
        FROM revoked g JOIN meal_order o ON o.household_id = g.household_id AND o.diner_id = g.item_id
        WHERE g.area = 'MEAL' AND o.created_by = g.grantee_account_id
          AND o.status NOT IN ('ARRIVED','DINED','CONFIRMED','CANCELLED')
          AND g.action IN ('CREATE_SERVICE','CONFIRM','CONTACT')
          AND NOT EXISTS (SELECT 1 FROM current_rights
            WHERE action = g.action OR (g.action = 'CREATE_SERVICE' AND action = 'CONFIRM'))
        UNION ALL
        SELECT 'PET',t.id,'原代理提出的单次改约待处理。复核新的约定；需要时撤回原提案、重新提出。',0
        FROM revoked g JOIN pet_task t ON t.household_id = g.household_id AND t.pet_id = g.item_id
          JOIN pet_reschedule q ON q.task_id = t.id
        WHERE g.area = 'PET_CARE' AND g.action = 'RESCHEDULE' AND q.decision IS NULL
          AND q.proposer_id = g.grantee_account_id AND t.state = 'CONFIRMED'
          AND NOT EXISTS (SELECT 1 FROM current_rights WHERE action = 'RESCHEDULE')
        UNION ALL
        SELECT 'PET',t.id,CASE WHEN t.state='LEFT' THEN '核对原照护回执并办理验收。'
          ELSE '核对后续照护联系人和约定，保留原到访状态。' END,1
        FROM revoked g JOIN pet_task t ON t.household_id = g.household_id AND t.pet_id = g.item_id
        WHERE g.area = 'PET_CARE' AND t.publisher_id = g.grantee_account_id
          AND t.state NOT IN ('VERIFIED','TERMINATED')
          AND g.action IN ('CREATE_SERVICE','CONFIRM','CONTACT')
          AND NOT EXISTS (SELECT 1 FROM current_rights
            WHERE action = g.action OR (g.action = 'CREATE_SERVICE' AND action = 'CONFIRM'))
        UNION ALL
        SELECT 'REPAIR',r.id,CASE WHEN EXISTS (SELECT 1 FROM repair_quote q WHERE q.order_id=r.id AND q.decision IS NULL)
          THEN '打开原报价，按服务规则确认或拒绝费用。'
          WHEN r.status='AWAITING_INSPECTION' THEN '核对原便民工单的处理结果并办理验收。'
          ELSE '核对便民服务联系人和目前安排。' END,1
        FROM revoked g JOIN repair_booking b ON b.household_id = g.household_id AND b.item_id = g.item_id
          JOIN repair_order r ON r.id = b.order_id
        WHERE g.area = 'CONVENIENCE' AND r.reporter_account_id = g.grantee_account_id AND r.status <> 'COMPLETED'
          AND g.action IN ('CREATE_SERVICE','CONFIRM','CONTACT')
          AND NOT EXISTS (SELECT 1 FROM current_rights
            WHERE action = g.action OR (g.action = 'CREATE_SERVICE' AND action = 'CONFIRM'))
        UNION ALL
        SELECT 'PLAN',p.id,'复核原代理发起的周期变更；已确认事项按原服务变更流程处理。',0
        FROM revoked g JOIN recurring_plan p ON p.household_id = g.household_id AND p.item_id = g.item_id
          JOIN recurring_occurrence o ON o.plan_id = p.id JOIN recurring_change change ON change.occurrence_id = o.id
        WHERE g.area = CASE WHEN p.kind = 'PET' THEN 'PET_CARE' ELSE 'MEAL' END
          AND g.action = CASE WHEN change.kind = 'RESCHEDULE' THEN 'RESCHEDULE' ELSE 'CANCEL' END
          AND change.requested_by = g.grantee_account_id AND change.decision = 'PENDING'
          AND o.state NOT IN ('CANCELLED','PAUSED')
          AND NOT EXISTS (SELECT 1 FROM current_rights WHERE action = g.action)
        UNION ALL
        SELECT 'PLAN',p.id,'接手周期计划生成和家庭联系人，核对近期发生。',1
        FROM revoked g JOIN recurring_plan p ON p.household_id = g.household_id AND p.item_id = g.item_id
          JOIN LATERAL (
            SELECT v.ends_on FROM recurring_plan_version v WHERE v.plan_id = p.id ORDER BY v.id DESC LIMIT 1
          ) latest ON latest.ends_on >= :today
        WHERE g.archived_at IS NULL AND g.action = 'CREATE_SERVICE' AND p.created_by = g.grantee_account_id
          AND g.area = CASE WHEN p.kind = 'PET' THEN 'PET_CARE' ELSE 'MEAL' END
          AND NOT EXISTS (SELECT 1 FROM current_rights WHERE action = 'CREATE_SERVICE')
        UNION ALL
        SELECT 'BILL',b.id,'关注原缴费反馈，社区按既有核对流程处理；处理结果持续可查。',1
        FROM revoked g JOIN utility_bill b ON b.utility_account_id = g.utility_account_id
          JOIN utility_payment_feedback f ON f.bill_id = b.id
        WHERE g.area = 'UTILITY' AND g.action = 'PAYMENT_FEEDBACK' AND f.submitted_by = g.grantee_account_id
          AND f.decision IS NULL AND f.version_no = (SELECT max(v.version_no) FROM utility_bill_version v WHERE v.bill_id = b.id)
          AND NOT EXISTS (SELECT 1 FROM current_rights WHERE action = 'PAYMENT_FEEDBACK')
      )
      INSERT INTO family_service_handoff (household_id,grant_id,previous_id,receiver_id,kind,original_id,todo)
      SELECT DISTINCT ON (a.kind,a.original_id) g.household_id,g.id,g.grantee_account_id,
        g.owner_account_id,a.kind,a.original_id,a.todo
      FROM revoked g CROSS JOIN affected a ORDER BY a.kind,a.original_id,a.priority
      ON CONFLICT DO NOTHING
      """;

  private static final String ITEMS =
      """
      SELECT f.id,f.household_id,h.name AS household,f.original_id,f.kind,f.todo,a.display_name AS previous,
        CASE WHEN h.archived_at IS NOT NULL AND f.kind = 'BILL' THEN '社区管理员'
             ELSE receiver.display_name END AS receiver,
        g.action AS revoked_action,f.created_at,f.claimed_by,
        claimant.display_name AS claimant,f.claimed_at,finisher.display_name AS finisher,f.completed_at,f.result
      FROM family_service_handoff f JOIN household h ON h.id=f.household_id
        JOIN family_grant g ON g.id=f.grant_id JOIN portal_account a ON a.id=f.previous_id
        JOIN portal_account receiver ON receiver.id=f.receiver_id
        LEFT JOIN portal_account claimant ON claimant.id=f.claimed_by
        LEFT JOIN portal_account finisher ON finisher.id=f.completed_by
      WHERE h.community_id = :community
        AND (:admin OR (h.archived_at IS NULL AND h.owner_account_id = :actor))
      """;
  private final JdbcClient jdbc;
  private final ZoneId zone;

  FamilyHandoffs(JdbcClient jdbc, ZoneId zone) {
    this.jdbc = jdbc;
    this.zone = zone;
  }

  void recordRevocation(long household, long grant) {
    jdbc.sql(IMPACT)
        .param("grant", grant)
        .param("household", household)
        .param("today", java.time.LocalDate.now(zone))
        .update();
  }

  List<Item> list(Long household, Actor actor) {
    if (actor.role() != Role.ADMIN) {
      actor.requireRole(Role.RESIDENT);
      jdbc.sql(
              """
          SELECT id FROM household WHERE id = :id AND community_id = :community
            AND owner_account_id = :actor AND archived_at IS NULL
          """)
          .param("id", household, Types.BIGINT)
          .param("community", actor.communityId())
          .param("actor", actor.accountId())
          .query(Long.class)
          .optional()
          .orElseThrow(FamilyHandoffs::missing);
    }
    return scoped(
            ITEMS
                + " AND (:home IS NULL OR f.household_id = :home) ORDER BY f.completed_at NULLS FIRST, f.id DESC",
            actor)
        .param("home", household, Types.BIGINT)
        .query(Item.class)
        .list();
  }

  @Transactional
  public Item handle(long id, Long household, boolean complete, String result, Actor actor) {
    if (actor.role() != Role.ADMIN) {
      actor.requireRole(Role.RESIDENT);
    }
    var item =
        scoped(
                ITEMS
                    + " AND f.id = :id AND (:home IS NULL OR f.household_id = :home) FOR UPDATE OF f",
                actor)
            .param("id", id)
            .param("home", household, Types.BIGINT)
            .query(Item.class)
            .optional()
            .orElseThrow(FamilyHandoffs::missing);
    if (item.completedAt() != null
        || complete != (item.claimedAt() != null)
        || (complete && item.claimedBy() != actor.accountId() && actor.role() != Role.ADMIN)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "交接状态已变化，请刷新后确认。");
    }
    if (complete) {
      jdbc.sql(
              """
          UPDATE family_service_handoff SET completed_at = clock_timestamp(), completed_by = :actor, result = :result WHERE id = :id
          """)
          .param("actor", actor.accountId())
          .param("id", id)
          .param("result", FormText.required(result, "交接完成结果", 800))
          .update();
    } else {
      jdbc.sql(
              """
          UPDATE family_service_handoff SET claimed_at = clock_timestamp(), claimed_by = :actor WHERE id = :id
          """)
          .param("actor", actor.accountId())
          .param("id", id)
          .update();
    }
    return item;
  }

  private JdbcClient.StatementSpec scoped(String sql, Actor actor) {
    return jdbc.sql(sql)
        .param("community", actor.communityId())
        .param("actor", actor.accountId())
        .param("admin", actor.role() == Role.ADMIN);
  }

  private static ResponseStatusException missing() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到可访问的家庭交接。");
  }
}
