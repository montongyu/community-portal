package com.community.portal.repair;

import com.community.portal.identity.Actor;
import com.community.portal.web.FormText;
import java.sql.Types;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class RepairBookings {
  private static final String AUTHORIZED =
      """
      h.owner_account_id = :account OR EXISTS (
        SELECT 1 FROM family_grant g
        WHERE g.household_id = h.id AND g.item_id = b.item_id
          AND g.grantee_account_id = :account AND g.area = 'CONVENIENCE'
          AND g.revoked_at IS NULL AND %s
      )
      """;
  private static final String VIEW =
      AUTHORIZED.formatted(
          """
      (g.action IN ('VIEW_RECORD', 'CONFIRM')
        OR (g.action = 'CREATE_SERVICE' AND r.reporter_account_id = :account))
      """);
  static final String RESIDENT_VIEW =
      """
      (
        ((r.service_category NOT IN ('WATER_DELIVERY', 'PRIVATE_DRAINAGE') OR b.household_id IS NULL)
          AND r.reporter_account_id = :account)
        OR (r.service_category IN ('WATER_DELIVERY', 'PRIVATE_DRAINAGE')
          AND b.household_id IS NOT NULL AND (%s))
      )
      """
          .formatted(VIEW);
  private static final String CONFIRM = AUTHORIZED.formatted("g.action = 'CONFIRM'");
  static final String RESIDENT_CONFIRM =
      """
      ((b.household_id IS NULL AND r.reporter_account_id = :account)
      OR (b.household_id IS NOT NULL AND (%s)))
      """
          .formatted(CONFIRM);
  private static final String SUBJECTS =
      """
      SELECT h.id AS household_id, b.id AS item_id, h.name AS household_name, b.name AS name
      FROM household_item b JOIN household h ON h.id = b.household_id
      WHERE h.community_id = :community AND b.kind = 'MEMBER' AND h.archived_at IS NULL AND (
        h.owner_account_id = :account OR EXISTS (
          SELECT 1 FROM family_grant g
          WHERE g.household_id = h.id AND g.item_id = b.id AND g.grantee_account_id = :account
            AND g.area = 'CONVENIENCE' AND g.action = 'CREATE_SERVICE' AND g.revoked_at IS NULL
        )
      )
      """;

  private final JdbcClient jdbc;
  private final ZoneId zone;

  RepairBookings(JdbcClient jdbc, ZoneId zone) {
    this.jdbc = jdbc;
    this.zone = zone;
  }

  public record Subject(long householdId, long itemId, String householdName, String name) {}

  public record Booking(
      String address,
      OffsetDateTime startsAt,
      OffsetDateTime endsAt,
      String waterSpec,
      Integer waterQuantity,
      boolean exchangeBucket,
      int startedRound) {}

  public record Form(
      Long itemId,
      String address,
      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startsAt,
      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime endsAt,
      String spec,
      Integer quantity,
      Boolean exchangeBucket,
      String obstruction,
      String symptoms) {}

  List<Subject> subjects(Actor actor) {
    return subjectQuery(SUBJECTS + " ORDER BY h.name, b.name", actor).query(Subject.class).list();
  }

  private JdbcClient.StatementSpec subjectQuery(String sql, Actor actor) {
    return jdbc.sql(sql)
        .param("community", actor.communityId())
        .param("account", actor.accountId());
  }

  String description(Form form, RepairCategory category) {
    return switch (category) {
      case WATER_DELIVERY -> "预约桶装水配送";
      case PRIVATE_DRAINAGE -> FormText.required(form.symptoms(), "堵塞现象", 1200);
      default -> throw invalid("请选择一种便民服务。");
    };
  }

  void save(long order, RepairCategory category, Form form, Actor actor) {
    Subject subject =
        form.itemId() == null
            ? null
            : subjectQuery(SUBJECTS + " AND b.id = :item FOR SHARE OF h", actor)
                .param("item", form.itemId())
                .query(Subject.class)
                .optional()
                .orElseThrow(() -> new AccessDeniedException("当前账号没有该成员的便民服务代办权限。"));
    if (form.startsAt() == null
        || form.endsAt() == null
        || !form.startsAt().isBefore(form.endsAt())
        || !form.startsAt().toLocalDate().equals(form.endsAt().toLocalDate())
        || form.startsAt().isBefore(LocalDateTime.now(zone))) {
      throw invalid("请选择未来同一天内的有效预约起止时间。");
    }
    String spec = null;
    Integer quantity = null;
    if (category == RepairCategory.WATER_DELIVERY) {
      spec = FormText.required(form.spec(), "品牌和规格", 120);
      quantity = form.quantity();
      if (quantity == null || quantity < 1 || quantity > 99) {
        throw invalid("送水数量须在 1 至 99 桶之间。");
      }
    }
    jdbc.sql(
            """
        INSERT INTO repair_booking (order_id, household_id, item_id, address, starts_at, ends_at,
          water_spec, water_quantity, exchange_bucket)
        VALUES (:order, :household, :item, :address, :start, :end, :spec, :qty, :exchange)
        """)
        .param("order", order)
        .param("household", subject == null ? null : subject.householdId(), Types.BIGINT)
        .param("item", subject == null ? null : subject.itemId(), Types.BIGINT)
        .param("address", FormText.required(form.address(), "服务地址", 250))
        .param("start", form.startsAt().atZone(zone).toOffsetDateTime())
        .param("end", form.endsAt().atZone(zone).toOffsetDateTime())
        .param("spec", spec, Types.VARCHAR)
        .param("qty", quantity, Types.INTEGER)
        .param("exchange", spec != null && Boolean.TRUE.equals(form.exchangeBucket()))
        .update();
  }

  boolean allowed(RepairOrder order, Actor actor, boolean confirm) {
    String scope = confirm ? RESIDENT_CONFIRM : RESIDENT_VIEW;
    return jdbc.sql(
            """
        SELECT 1 FROM repair_order r
        JOIN repair_booking b ON b.order_id = r.id
        LEFT JOIN household h ON h.id = b.household_id
        WHERE r.id = :order AND
        """
                + scope)
        .param("order", order.getId())
        .param("account", actor.accountId())
        .query(Integer.class)
        .optional()
        .isPresent();
  }

  boolean activeHousehold(long orderId, boolean lock) {
    return !jdbc.sql(
            """
        SELECT h.archived_at IS NOT NULL FROM repair_booking b
        JOIN household h ON h.id = b.household_id WHERE b.order_id = :order
        """
                + (lock ? " FOR SHARE OF h" : ""))
        .param("order", orderId)
        .query(Boolean.class)
        .optional()
        .orElse(false);
  }

  Booking find(long orderId) {
    return jdbc.sql(
            """
        SELECT address, starts_at, ends_at, water_spec, water_quantity, exchange_bucket, started_round
        FROM repair_booking WHERE order_id = :order
        """)
        .param("order", orderId)
        .query(Booking.class)
        .optional()
        .orElse(null);
  }

  void begin(RepairOrder order) {
    if (jdbc.sql(
                """
        UPDATE repair_booking SET started_round = :round
        WHERE order_id = :order AND started_round < :round
        """)
            .param("round", order.getRoundNo())
            .param("order", order.getId())
            .update()
        == 0) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "本轮预约已开始，请刷新页面。");
    }
  }

  private ResponseStatusException invalid(String message) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
  }
}
