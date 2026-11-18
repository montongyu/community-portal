package com.community.portal.meal;

import com.community.portal.calendar.CalendarEntry;
import com.community.portal.calendar.CalendarMonth;
import com.community.portal.calendar.CalendarSource;
import com.community.portal.household.FamilyPermission.Action;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MealOrders implements CalendarSource {
  private static final String ORDER =
      """
      SELECT o.id, o.restaurant_id, o.diner_id, o.restaurant_name, o.restaurant_address,
        o.mode, o.status, o.service_date, o.start_time, o.end_time, o.diner_name,
        o.preferences, o.restrictions, o.delivery_address, o.contact_name, o.contact_phone,
        o.courier_account_id
      FROM meal_order o WHERE o.id = :id AND o.community_id = :community
      """;
  private static final String COURIERS =
      """
      SELECT a.id, a.display_name FROM community_role r JOIN portal_account a ON a.id = r.account_id
      WHERE r.community_id = :community AND r.role = 'COURIER' AND a.account_status = 'ENABLED'
      """;
  private static final String RESIDENT_SCOPE =
      "h.community_id = :community AND (h.owner_account_id = :account OR "
          + MealAccess.GRANT.formatted("o.diner_id")
          + ")";

  public record Order(
      long id,
      long restaurantId,
      long dinerId,
      String restaurantName,
      String restaurantAddress,
      MealMode mode,
      MealStatus status,
      LocalDate serviceDate,
      LocalTime startTime,
      LocalTime endTime,
      String dinerName,
      String preferences,
      String restrictions,
      String deliveryAddress,
      String contactName,
      String contactPhone,
      Long courierAccountId) {}

  public record Summary(
      long id,
      String restaurantName,
      MealMode mode,
      MealStatus status,
      LocalDate serviceDate,
      LocalTime startTime,
      LocalTime endTime) {}

  public record Event(
      MealStatus status,
      String actorName,
      Role actorRole,
      String note,
      OffsetDateTime occurredAt) {}

  public record Courier(long id, String displayName) {}

  public record Detail(
      Order order,
      List<MealCheckout.Line> lines,
      List<Event> events,
      MealStatus next,
      List<Courier> couriers,
      BigDecimal total) {}

  public record CourierDetail(
      long id,
      String restaurantName,
      String restaurantAddress,
      String deliveryAddress,
      String contactName,
      String contactPhone,
      LocalDate serviceDate,
      LocalTime startTime,
      LocalTime endTime,
      MealStatus status,
      MealStatus next) {}

  private final JdbcClient jdbc;
  private final MealAccess access;

  public MealOrders(JdbcClient jdbc, MealAccess access) {
    this.jdbc = jdbc;
    this.access = access;
  }

  public List<Summary> list(Actor actor) {
    String scope =
        switch (actor.role()) {
          case RESIDENT -> RESIDENT_SCOPE;
          case RESTAURANT ->
              """
          EXISTS (SELECT 1 FROM meal_restaurant_staff s
            WHERE s.restaurant_id = o.restaurant_id AND s.account_id = :account)
          """;
          case COURIER -> "o.courier_account_id = :account";
          default -> throw new AccessDeniedException("当前角色无权查看助餐订单。");
        };
    var query =
        jdbc.sql(
                """
        SELECT o.id, o.restaurant_name, o.mode, o.status, o.service_date, o.start_time, o.end_time
        FROM meal_order o JOIN household h ON h.id = o.household_id
        WHERE o.community_id = :community AND %s ORDER BY o.id DESC
        """
                    .formatted(scope))
            .param("community", actor.communityId())
            .param("account", actor.accountId());
    if (actor.role() == Role.RESIDENT) {
      query.param("action", Action.VIEW_RECORD.name());
    }
    return query.query(Summary.class).list();
  }

  private record CalendarRow(
      long id,
      long dinerId,
      String dinerName,
      MealMode mode,
      MealStatus status,
      LocalDate serviceDate,
      LocalTime startTime,
      LocalTime endTime) {
    CalendarEntry entry() {
      String next =
          switch (status) {
            case RESERVED -> "等待餐厅接单";
            case READY -> mode == MealMode.DINE_IN ? "按预约时段到店" : "等待配送员取餐";
            case DELIVERED -> "待用户确认收餐";
            default -> "";
          };
      return new CalendarEntry(
          CalendarEntry.Category.MEAL,
          id,
          mode.label,
          new CalendarEntry.Subject("member-" + dinerId, dinerName),
          status.labelFor(mode),
          next,
          serviceDate.atTime(startTime),
          serviceDate.atTime(endTime));
    }
  }

  @Override
  public List<CalendarEntry> calendarEntries(CalendarMonth month, Actor resident) {
    resident.requireRole(Role.RESIDENT);
    return jdbc
        .sql(
            """
            SELECT o.id, o.diner_id, i.name AS diner_name, o.mode, o.status,
                   o.service_date, o.start_time, o.end_time
            FROM meal_order o JOIN household h ON h.id = o.household_id
            JOIN household_item i ON i.household_id = h.id AND i.id = o.diner_id
            WHERE o.community_id = :community AND i.kind = 'MEMBER' AND o.status <> 'CANCELLED'
              AND o.service_date >= :start AND o.service_date < :end AND
            """
                + RESIDENT_SCOPE)
        .param("community", resident.communityId())
        .param("account", resident.accountId())
        .param("action", Action.VIEW_RECORD.name())
        .param("start", month.firstDay())
        .param("end", month.nextMonthFirstDay())
        .query(CalendarRow.class)
        .list()
        .stream()
        .map(CalendarRow::entry)
        .toList();
  }

  @Transactional(readOnly = true)
  public Detail detail(long id, Actor actor) {
    if (actor.role() != Role.RESIDENT && actor.role() != Role.RESTAURANT) {
      throw new AccessDeniedException("当前身份无权查看就餐资料。");
    }
    Order order = authorized(id, actor, Action.VIEW_RECORD, false);
    List<MealCheckout.Line> lines =
        jdbc.sql(
                """
        SELECT variant_id, dish_name, ingredients, portion, texture, unit_price, quantity
        FROM meal_order_line WHERE order_id = :id ORDER BY variant_id
        """)
            .param("id", id)
            .query(MealCheckout.Line.class)
            .list();
    List<Event> history =
        jdbc.sql(
                """
        SELECT status, actor_name, actor_role, note, occurred_at FROM meal_event WHERE order_id = :id ORDER BY id
        """)
            .param("id", id)
            .query(Event.class)
            .list();
    MealStatus next = nextFor(order, actor);
    if (next == MealStatus.CONFIRMED && !canConfirm(order, actor)) {
      next = null;
    }
    List<Courier> couriers =
        actor.role() == Role.RESTAURANT && canAssign(order)
            ? jdbc.sql(COURIERS + " ORDER BY a.id")
                .param("community", actor.communityId())
                .query(Courier.class)
                .list()
            : List.of();
    return new Detail(
        order,
        lines,
        history,
        next,
        couriers,
        lines.stream().map(MealCheckout.Line::total).reduce(BigDecimal.ZERO, BigDecimal::add));
  }

  @Transactional(readOnly = true)
  public CourierDetail courier(long id, Actor actor) {
    actor.requireRole(Role.COURIER);
    Order order = authorized(id, actor, null, false);
    return new CourierDetail(
        id,
        order.restaurantName(),
        order.restaurantAddress(),
        order.deliveryAddress(),
        order.contactName(),
        order.contactPhone(),
        order.serviceDate(),
        order.startTime(),
        order.endTime(),
        order.status(),
        nextFor(order, actor));
  }

  public boolean visible(long id, Actor actor) {
    try {
      authorized(id, actor, Action.VIEW_RECORD, false);
      return true;
    } catch (AccessDeniedException denied) {
      return false;
    }
  }

  @Transactional
  public void assign(long id, long courierId, Actor actor) {
    actor.requireRole(Role.RESTAURANT);
    Order order = authorized(id, actor, null, true);
    if (!canAssign(order)) {
      throw MealCheckout.conflict("该订单当前无法分配配送员。");
    }
    Courier courier =
        jdbc.sql(COURIERS + " AND a.id = :id FOR SHARE OF r")
            .param("community", actor.communityId())
            .param("id", courierId)
            .query(Courier.class)
            .optional()
            .orElseThrow(() -> MealCatalog.invalid("请选择本社区的配送员。"));
    jdbc.sql(
            """
        UPDATE meal_order SET courier_account_id = :courier, updated_at = CURRENT_TIMESTAMP WHERE id = :id
        """)
        .param("courier", courierId)
        .param("id", id)
        .update();
    event(id, order.status(), actor, "分配配送员：" + courier.displayName());
  }

  @Transactional
  public void advance(long id, MealStatus desired, Actor actor) {
    actor.requireRole(desired.operator);
    Order order = authorized(id, actor, Action.CONFIRM, true);
    if (desired == MealStatus.READY
        && jdbc.sql(
                """
        SELECT EXISTS (SELECT 1 FROM meal_substitution WHERE order_id = :id AND decision = 'PENDING')
        """)
            .param("id", id)
            .query(Boolean.class)
            .single()) {
      throw MealCheckout.conflict("请先等待用户处理菜品替换提案。");
    }
    if (order.status().next(order.mode()) != desired) {
      throw MealCheckout.conflict("当前订单不能执行此操作，请刷新查看最新进度。");
    }
    jdbc.sql(
            "UPDATE meal_order SET status = :status, updated_at = CURRENT_TIMESTAMP WHERE id = :id")
        .param("status", desired.name())
        .param("id", id)
        .update();
    event(id, desired, actor, desired.labelFor(order.mode()));
  }

  void event(long id, MealStatus status, Actor actor, String note) {
    jdbc.sql(
            """
        INSERT INTO meal_event (order_id, status, actor_account_id, actor_name, actor_role, note)
        VALUES (:id, :status, :actor, :name, :role, :note)
        """)
        .param("id", id)
        .param("status", status.name())
        .param("actor", actor.accountId())
        .param("name", actor.displayName())
        .param("role", actor.role().name())
        .param("note", note)
        .update();
  }

  Order authorized(long id, Actor actor, Action action, boolean lock) {
    Order order =
        jdbc.sql(ORDER + (lock ? " FOR UPDATE" : ""))
            .param("id", id)
            .param("community", actor.communityId())
            .query(Order.class)
            .optional()
            .orElseThrow(() -> MealAccess.notFound("未找到可访问的助餐订单。"));
    switch (actor.role()) {
      case RESIDENT -> access.requireDiner(order.dinerId(), action, actor, lock);
      case RESTAURANT -> access.restaurant(order.restaurantId(), actor);
      case COURIER -> {
        if (!Objects.equals(order.courierAccountId(), actor.accountId())) {
          throw MealAccess.notFound("未找到分配给当前配送员的订单。");
        }
      }
      default -> throw new AccessDeniedException("当前角色无权访问助餐订单。");
    }
    return order;
  }

  Order occurrenceOrder(long id, Action action, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return authorized(id, actor, action, true);
  }

  boolean canConfirm(Order order, Actor actor) {
    try {
      access.requireDiner(order.dinerId(), Action.CONFIRM, actor, false);
      return true;
    } catch (AccessDeniedException denied) {
      return false;
    }
  }

  private MealStatus nextFor(Order order, Actor actor) {
    MealStatus next = order.status().next(order.mode());
    return next != null && next.operator == actor.role() ? next : null;
  }

  private boolean canAssign(Order order) {
    return order.mode() == MealMode.DELIVERY
        && order.courierAccountId() == null
        && List.of(MealStatus.ACCEPTED, MealStatus.COOKING, MealStatus.READY)
            .contains(order.status());
  }
}
