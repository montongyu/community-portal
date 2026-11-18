package com.community.portal.repair;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.FormText;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class RepairQuality {
  public enum Indicator {
    LOW_RATINGS("低评分工单"),
    PENDING_COMPLAINTS("待核查投诉工单"),
    CONFIRMED_COMPLAINTS("核查确认的投诉工单"),
    REWORK("确认返工的工单");

    public final String label;

    Indicator(String label) {
      this.label = label;
    }
  }

  public enum Status {
    PENDING("关注 · 待核查"),
    CHECKED("已核查"),
    RECTIFYING("整改中"),
    CLOSED("已结案");
    public final String label;

    Status(String label) {
      this.label = label;
    }
  }

  public enum Action {
    CHECK("登记核查"),
    RECTIFY("登记整改或合作调整"),
    FOLLOW_UP("回访居民"),
    CLOSE("完成结案"),
    TRANSFER("转交负责人"),
    APPEAL("记录人员说明或申诉");
    public final String label;

    Action(String label) {
      this.label = label;
    }
  }

  public record Counts(
      int assigned,
      int completed,
      int feedbackPeople,
      int feedbackEntries,
      int punctualitySamples,
      int onTime,
      BigDecimal averageRating) {}

  public record Evidence(long orderId, long revision) {}

  public record IssueFeedback(
      long orderId, int feedbackPeople, int feedbackEntries, int pendingComplaints) {}

  public record Metric(Indicator indicator, List<Evidence> evidence) {
    public int count() {
      return evidence.size();
    }
  }

  public record Warning(
      long id,
      Indicator indicator,
      int eventCount,
      int sampleSize,
      int feedbackPeople,
      int windowDays,
      int eventThreshold,
      long handlerId,
      String handler,
      Status status,
      int revision,
      OffsetDateTime createdAt) {}

  public record Event(
      Action action, String operator, String handler, String note, OffsetDateTime happenedAt) {}

  public record ActiveOrder(long id, RepairCategory category, RepairStatus status) {}

  public record Handler(long id, String name) {}

  public record Dashboard(
      Counts counts,
      List<Metric> metrics,
      List<Warning> warnings,
      List<IssueFeedback> issueFeedback,
      List<ActiveOrder> activeOrders,
      int windowDays,
      int minSamples,
      int lowScore,
      int threshold) {}

  public record Detail(
      Warning warning,
      List<Long> orderIds,
      List<Event> events,
      List<Action> actions,
      List<Handler> handlers) {}

  private static final String SCOPE =
      """
      WITH scoped_orders AS (
        SELECT o.id, COALESCE(m.primary_id, o.id) AS problem_id, o.round_no
        FROM repair_order o LEFT JOIN repair_public_merge m ON m.original_id = o.id
        WHERE o.community_id = :community
      ), feedback AS (
        SELECT o.problem_id, o.round_no AS current_round, f.*
        FROM repair_feedback f JOIN scoped_orders o ON o.id = f.order_id
        WHERE f.assignee_account_id = :worker
          AND (f.created_at >= :since OR f.responded_at >= :since)
          AND f.superseded_at IS NULL
      ), completed AS (
        SELECT DISTINCT o.problem_id
        FROM repair_event e JOIN scoped_orders o ON o.id = e.order_id
        JOIN LATERAL (
          SELECT last.to_status, last.occurred_at FROM repair_event last WHERE last.order_id = e.order_id
            AND last.id > e.id AND last.from_status IS DISTINCT FROM last.to_status
          ORDER BY last.id LIMIT 1
        ) next ON next.to_status = 'COMPLETED' AND next.occurred_at >= :since
        WHERE e.actor_account_id = :worker AND e.actor_role = 'PARTNER'
          AND e.to_status = 'AWAITING_INSPECTION' AND e.from_status = 'ASSIGNED'
      )
      """;
  private static final String WARNINGS =
      """
      SELECT w.id, w.indicator, w.event_count, w.sample_size, w.feedback_people,
        w.window_days, w.event_threshold, w.handler_id, a.display_name AS handler, w.status, w.revision, w.created_at
      FROM repair_quality_warning w JOIN portal_account a ON a.id = w.handler_id
      WHERE w.community_id = :community AND w.partner_id = :worker
      """;
  private static final String HANDLERS =
      """
      SELECT a.id, a.display_name AS name FROM portal_account a JOIN community_role r ON r.account_id = a.id
      WHERE a.account_status = 'ENABLED' AND r.role = 'ADMIN' AND r.community_id = :community
      """;

  private final JdbcClient jdbc;
  private final PartnerDirectory directory;
  private final ZoneId zone;
  private final int windowDays;
  private final int minSamples;
  private final int lowScore;
  private final int threshold;

  RepairQuality(
      JdbcClient jdbc,
      PartnerDirectory directory,
      ZoneId zone,
      @Value("${app.repair.quality.window-days:30}") int windowDays,
      @Value("${app.repair.quality.minimum-samples:1}") int minSamples,
      @Value("${app.repair.quality.low-rating-max:2}") int lowScore,
      @Value("${app.repair.quality.event-threshold:1}") int threshold) {
    if (windowDays < 1 || minSamples < 1 || lowScore < 1 || lowScore > 5 || threshold < 1) {
      throw new IllegalArgumentException("Invalid repair quality demo configuration");
    }
    this.jdbc = jdbc;
    this.directory = directory;
    this.zone = zone;
    this.windowDays = windowDays;
    this.minSamples = minSamples;
    this.lowScore = lowScore;
    this.threshold = threshold;
  }

  @Transactional(readOnly = true)
  public Dashboard dashboard(long worker, Actor actor) {
    directory.get(worker, actor);
    var since = OffsetDateTime.now(zone).minusDays(windowDays);
    return new Dashboard(
        counts(worker, since, actor),
        metrics(worker, since, actor),
        scope(WARNINGS + " ORDER BY w.id DESC", worker, actor).query(Warning.class).list(),
        issueFeedback(worker, since, actor),
        activeOrders(worker, actor),
        windowDays,
        minSamples,
        lowScore,
        threshold);
  }

  private Counts counts(long worker, OffsetDateTime since, Actor actor) {
    return scope(
            SCOPE
                + """
        , punctuality AS (
          SELECT o.problem_id, bool_and(e.occurred_at <= b.ends_at) AS on_time
          FROM repair_event e JOIN repair_booking b ON b.order_id = e.order_id
          JOIN scoped_orders o ON o.id = e.order_id
          WHERE e.actor_account_id = :worker AND e.actor_role = 'PARTNER'
            AND e.action_label = '开始履约' AND e.occurred_at >= :since GROUP BY o.problem_id
        )
        SELECT (SELECT count(DISTINCT o.problem_id) FROM repair_assignment a JOIN scoped_orders o ON o.id = a.order_id
                WHERE a.assignee_id = :worker AND a.assigned_at >= :since) AS assigned,
          (SELECT count(*) FROM completed) AS completed,
          (SELECT count(DISTINCT author_account_id) FROM feedback) AS feedback_people,
          (SELECT count(*) FROM feedback) AS feedback_entries,
          (SELECT count(*) FROM punctuality) AS punctuality_samples,
          (SELECT count(*) FROM punctuality WHERE on_time) AS on_time,
          (SELECT round(avg(rating), 2) FROM feedback WHERE kind = 'REVIEW') AS average_rating
        """,
            worker,
            actor)
        .param("since", since)
        .query(Counts.class)
        .single();
  }

  private List<Metric> metrics(long worker, OffsetDateTime since, Actor actor) {
    return Arrays.stream(Indicator.values())
        .map(
            indicator -> {
              String condition =
                  switch (indicator) {
                    case LOW_RATINGS -> "kind = 'REVIEW' AND rating <= :low";
                    case PENDING_COMPLAINTS -> "kind = 'COMPLAINT' AND responded_at IS NULL";
                    case CONFIRMED_COMPLAINTS -> "kind = 'COMPLAINT' AND conclusion = 'CONFIRMED'";
                    case REWORK ->
                        "kind = 'REOPEN' AND round_no < current_round AND responded_at IS NOT NULL"
                            + " AND (conclusion = 'CONFIRMED' OR EXISTS (SELECT 1 FROM repair_event e"
                            + " WHERE e.order_id = feedback.order_id AND e.action_label = '重新处理' AND e.occurred_at >= feedback.responded_at))";
                  };
              var query =
                  scope(
                          SCOPE
                              + " SELECT problem_id AS order_id, max(id) AS revision FROM feedback WHERE "
                              + condition
                              + " GROUP BY problem_id ORDER BY problem_id",
                          worker,
                          actor)
                      .param("since", since);
              if (indicator == Indicator.LOW_RATINGS) {
                query.param("low", lowScore);
              }
              return new Metric(indicator, query.query(Evidence.class).list());
            })
        .toList();
  }

  @Transactional
  public void evaluate(long worker, Actor actor) {
    directory.get(worker, actor);
    if (scope(
            """
        SELECT 1 FROM repair_partner_profile WHERE community_id = :community AND account_id = :worker FOR UPDATE
        """,
            worker,
            actor)
        .query(Integer.class)
        .optional()
        .isEmpty()) {
      throw PublicRepairTracking.conflict("请先维护合作档案再评估信誉。");
    }
    var now = OffsetDateTime.now(zone).minusDays(windowDays);
    var counts = counts(worker, now, actor);
    if (counts.completed() < minSamples) {
      return;
    }
    for (Metric metric : metrics(worker, now, actor)) {
      if (metric.count() >= threshold) {
        createWarning(worker, metric, counts, actor);
      }
    }
  }

  private void createWarning(long worker, Metric metric, Counts counts, Actor actor) {
    String evidenceKey =
        metric.evidence().stream()
            .map(e -> e.orderId() + ":" + e.revision())
            .collect(java.util.stream.Collectors.joining(","));
    var created =
        scope(
                """
        INSERT INTO repair_quality_warning (community_id, partner_id, indicator, event_count, sample_size,
          feedback_people, window_days, event_threshold, handler_id, evidence_key)
        VALUES (:community, :worker, :indicator, :events, :samples, :people, :days, :threshold, :actor, md5(:key))
        ON CONFLICT DO NOTHING RETURNING id
        """,
                worker,
                actor)
            .param("indicator", metric.indicator().name())
            .param("events", metric.count())
            .param("samples", counts.completed())
            .param("people", counts.feedbackPeople())
            .param("days", windowDays)
            .param("threshold", threshold)
            .param("actor", actor.accountId())
            .param("key", evidenceKey)
            .query(Long.class)
            .optional();
    if (created.isPresent()) {
      for (var evidence : metric.evidence()) {
        jdbc.sql(
                "INSERT INTO repair_warning_order (warning_id, order_id) VALUES (:warning, :order)")
            .param("warning", created.get())
            .param("order", evidence.orderId())
            .update();
      }
    }
  }

  private List<IssueFeedback> issueFeedback(long worker, OffsetDateTime since, Actor actor) {
    return scope(
            SCOPE
                + """
        SELECT problem_id AS order_id, count(DISTINCT author_account_id) AS feedback_people,
          count(*) AS feedback_entries,
          count(*) FILTER (WHERE kind = 'COMPLAINT' AND responded_at IS NULL) AS pending_complaints
        FROM feedback GROUP BY problem_id ORDER BY problem_id DESC
        """,
            worker,
            actor)
        .param("since", since)
        .query(IssueFeedback.class)
        .list();
  }

  private List<ActiveOrder> activeOrders(long worker, Actor actor) {
    return scope(
            """
        SELECT o.id, o.service_category AS category, o.status FROM repair_order o
        WHERE o.community_id = :community AND o.assignee_account_id = :worker AND o.status IN ('ASSIGNED','AWAITING_INSPECTION')
        ORDER BY o.id
        """,
            worker,
            actor)
        .query(ActiveOrder.class)
        .list();
  }

  @Transactional(readOnly = true)
  public Detail detail(long worker, long warningId, Actor actor) {
    var warning = warning(worker, warningId, actor, false);
    var orderIds =
        jdbc.sql(
                "SELECT order_id FROM repair_warning_order WHERE warning_id = :id ORDER BY order_id")
            .param("id", warningId)
            .query(Long.class)
            .list();
    var events =
        jdbc.sql(
                """
        SELECT e.action, op.display_name AS operator, a.display_name AS handler, e.note, e.happened_at
        FROM repair_warning_event e JOIN portal_account op ON op.id = e.actor_id
          JOIN portal_account a ON a.id = e.handler_id WHERE e.warning_id = :id ORDER BY e.revision
        """)
            .param("id", warningId)
            .query(Event.class)
            .list();
    var handlers =
        jdbc.sql(HANDLERS + " ORDER BY a.display_name")
            .param("community", actor.communityId())
            .query(Handler.class)
            .list();
    return new Detail(warning, orderIds, events, actions(warning.status()), handlers);
  }

  @Transactional
  public void handle(
      long worker,
      long id,
      int revision,
      Action action,
      Long newHandler,
      String note,
      Actor actor) {
    var warning = warning(worker, id, actor, true);
    if (warning.revision() != revision || !actions(warning.status()).contains(action)) {
      throw PublicRepairTracking.conflict("预警已更新或当前状态不支持该操作，请刷新。");
    }
    Status status =
        switch (action) {
          case CHECK -> Status.CHECKED;
          case RECTIFY -> Status.RECTIFYING;
          case CLOSE -> Status.CLOSED;
          default -> warning.status();
        };
    long handler = warning.handlerId();
    if (action == Action.TRANSFER) {
      if (newHandler == null || newHandler == handler) {
        throw PublicRepairTracking.conflict("请选择另一位本社区管理员。");
      }
      handler =
          jdbc.sql(HANDLERS + " AND a.id = :id FOR SHARE OF a, r")
              .param("community", actor.communityId())
              .param("id", newHandler)
              .query(Handler.class)
              .optional()
              .orElseThrow(PublicRepairTracking::missing)
              .id();
    }
    if (action == Action.CLOSE
        && !jdbc.sql(
                """
        SELECT EXISTS (SELECT 1 FROM repair_warning_event WHERE warning_id = :id AND action = 'FOLLOW_UP')
        """)
            .param("id", id)
            .query(Boolean.class)
            .single()) {
      throw PublicRepairTracking.conflict("请登记回访结果后结案。");
    }
    String detail = FormText.required(note, "依据、核查结果或后续事项", 1000);
    jdbc.sql(
            """
        UPDATE repair_quality_warning SET status = :status, handler_id = :handler, revision = revision + 1 WHERE id = :id
        """)
        .param("status", status.name())
        .param("handler", handler)
        .param("id", id)
        .update();
    jdbc.sql(
            """
        INSERT INTO repair_warning_event (warning_id, revision, actor_id, handler_id, action, note)
        VALUES (:id, :revision, :actor, :handler, :action, :note)
        """)
        .param("id", id)
        .param("revision", revision + 1)
        .param("actor", actor.accountId())
        .param("handler", handler)
        .param("action", action.name())
        .param("note", detail)
        .update();
  }

  private List<Action> actions(Status status) {
    return switch (status) {
      case PENDING -> List.of(Action.CHECK, Action.TRANSFER, Action.APPEAL);
      case CHECKED, RECTIFYING ->
          List.of(Action.RECTIFY, Action.FOLLOW_UP, Action.CLOSE, Action.TRANSFER, Action.APPEAL);
      case CLOSED -> List.of();
    };
  }

  private Warning warning(long worker, long id, Actor actor, boolean lock) {
    return scope(WARNINGS + " AND w.id = :id" + (lock ? " FOR UPDATE OF w" : ""), worker, actor)
        .param("id", id)
        .query(Warning.class)
        .optional()
        .orElseThrow(PublicRepairTracking::missing);
  }

  private JdbcClient.StatementSpec scope(String sql, long worker, Actor actor) {
    actor.requireRole(Role.ADMIN);
    return jdbc.sql(sql).param("community", actor.communityId()).param("worker", worker);
  }
}
