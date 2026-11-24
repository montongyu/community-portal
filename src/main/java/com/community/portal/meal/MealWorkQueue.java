package com.community.portal.meal;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.BusinessList;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class MealWorkQueue {
  public enum Stage {
    NEW("待接单"),
    PREPARING("制作中"),
    HANDOVER("待到店／待配送"),
    FOLLOW_UP("待跟进"),
    FINISHED("已完成");

    public final String label;

    Stage(String label) {
      this.label = label;
    }
  }

  public enum Focus {
    ASSIGN,
    PICKUP
  }

  public record Filter(
      Stage stage,
      @DateTimeFormat(iso = ISO.DATE) LocalDate date,
      Long restaurantId,
      MealMode mode,
      Focus focus) {}

  public record Work(
      long id,
      String restaurantName,
      MealMode mode,
      MealBooking bookingKind,
      MealStatus status,
      LocalDate serviceDate,
      LocalTime startTime,
      LocalTime endTime,
      Stage stage,
      Long courierId,
      boolean shortSupply) {
    public String fulfillmentLabel() {
      return bookingKind == null ? mode.label : bookingKind.fulfillmentLabel();
    }

    public String nextStep() {
      if (shortSupply) return "核对当前供应并处理替换";
      return MealOrders.nextStep(status, mode, courierId);
    }
  }

  private final JdbcClient jdbc;
  private final ZoneId zone;

  MealWorkQueue(JdbcClient jdbc, ZoneId zone) {
    this.jdbc = jdbc;
    this.zone = zone;
  }

  @org.springframework.transaction.annotation.Transactional(
      readOnly = true,
      isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  public BusinessList.Page<Work> list(Filter filter, BusinessList.Request request, Actor actor) {
    actor.requireRole(Role.RESTAURANT);
    var sql =
        """
        WITH work AS (
          SELECT o.id,o.restaurant_id,o.restaurant_name,o.mode,o.booking_kind,o.status,o.service_date,o.start_time,o.end_time,
            o.courier_account_id AS courier_id, supply.short_supply,
            CASE WHEN o.status IN ('ARRIVED','DINED','CONFIRMED','CANCELLED') THEN 'FINISHED'
              WHEN supply.short_supply OR o.status='DELIVERED' OR o.service_date + o.end_time < :now
                OR EXISTS (SELECT 1 FROM incident_case c WHERE c.meal_order_id=o.id
                   AND c.status NOT IN ('RESOLVED','CLOSED')) THEN 'FOLLOW_UP'
              WHEN o.status='RESERVED' THEN 'NEW'
              WHEN o.status IN ('ACCEPTED','COOKING') THEN 'PREPARING'
              ELSE 'HANDOVER' END AS stage
          FROM meal_order o CROSS JOIN LATERAL (
            SELECT o.status IN ('RESERVED','ACCEPTED','COOKING') AND (%s OR %s) AS short_supply
          ) supply
          WHERE o.community_id=:community AND EXISTS (
            SELECT 1 FROM meal_restaurant_staff s WHERE s.restaurant_id=o.restaurant_id AND s.account_id=:staff)
        )
        SELECT * FROM work
        """
            .formatted(MealOrders.PENDING_SUBSTITUTION, MealOrders.UNAVAILABLE_LINES);
    return BusinessList.read(
        statement ->
            jdbc.sql(statement)
                .param("staff", actor.accountId())
                .param("community", actor.communityId())
                .param("now", LocalDateTime.now(zone))
                .param(
                    "stage", filter.stage() == null ? null : filter.stage().name(), Types.VARCHAR)
                .param("date", filter.date(), Types.DATE)
                .param("restaurant", filter.restaurantId(), Types.BIGINT)
                .param("mode", filter.mode() == null ? null : filter.mode().name(), Types.VARCHAR)
                .param(
                    "focus", filter.focus() == null ? null : filter.focus().name(), Types.VARCHAR),
        sql,
        "(:stage IS NULL OR stage=:stage) AND (:date IS NULL OR service_date=:date)"
            + " AND (:restaurant IS NULL OR restaurant_id=:restaurant) AND (:mode IS NULL OR mode=:mode)"
            + """
              AND (:focus IS NULL OR (stage='HANDOVER' AND status='READY' AND mode='DELIVERY'
                AND ((:focus='ASSIGN' AND courier_id IS NULL) OR (:focus='PICKUP' AND courier_id IS NOT NULL))))
              """,
        new BusinessList.Fields(
            "concat(id,' ',restaurant_name)",
            "service_date",
            "预约日期",
            null,
            List.of(),
            "stage<>'FINISHED'",
            "CASE WHEN stage='FINISHED' THEN 1 ELSE 0 END,"
                + " CASE WHEN stage='FINISHED' THEN service_date END DESC,"
                + " CASE WHEN stage<>'FINISHED' THEN service_date END,start_time,id",
            "搜索订单编号或餐厅"),
        request,
        Work.class);
  }
}
