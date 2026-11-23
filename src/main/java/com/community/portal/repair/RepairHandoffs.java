package com.community.portal.repair;

import com.community.portal.identity.Actor;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class RepairHandoffs {
  public record Entry(
      String previous,
      String assignee,
      String operator,
      String note,
      int roundNo,
      OffsetDateTime assignedAt,
      RepairStatus previousStatus) {}

  private final JdbcClient jdbc;

  RepairHandoffs(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  // Order and account expressions are fixed aliases or named parameters supplied by callers.
  public static String residentScope(String order, String account) {
    return """
      EXISTS (
        SELECT 1 FROM repair_order r LEFT JOIN repair_booking b ON b.order_id = r.id
          LEFT JOIN household h ON h.id = b.household_id
        WHERE r.id = %1$s AND ((r.service_category IN ('WATER_DELIVERY','PRIVATE_DRAINAGE') AND %2$s)
          OR (r.service_category IN ('LIGHTING','DRAINAGE') AND EXISTS
            (SELECT 1 FROM (%3$s) p WHERE p.resident_id = %4$s)))
      )
      """
        .formatted(
            order,
            RepairBookings.RESIDENT_VIEW.replace(":account", account),
            PublicRepairTracking.participants(
                "COALESCE((SELECT primary_id FROM repair_public_merge WHERE original_id=r.id),r.id)"),
            account);
  }

  void record(RepairOrder order, long assignee, Long previous, String note, Actor actor) {
    record(order, assignee, previous, note, actor, null);
  }

  void record(
      RepairOrder order,
      long assignee,
      Long previous,
      String note,
      Actor actor,
      RepairStatus previousStatus) {
    long assignment =
        jdbc.sql(
                """
        INSERT INTO repair_assignment (order_id, round_no, assignee_id, previous_id, assigned_by, assignment_note, previous_status)
        VALUES (:order, :round, :worker, :previous, :actor, :note,:status) RETURNING id
        """)
            .param("order", order.getId())
            .param("round", order.getRoundNo())
            .param("worker", assignee)
            .param("previous", previous, Types.BIGINT)
            .param("actor", actor.accountId())
            .param("note", note)
            .param("status", previousStatus == null ? null : previousStatus.name(), Types.VARCHAR)
            .query(Long.class)
            .single();
    if (previous != null) {
      jdbc.sql(
              "SELECT portal_notify(:community,:key,'工单已交接给其他合作人员','/partner/repairs','PARTNER',:previous)")
          .param("community", actor.communityId())
          .param("key", "repair:removed:" + assignment)
          .param("previous", previous)
          .query()
          .singleRow();
      jdbc.sql(
              """
          INSERT INTO portal_message (recipient_id, kind, repair_assignment_id)
          SELECT a.id, 'REPAIR_HANDOFF', :assignment FROM portal_account a
            JOIN community_role r ON r.account_id = a.id AND r.community_id = :community AND r.role = 'RESIDENT'
          WHERE a.account_status = 'ENABLED' AND %s
          ON CONFLICT (repair_assignment_id, recipient_id) DO NOTHING
          """
                  .formatted(residentScope(":order", "a.id")))
          .param("assignment", assignment)
          .param("order", order.getId())
          .param("community", actor.communityId())
          .update();
    }
  }

  List<Entry> history(long order) {
    return jdbc.sql(
            """
        SELECT old.display_name AS previous, a.display_name AS assignee, op.display_name AS operator,
          x.assignment_note AS note, x.round_no, x.assigned_at, x.previous_status
        FROM repair_assignment x JOIN portal_account a ON a.id = x.assignee_id
          JOIN portal_account old ON old.id = x.previous_id JOIN portal_account op ON op.id = x.assigned_by
        WHERE x.order_id = :order ORDER BY x.id DESC
        """)
        .param("order", order)
        .query(Entry.class)
        .list();
  }
}
