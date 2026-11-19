package com.community.portal.bill;

import com.community.portal.bill.IncidentTypes.Category;
import com.community.portal.bill.IncidentTypes.Registration;
import com.community.portal.bill.IncidentTypes.Severity;
import com.community.portal.bill.IncidentTypes.Source;
import com.community.portal.identity.Actor;
import com.community.portal.identity.IdentityService;
import com.community.portal.identity.Role;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class ServiceNotifications {
  private static final Logger LOG = LoggerFactory.getLogger(ServiceNotifications.class);

  record Candidate(long id, long communityId, long adminId) {}

  private static final String TEAM =
      """
      JOIN LATERAL (SELECT r.account_id AS admin_id FROM community_role r JOIN portal_account a ON a.id = r.account_id
        WHERE r.community_id = x.community_id AND r.role = 'ADMIN' AND a.account_status = 'ENABLED'
        ORDER BY r.account_id LIMIT 1) team ON true
      """;
  private static final String MEAL =
      """
      SELECT x.id,x.community_id,team.admin_id FROM meal_order x
      """
          + TEAM
          + """
      WHERE ((x.mode = 'DINE_IN' AND x.status = 'READY') OR
             (x.mode = 'DELIVERY' AND x.status IN ('READY','PICKED_UP','IN_TRANSIT')))
        AND ((x.service_date + x.end_time) AT TIME ZONE :zone) BETWEEN :oldest AND :limit
      """;
  private static final String PET =
      """
      SELECT x.id,x.community_id,team.admin_id FROM pet_task x JOIN pet_agreement a ON a.task_id = x.id
      """
          + TEAM
          + """
      WHERE x.state = 'CONFIRMED' AND a.starts_at BETWEEN :oldest AND :limit
      """;

  private final JdbcClient jdbc;
  private final IncidentCases cases;
  private final IdentityService identities;
  private final TransactionTemplate transactions;
  private final ZoneId zone;
  private final int mealGrace;
  private final int petGrace;
  private final boolean enabled;

  ServiceNotifications(
      JdbcClient jdbc,
      IncidentCases cases,
      IdentityService identities,
      TransactionTemplate transactions,
      ZoneId zone,
      @Value("${app.service-notice.meal-grace-minutes:20}") int mealGrace,
      @Value("${app.service-notice.pet-grace-minutes:15}") int petGrace,
      @Value("${app.service-notice.follow-up-enabled:false}") boolean enabled) {
    if (mealGrace < 1 || mealGrace > 1440 || petGrace < 1 || petGrace > 1440) {
      throw new IllegalArgumentException(
          "Service notice thresholds must be between 1 and 1440 minutes");
    }
    this.jdbc = jdbc;
    this.cases = cases;
    this.identities = identities;
    this.transactions = transactions;
    this.zone = zone;
    this.mealGrace = mealGrace;
    this.petGrace = petGrace;
    this.enabled = enabled;
  }

  @Scheduled(cron = "${app.service-notice.cron:0 * * * * *}", zone = "${app.zone}")
  public void scan() {
    try {
      OffsetDateTime now = OffsetDateTime.now(zone);
      if (enabled) {
        follow(Source.MEAL, now);
        follow(Source.PET, now);
      }
      transactions.executeWithoutResult(tx -> deliver());
    } catch (RuntimeException failure) {
      LOG.warn("Service notification scan failed", failure);
    }
  }

  private void follow(Source source, OffsetDateTime now) {
    for (var entry : due(source, null, null, now, false)) {
      var admin = identities.activeAccount(entry.adminId()).orElse(null);
      if (admin != null
          && admin.role() == Role.ADMIN
          && admin.communityId() == entry.communityId()) {
        transactions.executeWithoutResult(tx -> register(source, entry, now, admin));
      }
    }
  }

  private void register(Source source, Candidate entry, OffsetDateTime now, Actor admin) {
    if (due(source, entry.id(), entry.communityId(), now, true).isEmpty()) {
      return;
    }
    boolean meal = source == Source.MEAL;
    cases.create(
        source,
        entry.id(),
        new Registration(
            meal ? Category.MEAL_LATE : Category.CARER_ABSENT,
            now.atZoneSameInstant(zone).toLocalDateTime(),
            meal ? "预约结束超过配置阈值，订单仍在待取餐或配送进度，请社区核查。" : "超过配置到访阈值，尚无照护者到达记录，请社区核查。",
            Severity.NORMAL),
        null,
        admin);
  }

  private List<Candidate> due(
      Source source, Long id, Long community, OffsetDateTime now, boolean lock) {
    boolean meal = source == Source.MEAL;
    String sourceSql = meal ? MEAL : PET;
    var query =
        jdbc.sql(
                sourceSql
                    + """
        AND (:id IS NULL OR x.id = :id) AND (:community IS NULL OR x.community_id = :community)
        ORDER BY x.id
        """
                    + (lock ? (meal ? " FOR UPDATE OF x" : " FOR UPDATE OF x,a") : ""))
            .param("id", id, Types.BIGINT)
            .param("community", community, Types.BIGINT)
            .param("oldest", now.minusDays(1))
            .param("limit", now.minusMinutes(meal ? mealGrace : petGrace));
    if (meal) {
      query.param("zone", zone.getId());
    }
    return query.query(Candidate.class).list();
  }

  private void deliver() {
    jdbc.sql(
            """
        INSERT INTO service_notice (kind,origin_id,community_id,household_id,item_id,area,creator_id)
        SELECT s.kind,s.origin_id,s.community_id,s.household_id,s.item_id,s.area,s.creator_id
        FROM service_notice_source s CROSS JOIN service_notice_rollout start
        WHERE s.happened_at >= start.started_at
        ORDER BY s.kind,s.origin_id ON CONFLICT DO NOTHING
        """)
        .update();
    jdbc.sql(
            """
        UPDATE portal_message m SET invalidated_at = clock_timestamp()
        FROM service_notice n WHERE m.service_notice_id = n.id AND m.invalidated_at IS NULL
          AND NOT EXISTS (SELECT 1 FROM service_notice_source s WHERE s.kind = n.kind AND s.origin_id = n.origin_id)
        """)
        .update();
    jdbc.sql(
            """
        INSERT INTO portal_message (recipient_id,kind,service_notice_id)
        SELECT a.id,'SERVICE_EVENT',n.id
        FROM service_notice n JOIN service_notice_source s ON s.kind = n.kind AND s.origin_id = n.origin_id
        JOIN community_role r ON r.community_id = n.community_id AND r.role = 'RESIDENT'
        JOIN portal_account a ON a.id = r.account_id AND a.account_status = 'ENABLED'
        WHERE %s
        ORDER BY n.id,a.id ON CONFLICT DO NOTHING
        """
                .formatted(ServiceNoticePolicy.visible("n", "a.id")))
        .update();
  }
}
