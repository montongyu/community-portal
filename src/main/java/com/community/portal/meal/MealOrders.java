package com.community.portal.meal;

import com.community.portal.bill.IncidentTypes.Category;
import com.community.portal.calendar.CalendarEntry;
import com.community.portal.calendar.CalendarMonth;
import com.community.portal.calendar.CalendarSource;
import com.community.portal.household.FamilyPermission.Action;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.BusinessList;
import com.community.portal.web.FormText;
import com.community.portal.web.WorkflowProgress;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class MealOrders implements CalendarSource {
  private static final String ORDER =
      """
      SELECT o.id, o.restaurant_id, o.diner_id, o.restaurant_name, o.restaurant_address,
        o.mode, o.status, o.service_date, o.start_time, o.end_time, o.diner_name,
        o.preferences, o.restrictions, o.delivery_address, o.contact_name, o.contact_phone,
        o.courier_account_id, o.updated_at, o.booking_kind, o.created_at
      FROM meal_order o WHERE o.id = :id AND o.community_id = :community
      """;
  private static final String COURIERS =
      """
      SELECT a.id, a.display_name FROM community_role r JOIN portal_account a ON a.id = r.account_id
      WHERE r.community_id = :community AND r.role = 'COURIER' AND a.account_status = 'ENABLED'
        AND r.delivery_enabled
      """;
  private static final String RESIDENT_SCOPE =
      "h.community_id = :community AND (h.owner_account_id = :account OR "
          + MealAccess.GRANT.formatted("o.diner_id")
          + ")";
  static final String UNAVAILABLE_LINES =
      """
      EXISTS (SELECT 1 FROM meal_order_line l JOIN meal_variant v ON v.id=l.variant_id
        JOIN meal_dish d ON d.id=v.dish_id
        LEFT JOIN meal_supply s ON s.variant_id=l.variant_id AND s.slot_id=o.slot_id
        WHERE l.order_id=o.id AND (NOT d.enabled OR NOT v.enabled OR s.status IS DISTINCT FROM 'AVAILABLE'))
      """;
  static final String PENDING_SUBSTITUTION =
      """
      EXISTS (SELECT 1 FROM meal_substitution sub WHERE sub.order_id=o.id AND sub.decision='PENDING')
      """;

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
      Long courierAccountId,
      OffsetDateTime updatedAt,
      MealBooking bookingKind,
      OffsetDateTime createdAt) {
    public String fulfillmentLabel() {
      return bookingKind == null ? mode.label : bookingKind.fulfillmentLabel();
    }
  }

  public record Summary(
      long id,
      String restaurantName,
      MealMode mode,
      MealStatus status,
      LocalDate serviceDate,
      LocalTime startTime,
      LocalTime endTime,
      MealBooking bookingKind,
      String dishNames,
      Long substitutionId,
      boolean canConfirm) {
    public String fulfillmentLabel() {
      return bookingKind == null ? mode.label : bookingKind.fulfillmentLabel();
    }
  }

  public record Event(
      MealStatus status,
      String actorName,
      Role actorRole,
      String note,
      OffsetDateTime occurredAt) {}

  public record Courier(long id, String displayName) {}

  public record DeliveryHandoff(
      long id,
      MealStatus status,
      String restaurant,
      Long currentCourier,
      String courierName,
      List<Courier> candidates) {}

  public DeliveryHandoff deliveryHandoff(long id, Actor actor) {
    actor.requireRole(Role.ADMIN);
    Order order = communityOrder(id, actor, false);
    String current =
        order.courierAccountId() == null
            ? null
            : jdbc.sql("SELECT display_name FROM portal_account WHERE id=:id")
                .param("id", order.courierAccountId())
                .query(String.class)
                .single();
    var candidates =
        order.courierAccountId() != null && canAssign(order)
            ? jdbc.sql(COURIERS + " AND a.id<>:current ORDER BY a.display_name,a.id")
                .param("community", actor.communityId())
                .param("current", order.courierAccountId())
                .query(Courier.class)
                .list()
            : List.<Courier>of();
    return new DeliveryHandoff(
        id, order.status(), order.restaurantName(), order.courierAccountId(), current, candidates);
  }

  public record Detail(
      Order order,
      List<MealCheckout.Line> lines,
      List<Event> events,
      MealStatus next,
      List<Courier> couriers,
      BigDecimal total,
      String preparationBlock,
      Long planId) {}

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
      MealStatus next,
      WorkflowProgress progress) {}

  private final JdbcClient jdbc;
  private final MealAccess access;
  private final MealCatalog catalog;
  private final ZoneId zone;

  public MealOrders(JdbcClient jdbc, MealAccess access, MealCatalog catalog, ZoneId zone) {
    this.jdbc = jdbc;
    this.access = access;
    this.catalog = catalog;
    this.zone = zone;
  }

  @Transactional(
      readOnly = true,
      isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  public BusinessList.Page<Summary> list(BusinessList.Request request, Actor actor) {
    return list(request, actor, false);
  }

  @Transactional(
      readOnly = true,
      isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  public BusinessList.Page<Summary> list(
      BusinessList.Request request, Actor actor, boolean confirmOnly) {
    return list(request, actor, confirmOnly, false);
  }

  @Transactional(
      readOnly = true,
      isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  public BusinessList.Page<Summary> list(
      BusinessList.Request request, Actor actor, boolean confirmOnly, boolean substitutionOnly) {
    if (confirmOnly || substitutionOnly) actor.requireRole(Role.RESIDENT);
    boolean resident = actor.role() == Role.RESIDENT;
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
    var source =
        """
        SELECT o.id,o.restaurant_name,o.mode,o.status,o.service_date,o.start_time,o.end_time,o.booking_kind,
          (SELECT string_agg(distinct l.dish_name, '、' ORDER BY l.dish_name)
             FROM meal_order_line l WHERE l.order_id=o.id) AS dish_names,
          (SELECT s.id FROM meal_substitution s WHERE s.order_id=o.id AND s.decision='PENDING'
             ORDER BY s.id DESC LIMIT 1) AS substitution_id,
          (%s) AS can_confirm
        FROM meal_order o JOIN household h ON h.id = o.household_id
        WHERE o.community_id = :community AND %s
        """
            .formatted(
                resident
                    ? "h.archived_at IS NULL AND ("
                        + RESIDENT_SCOPE.replace(":action", "'CONFIRM'")
                        + ")"
                    : "false",
                scope);
    var options =
        java.util.Arrays.stream(MealStatus.values())
            .map(s -> new BusinessList.Option(s.name(), s.label))
            .toList();
    return BusinessList.read(
        sql -> {
          var query =
              jdbc.sql(sql)
                  .param("community", actor.communityId())
                  .param("account", actor.accountId());
          if (actor.role() == Role.RESIDENT) query.param("action", Action.VIEW_RECORD.name());
          return query;
        },
        source,
        substitutionOnly
            ? "can_confirm AND substitution_id IS NOT NULL"
            : confirmOnly ? "can_confirm" : null,
        new BusinessList.Fields(
            "concat(id,' ',restaurant_name)",
            "service_date",
            "预约日期",
            "status",
            options,
            "status NOT IN ('ARRIVED','DINED','CONFIRMED','CANCELLED')",
            "service_date DESC,id DESC",
            "搜索订单编号或餐厅"),
        request,
        Summary.class);
  }

  boolean hasSimilar(long restaurant, long slot, long diner, Actor actor) {
    return jdbc.sql(
            """
        SELECT EXISTS (SELECT 1 FROM meal_order o JOIN household h ON h.id=o.household_id
        WHERE o.community_id=:community AND o.restaurant_id=:restaurant AND o.slot_id=:slot
          AND o.diner_id=:diner AND o.status NOT IN ('CANCELLED') AND %s)
        """
                .formatted(RESIDENT_SCOPE))
        .param("community", actor.communityId())
        .param("account", actor.accountId())
        .param("action", Action.VIEW_RECORD.name())
        .param("restaurant", restaurant)
        .param("slot", slot)
        .param("diner", diner)
        .query(Boolean.class)
        .single();
  }

  private record CalendarRow(
      long id,
      long dinerId,
      String dinerName,
      MealMode mode,
      MealStatus status,
      LocalDate serviceDate,
      LocalTime startTime,
      LocalTime endTime,
      MealBooking bookingKind) {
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
          bookingKind == null ? mode.label : bookingKind.label,
          new CalendarEntry.Subject("member-" + dinerId, dinerName),
          status.labelFor(mode),
          com.community.portal.web.PortalView.classify("meal", status.name()),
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
                   o.service_date, o.start_time, o.end_time, o.booking_kind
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
        lines.stream().map(MealCheckout.Line::total).reduce(BigDecimal.ZERO, BigDecimal::add),
        actor.role() == Role.RESTAURANT && order.status() == MealStatus.COOKING
            ? preparationBlock(id)
            : "",
        jdbc.sql("SELECT plan_id FROM recurring_occurrence WHERE meal_order_id=:id")
            .param("id", id)
            .query(Long.class)
            .optional()
            .orElse(null));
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
        nextFor(order, actor),
        MealProgress.stage(
            order.status(),
            order.mode(),
            order.bookingKind(),
            false,
            actor.role(),
            nextFor(order, actor),
            "",
            false,
            order.updatedAt()));
  }

  public boolean visible(long id, Actor actor) {
    try {
      authorized(id, actor, Action.VIEW_RECORD, false);
      return true;
    } catch (AccessDeniedException denied) {
      return false;
    } catch (ResponseStatusException missing) {
      if (missing.getStatusCode().value() == 404) return false;
      throw missing;
    }
  }

  @Transactional
  public void assign(long id, long courierId, Long expectedCourier, String reason, Actor actor) {
    Order order;
    if (actor.role() == Role.ADMIN) {
      order = communityOrder(id, actor, true);
      if (order.courierAccountId() == null || expectedCourier == null) {
        throw MealCheckout.conflict("管理员交接仅适用于已有配送员的在办订单。");
      }
    } else {
      actor.requireRole(Role.RESTAURANT);
      order = authorized(id, actor, null, true);
    }
    if (!canAssign(order)) {
      throw MealCheckout.conflict("仅配送员取餐前可以分配或更换；取餐后请上报异常。");
    }
    if (!Objects.equals(order.courierAccountId(), expectedCourier)) {
      throw MealCheckout.conflict("配送员已变更，请刷新订单再处理。");
    }
    if (Objects.equals(order.courierAccountId(), courierId)) {
      throw MealCheckout.conflict("请选择不同的配送员。");
    }
    Courier courier =
        jdbc.sql(COURIERS + " AND a.id = :id FOR SHARE OF r,a")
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
    String note = "分配配送员：" + courier.displayName();
    if (order.courierAccountId() != null) {
      String handoffReason = FormText.required(reason, "更换原因", 70);
      String previous =
          jdbc.sql("SELECT display_name FROM portal_account WHERE id=:id")
              .param("id", order.courierAccountId())
              .query(String.class)
              .single();
      note = "更换配送员：" + previous + " → " + courier.displayName() + "；原因：" + handoffReason;
      jdbc.sql(
              """
          INSERT INTO meal_courier_handoff(order_id,previous_id,successor_id,operator_id,status,reason)
          VALUES(:id,:previous,:next,:operator,:status,:reason)
          """)
          .param("id", id)
          .param("previous", order.courierAccountId())
          .param("next", courierId)
          .param("operator", actor.accountId())
          .param("status", order.status().name())
          .param("reason", handoffReason)
          .update();
    }
    event(id, order.status(), actor, note);
  }

  @Transactional
  public void advance(long id, MealStatus desired, Actor actor) {
    actor.requireRole(desired.operator);
    Order order = authorized(id, actor, Action.CONFIRM, true);
    if (order.status().next(order.mode()) != desired) {
      throw MealCheckout.conflict("当前订单不能执行此操作，请刷新查看最新进度。");
    }
    if (desired == MealStatus.READY) {
      catalog.lockMenu(order.restaurantId(), false);
      String block = preparationBlock(id);
      if (!block.isEmpty()) throw MealCheckout.conflict(block);
    }
    jdbc.sql(
            "UPDATE meal_order SET status = :status, updated_at = CURRENT_TIMESTAMP WHERE id = :id")
        .param("status", desired.name())
        .param("id", id)
        .update();
    event(id, desired, actor, desired.labelFor(order.mode()));
  }

  private String preparationBlock(long id) {
    return jdbc.sql(
            """
        SELECT CASE WHEN %s THEN '仍有待确认的替换，请等候用户处理，或撤回旧提案后重新提出。'
          WHEN %s THEN '原单仍有售罄或不可供的规格，请重新提替换、恢复供应或转异常。'
          ELSE '' END FROM meal_order o WHERE o.id=:id
        """
                .formatted(PENDING_SUBSTITUTION, UNAVAILABLE_LINES))
        .param("id", id)
        .query(String.class)
        .single();
  }

  public boolean stockIssue(long id) {
    return !preparationBlock(id).isEmpty();
  }

  public List<Category> reportKinds(long id, Actor actor, boolean lock) {
    if (actor.role() != Role.RESTAURANT && actor.role() != Role.COURIER) return List.of();
    Order order = authorized(id, actor, Action.VIEW_RECORD, lock);
    var categories = new java.util.ArrayList<Category>();
    var state = order.status();
    if (actor.role() == Role.RESTAURANT
        && List.of(MealStatus.RESERVED, MealStatus.ACCEPTED, MealStatus.COOKING).contains(state)) {
      if (lock) catalog.lockMenu(order.restaurantId(), false);
      if (stockIssue(id)) categories.add(Category.SOLD_OUT);
    }
    if (state != MealStatus.DELIVERED && state.next(order.mode()) != null && late(order)) {
      categories.add(Category.MEAL_LATE);
    }
    if (order.mode() == MealMode.DELIVERY
        && (state == MealStatus.PICKED_UP
            || state == MealStatus.IN_TRANSIT
            || (state == MealStatus.READY && actor.role() == Role.RESTAURANT))) {
      categories.add(Category.DELIVERY_FAILED);
      if (state != MealStatus.READY) categories.add(Category.NO_RECIPIENT);
    }
    return List.copyOf(categories);
  }

  static String nextStep(MealStatus status, MealMode mode, Long courier) {
    return switch (status) {
      case RESERVED -> "接单";
      case ACCEPTED -> "开始制作";
      case COOKING -> "登记制作完成";
      case READY -> mode == MealMode.DINE_IN ? "登记到店" : courier == null ? "分配配送员" : "等待配送员取餐";
      case PICKED_UP -> "配送员登记配送中";
      case IN_TRANSIT -> "配送员登记送达";
      case DELIVERED -> "待居民确认";
      case ARRIVED, DINED, CONFIRMED, CANCELLED -> "查看订单历史";
    };
  }

  boolean late(Order order) {
    return order.serviceDate().atTime(order.endTime()).isBefore(LocalDateTime.now(zone));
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
    Order order = communityOrder(id, actor, lock);
    switch (actor.role()) {
      case RESIDENT -> access.requireDiner(order.dinerId(), action, actor, lock);
      case RESTAURANT -> {
        if (lock) catalog.lockMenu(order.restaurantId(), true);
        access.restaurant(order.restaurantId(), actor);
      }
      case COURIER -> {
        if (!Objects.equals(order.courierAccountId(), actor.accountId())) {
          throw MealAccess.notFound("未找到分配给当前配送员的订单。");
        }
      }
      default -> throw new AccessDeniedException("当前角色无权访问助餐订单。");
    }
    return order;
  }

  private Order communityOrder(long id, Actor actor, boolean lock) {
    return jdbc.sql(ORDER + (lock ? " FOR UPDATE" : ""))
        .param("id", id)
        .param("community", actor.communityId())
        .query(Order.class)
        .optional()
        .orElseThrow(() -> MealAccess.notFound("未找到可访问的助餐订单。"));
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
        && List.of(MealStatus.ACCEPTED, MealStatus.COOKING, MealStatus.READY)
            .contains(order.status());
  }
}
