package com.community.portal.repair;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.FormText;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class PublicRepairTracking {
  public record Summary(
      long id,
      String location,
      RepairCategory category,
      RepairStatus status,
      int roundNo,
      OffsetDateTime updatedAt) {}

  public record Location(
      long id,
      Long facilityId,
      String locationDetails,
      RepairCategory category,
      RepairStatus status) {}

  public record Merge(
      long originalId, long primaryId, String reason, String operator, OffsetDateTime mergedAt) {}

  public record Note(long orderId, String note, OffsetDateTime addedAt) {}

  public record Progress(RepairStatus status, String operator, OffsetDateTime occurredAt) {}

  public record Detail(
      Summary order,
      String worker,
      boolean following,
      boolean canFeedback,
      boolean canReopen,
      long reportCount,
      List<Long> ownOriginals,
      List<Note> notes,
      List<Progress> progress,
      List<RepairFeedback.Entry> ownFeedback,
      List<RepairFees.Quote> quotes) {}

  private static final String ORDER_SCOPE =
      """
      SELECT id, facility_id, location_details, service_category AS category, status
      FROM repair_order WHERE id = :id AND community_id = :community
        AND service_category IN ('LIGHTING','DRAINAGE')
      """;
  private static final String SUMMARIES =
      """
      SELECT o.id, coalesce(f.location,o.location_details) AS location, o.service_category AS category,
        o.status, o.round_no, o.updated_at
      FROM repair_order o LEFT JOIN repair_facility f ON f.id = o.facility_id AND f.community_id = o.community_id
      WHERE o.community_id = :community AND o.service_category IN ('LIGHTING','DRAINAGE')
      """;

  // Every member of the merged public issue is a potential recipient. Aliases are fixed SQL
  // expressions.
  public static String participants(String primary) {
    return """
      SELECT o.reporter_account_id AS resident_id FROM repair_order o
        WHERE o.id = %1$s OR o.id IN (SELECT original_id FROM repair_public_merge WHERE primary_id = %1$s)
      UNION
      SELECT f.resident_id FROM repair_public_follow f
        WHERE f.order_id = %1$s OR f.order_id IN (SELECT original_id FROM repair_public_merge WHERE primary_id = %1$s)
      """
        .formatted(primary);
  }

  private final JdbcClient jdbc;
  private final RepairFeedback feedback;
  private final RepairFees fees;

  PublicRepairTracking(JdbcClient jdbc, RepairFeedback feedback, RepairFees fees) {
    this.jdbc = jdbc;
    this.feedback = feedback;
    this.fees = fees;
  }

  List<Summary> followed(Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return jdbc.sql(
            SUMMARIES
                + """
        AND o.id IN (SELECT COALESCE(m.primary_id, f.order_id) FROM repair_public_follow f
          LEFT JOIN repair_public_merge m ON m.original_id = f.order_id WHERE f.resident_id = :actor)
        ORDER BY o.id DESC
        """)
        .param("community", actor.communityId())
        .param("actor", actor.accountId())
        .query(Summary.class)
        .list();
  }

  List<Summary> similar(RepairOrder order, Actor actor) {
    if (order.getCategory().privateService
        || order.getStatus() == RepairStatus.COMPLETED
        || canonical(order.getId()) != order.getId()) {
      return List.of();
    }
    return jdbc.sql(
            SUMMARIES
                + """
        AND o.id <> :id AND o.service_category = :category AND o.status <> 'COMPLETED'
        AND (o.facility_id = :facility OR ((o.facility_id IS NULL OR :facility IS NULL)
          AND btrim(:location) <> '' AND lower(btrim(o.location_details)) = lower(btrim(:location))))
        AND NOT EXISTS (SELECT 1 FROM repair_public_merge m WHERE m.original_id = o.id)
        ORDER BY o.id DESC LIMIT 12
        """)
        .param("community", actor.communityId())
        .param("id", order.getId())
        .param("category", order.getServiceCategory())
        .param("facility", order.getFacilityId(), Types.BIGINT)
        .param("location", order.getLocationDetails())
        .query(Summary.class)
        .list();
  }

  long canonical(long id) {
    return jdbc.sql("SELECT primary_id FROM repair_public_merge WHERE original_id = :id")
        .param("id", id)
        .query(Long.class)
        .optional()
        .orElse(id);
  }

  OffsetDateTime mergedAt(long id) {
    return jdbc.sql("SELECT merged_at FROM repair_public_merge WHERE original_id = :id")
        .param("id", id)
        .query(OffsetDateTime.class)
        .optional()
        .orElse(null);
  }

  List<Merge> merges(long id, Actor actor) {
    actor.requireRole(Role.ADMIN);
    return jdbc.sql(
            """
        SELECT m.original_id, m.primary_id, m.reason, a.display_name AS operator, m.merged_at
        FROM repair_public_merge m JOIN portal_account a ON a.id = m.merged_by
        WHERE m.community_id = :community AND (m.original_id = :id OR m.primary_id = :id)
        ORDER BY m.merged_at
        """)
        .param("community", actor.communityId())
        .param("id", id)
        .query(Merge.class)
        .list();
  }

  @Transactional
  public long merge(long original, long primary, String note, Actor actor) {
    actor.requireRole(Role.ADMIN);
    if (original == primary) {
      throw conflict("主工单与原工单须不同。");
    }
    // Lock both records in stable order so concurrent inverse merges cannot form a cycle.
    Location first = order(Math.min(original, primary), actor, true);
    Location second = order(Math.max(original, primary), actor, true);
    Location from = first.id() == original ? first : second;
    Location to = first.id() == primary ? first : second;
    long existing = canonical(original);
    if (existing == primary) {
      return primary;
    }
    if (existing != original || canonical(primary) != primary || hasChildren(original)) {
      throw conflict("工单已归并或已有原编号，请重新选择当前主工单。");
    }
    if ((from.status() != RepairStatus.SUBMITTED && from.status() != RepairStatus.ACCEPTED)
        || to.status() == RepairStatus.COMPLETED
        || from.category() != to.category()
        || !sameLocation(from, to)) {
      throw conflict("只可把尚未派单的相似公共报修并入未结主工单。");
    }
    jdbc.sql(
            """
        INSERT INTO repair_public_merge (original_id, primary_id, community_id, reason, merged_by)
        VALUES (:original, :primary, :community, :reason, :actor)
        """)
        .param("original", original)
        .param("primary", primary)
        .param("community", actor.communityId())
        .param("reason", FormText.required(note, "社区核实后的合并依据", 500))
        .param("actor", actor.accountId())
        .update();
    return primary;
  }

  private boolean sameLocation(Location from, Location to) {
    if (from.facilityId() != null && to.facilityId() != null) {
      return Objects.equals(from.facilityId(), to.facilityId());
    }
    return !from.locationDetails().isBlank()
        && from.locationDetails().strip().equalsIgnoreCase(to.locationDetails().strip());
  }

  private boolean hasChildren(long id) {
    return jdbc.sql("SELECT EXISTS (SELECT 1 FROM repair_public_merge WHERE primary_id = :id)")
        .param("id", id)
        .query(Boolean.class)
        .single();
  }

  @Transactional(readOnly = true)
  public Detail detail(long id, Actor actor) {
    if (actor.role() != Role.ADMIN) {
      actor.requireRole(Role.RESIDENT);
    }
    order(id, actor, false);
    long root = canonical(id);
    var summary =
        jdbc.sql(SUMMARIES + " AND o.id = :id")
            .param("community", actor.communityId())
            .param("id", root)
            .query(Summary.class)
            .single();
    boolean admin = actor.role() == Role.ADMIN;
    boolean participant = admin || participant(root, actor);
    if (summary.status() == RepairStatus.COMPLETED && !participant) {
      throw missing();
    }
    String worker =
        jdbc.sql(
                """
        SELECT a.display_name FROM repair_order o JOIN portal_account a ON a.id = o.assignee_account_id
        WHERE o.id = :id
        """)
            .param("id", root)
            .query(String.class)
            .optional()
            .orElse(null);
    List<Long> originals =
        jdbc.sql(
                """
        SELECT m.original_id FROM repair_public_merge m JOIN repair_order o ON o.id = m.original_id
        WHERE m.primary_id = :id AND (:admin OR o.reporter_account_id = :actor) ORDER BY m.original_id
        """)
            .param("id", root)
            .param("admin", admin)
            .param("actor", actor.accountId())
            .query(Long.class)
            .list();
    List<Note> notes =
        jdbc.sql(
                """
        SELECT order_id, note, added_at FROM repair_public_note WHERE order_id = :id
          OR order_id IN (SELECT original_id FROM repair_public_merge WHERE primary_id = :id)
        ORDER BY id DESC
        """)
            .param("id", root)
            .query(Note.class)
            .list();
    List<Progress> progress =
        jdbc.sql(
                """
        SELECT e.to_status AS status, a.display_name AS operator, e.occurred_at
        FROM repair_event e LEFT JOIN portal_account a ON a.id = e.actor_account_id AND e.actor_role <> 'RESIDENT'
        WHERE e.order_id = :id AND (e.from_status IS DISTINCT FROM e.to_status OR e.action_label = '任务交接')
        ORDER BY e.id
        """)
            .param("id", root)
            .query(Progress.class)
            .list();
    long reportCount =
        jdbc.sql("SELECT 1 + count(*) FROM repair_public_merge WHERE primary_id = :id")
            .param("id", root)
            .query(Long.class)
            .single();
    var myFeedback =
        admin ? List.<RepairFeedback.Entry>of() : feedback.history(root, actor.accountId());
    boolean openRequest =
        jdbc.sql(
                """
        SELECT EXISTS (SELECT 1 FROM repair_feedback WHERE order_id = :id AND kind = 'REOPEN' AND responded_at IS NULL)
        """)
            .param("id", root)
            .query(Boolean.class)
            .single();
    return new Detail(
        summary,
        worker,
        !admin && following(root, actor),
        !admin && participant,
        !admin && participant && summary.status() == RepairStatus.COMPLETED && !openRequest,
        reportCount,
        originals,
        notes,
        progress,
        myFeedback,
        fees.history(root));
  }

  @Transactional
  public long follow(long id, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    long root = lockRoot(id, actor);
    if (!following(root, actor)) {
      jdbc.sql(
              """
          INSERT INTO repair_public_follow (order_id, resident_id) VALUES (:id, :actor) ON CONFLICT DO NOTHING
          """)
          .param("id", root)
          .param("actor", actor.accountId())
          .update();
    }
    return root;
  }

  @Transactional
  public long addNote(long id, String note, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    long root = lockRoot(id, actor);
    if (!participant(root, actor)) {
      throw missing();
    }
    jdbc.sql(
            "INSERT INTO repair_public_note (order_id, resident_id, note) VALUES (:id, :actor, :note)")
        .param("id", id)
        .param("actor", actor.accountId())
        .param("note", FormText.required(note, "公开补充", 600))
        .update();
    return root;
  }

  private long lockRoot(long id, Actor actor) {
    order(id, actor, false);
    long root = canonical(id);
    Location locked = order(root, actor, true);
    if (canonical(root) != root) {
      throw conflict("工单刚完成合并，请刷新后继续。");
    }
    if (locked.status() == RepairStatus.COMPLETED && !participant(root, actor)) {
      throw missing();
    }
    return root;
  }

  boolean participant(long primary, Actor actor) {
    return jdbc.sql(
            "SELECT EXISTS (SELECT 1 FROM ("
                + participants(":id")
                + ") p WHERE p.resident_id = :actor)")
        .param("id", primary)
        .param("actor", actor.accountId())
        .query(Boolean.class)
        .single();
  }

  private boolean following(long primary, Actor actor) {
    return jdbc.sql(
            """
        SELECT EXISTS (SELECT 1 FROM repair_public_follow
          WHERE resident_id = :actor AND (order_id = :id OR
            order_id IN (SELECT original_id FROM repair_public_merge WHERE primary_id = :id)))
        """)
        .param("id", primary)
        .param("actor", actor.accountId())
        .query(Boolean.class)
        .single();
  }

  private Location order(long id, Actor actor, boolean lock) {
    return jdbc.sql(ORDER_SCOPE + (lock ? " FOR UPDATE" : ""))
        .param("id", id)
        .param("community", actor.communityId())
        .query(Location.class)
        .optional()
        .orElseThrow(PublicRepairTracking::missing);
  }

  static ResponseStatusException missing() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到可访问的公共报修。");
  }

  static ResponseStatusException conflict(String note) {
    return new ResponseStatusException(HttpStatus.CONFLICT, note);
  }
}
