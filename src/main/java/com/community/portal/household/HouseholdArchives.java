package com.community.portal.household;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class HouseholdArchives {
  record Target(long ownerAccountId, boolean archived) {}

  record Blocker(String label, String path) {}

  private final JdbcClient jdbc;
  private final HouseholdService households;

  HouseholdArchives(JdbcClient jdbc, HouseholdService households) {
    this.jdbc = jdbc;
    this.households = households;
  }

  Target target(long id, Actor actor, boolean lock) {
    actor.requireRole(Role.RESIDENT);
    var target =
        jdbc.sql(
                """
            SELECT h.owner_account_id, h.archived_at IS NOT NULL AS archived FROM household h
            WHERE h.id=:id AND h.community_id=:community
            """
                    + (lock ? " FOR NO KEY UPDATE OF h" : ""))
            .param("id", id)
            .param("community", actor.communityId())
            .query(Target.class)
            .optional()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到该家庭。"));
    if (target.ownerAccountId() != actor.accountId()) {
      throw new AccessDeniedException("仅家庭负责人可删除家庭。");
    }
    return target;
  }

  List<Blocker> followUps(long id) {
    return jdbc.sql(
            """
        SELECT '待社区核对的账单 #' || b.id AS label, '/resident/bills/' || b.id AS path
        FROM household_utility hu JOIN utility_bill b ON b.utility_account_id=hu.utility_account_id
        JOIN LATERAL (
          SELECT f.decision FROM utility_payment_feedback f WHERE f.bill_id=b.id
            AND f.version_no=(SELECT max(v.version_no) FROM utility_bill_version v WHERE v.bill_id=b.id)
          ORDER BY f.id DESC LIMIT 1
        ) latest ON latest.decision IS NULL
        WHERE hu.household_id=:id
        UNION ALL
        SELECT '周期计划 #' || p.id || '（归档后停止生成）', '/resident/plans/' || p.id
        FROM recurring_plan p WHERE p.household_id=:id
        ORDER BY label, path
        """)
        .param("id", id)
        .query(Blocker.class)
        .list();
  }

  List<Blocker> blockers(long id) {
    return jdbc.sql(
            """
        SELECT '助餐订单 #' || m.id AS label, '/resident/meals/orders/' || m.id AS path
        FROM meal_order m WHERE m.household_id=:id AND m.status NOT IN ('ARRIVED','DINED','CONFIRMED','CANCELLED')
        UNION ALL
        SELECT '宠物照护 #' || t.id, '/resident/pets/' || t.id FROM pet_task t
        WHERE t.household_id=:id AND t.state NOT IN ('VERIFIED','TERMINATED')
        UNION ALL
        SELECT '便民工单 #' || r.id, '/resident/repairs/' || r.id
        FROM repair_booking b JOIN repair_order r ON r.id=b.order_id
        WHERE b.household_id=:id AND r.status <> 'COMPLETED'
        UNION ALL
        SELECT DISTINCT '待确认周期变更 · 计划 #' || p.id, '/resident/plans/' || p.id
        FROM recurring_plan p JOIN recurring_occurrence o ON o.plan_id=p.id
        JOIN recurring_change c ON c.occurrence_id=o.id
        WHERE p.household_id=:id AND c.decision='PENDING'
        UNION ALL
        SELECT '待交接事项 #' || f.id, '/resident/households/' || f.household_id || '/handoffs'
        FROM family_service_handoff f WHERE f.household_id=:id AND f.completed_at IS NULL
        ORDER BY label, path
        """)
        .param("id", id)
        .query(Blocker.class)
        .list();
  }

  @Transactional
  public List<Blocker> archive(long id, Actor actor) {
    if (target(id, actor, true).archived()) {
      return List.of();
    }
    List<Blocker> blockers = blockers(id);
    if (!blockers.isEmpty()) {
      return blockers;
    }

    List<Long> accounts =
        jdbc.sql(
                """
            SELECT o.account_id FROM household_occupancy o
            JOIN household_membership_records m ON m.account_id=o.account_id
            WHERE m.household_id=:id ORDER BY o.account_id FOR UPDATE OF o
            """)
            .param("id", id)
            .query(Long.class)
            .list();
    jdbc.sql(
            """
        SELECT u.id FROM utility_account u JOIN household_utility hu ON hu.utility_account_id=u.id
        WHERE hu.household_id=:id ORDER BY u.id FOR NO KEY UPDATE OF u
        """)
        .param("id", id)
        .query(Long.class)
        .list();
    jdbc.sql(
            """
        UPDATE household SET archived_at=CURRENT_TIMESTAMP, archived_by=:actor WHERE id=:id
        """)
        .param("id", id)
        .param("actor", actor.accountId())
        .update();
    jdbc.sql(
            """
        UPDATE household_invitation SET status='CANCELLED', answered_at=CURRENT_TIMESTAMP
        WHERE household_id=:id AND status='PENDING'
        """)
        .param("id", id)
        .update();
    households.revokeHouseholdGrants(id, null, actor);
    accounts.forEach(households::refreshOccupancy);
    return List.of();
  }
}
