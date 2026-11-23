package com.community.portal.meal;

import com.community.portal.household.FamilyPermission.Action;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.FormText;
import java.math.BigDecimal;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class MealCheckout {
  public record Form(
      long itemId,
      long slotId,
      MealMode mode,
      String contactName,
      String contactPhone,
      String deliveryAddress,
      MealBooking bookingKind) {
    public Form(
        long itemId,
        long slotId,
        MealMode mode,
        String contactName,
        String contactPhone,
        String deliveryAddress) {
      this(itemId, slotId, mode, contactName, contactPhone, deliveryAddress, null);
    }
  }

  public record Request(Form form, Map<Long, Integer> quantities) {
    public Request {
      quantities = Map.copyOf(quantities);
    }
  }

  public record Line(
      long variantId,
      String dishName,
      String ingredients,
      String portion,
      String texture,
      BigDecimal unitPrice,
      int quantity) {
    public BigDecimal total() {
      return unitPrice.multiply(BigDecimal.valueOf(quantity));
    }
  }

  public record Preview(
      MealAccess.Restaurant restaurant,
      MealCatalog.Slot slot,
      long householdId,
      long dinerId,
      String dinerName,
      String preferences,
      String restrictions,
      MealMode mode,
      String deliveryAddress,
      String contactName,
      String contactPhone,
      MealBooking bookingKind,
      List<Line> lines) {
    public BigDecimal total() {
      return lines.stream().map(Line::total).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
  }

  public record Review(
      UUID token, long accountId, long communityId, Request request, Preview preview) {}

  public record PlanOption(
      long restaurantId, String restaurantName, long variantId, String label) {}

  public record PlanSetup(
      long restaurantId,
      MealMode mode,
      Map<Long, Integer> quantities,
      String contactName,
      String contactPhone) {}

  private final JdbcClient jdbc;
  private final MealAccess access;
  private final MealCatalog catalog;
  private final MealOrders orders;
  private final MealInventory inventory;

  public MealCheckout(
      JdbcClient jdbc,
      MealAccess access,
      MealCatalog catalog,
      MealOrders orders,
      MealInventory inventory) {
    this.jdbc = jdbc;
    this.access = access;
    this.catalog = catalog;
    this.orders = orders;
    this.inventory = inventory;
  }

  @Transactional(readOnly = true)
  public Review review(long restaurantId, Request request, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    var restaurant = access.available(restaurantId, actor);
    var diner = access.requireDiner(request.form().itemId(), Action.CREATE_SERVICE, actor, false);
    return new Review(
        UUID.randomUUID(),
        actor.accountId(),
        actor.communityId(),
        request,
        validate(restaurant, request, diner, bookingAddress(request.form()), false, 0));
  }

  @Transactional
  public long reserve(Review review, Actor actor) {
    if (review == null
        || review.accountId() != actor.accountId()
        || review.communityId() != actor.communityId()) {
      throw conflict("核对页已失效，请返回菜单重新核对。");
    }
    actor.requireRole(Role.RESIDENT);
    long restaurantId = review.preview().restaurant().id();
    access.restaurant(restaurantId, actor);
    var diner =
        access.requireDiner(review.request().form().itemId(), Action.CREATE_SERVICE, actor, true);
    catalog.lockMenu(restaurantId, true);
    var previous = existing(review, actor);
    if (previous != null) {
      return previous;
    }
    Preview current =
        validate(
            access.available(restaurantId, actor),
            review.request(),
            diner,
            bookingAddress(review.request().form()),
            true,
            0);
    if (!current.equals(review.preview())) {
      throw conflict("菜单或就餐人信息刚有变更，请重新选择并核对。");
    }
    return save(current, review.token(), actor);
  }

  public List<PlanOption> planOptions(Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return jdbc.sql(
            """
            SELECT r.id AS restaurant_id, r.name AS restaurant_name, v.id AS variant_id,
                   concat(r.name, ' · ', d.name, ' · ', v.portion, ' · ', v.texture) AS label
            FROM meal_restaurant r JOIN meal_dish d ON d.restaurant_id = r.id
            JOIN meal_variant v ON v.dish_id = d.id
            WHERE r.community_id = :community AND r.enabled AND v.enabled AND d.enabled
            ORDER BY r.name, d.name, v.id
            """)
        .param("community", actor.communityId())
        .query(PlanOption.class)
        .list();
  }

  public void validatePlan(PlanSetup setup, Actor actor) {
    if (setup.restaurantId() == 0) {
      throw MealCatalog.invalid("请选择餐厅。");
    }
    access.available(setup.restaurantId(), actor);
    FormText.required(setup.contactName(), "联系人", 80);
    FormText.required(setup.contactPhone(), "联系方式", 80);
    if (setup.mode() == null
        || setup.quantities().isEmpty()
        || setup.quantities().size() > 20
        || setup.quantities().values().stream().anyMatch(qty -> qty < 1 || qty > 99)) {
      throw MealCatalog.invalid("请选择就餐方式和 1 至 20 种规格，每种 1 至 99 份。");
    }
    setup
        .quantities()
        .keySet()
        .forEach(
            id -> {
              var option = catalog.option(setup.restaurantId(), 0, id, false);
              if (!option.enabled() || !option.dishEnabled()) {
                throw MealCatalog.invalid("计划包含已下架的菜品或已停用的规格，请重新选择。");
              }
            });
  }

  public void validatePlanForSave(PlanSetup setup, Actor actor) {
    access.restaurant(setup.restaurantId(), actor);
    catalog.lockMenu(setup.restaurantId(), false);
    validatePlan(setup, actor);
  }

  @Transactional
  public long reserveOccurrence(
      long item,
      LocalDate date,
      LocalTime start,
      LocalTime end,
      PlanSetup setup,
      UUID token,
      Actor actor) {
    var diner = access.requireDiner(item, Action.CREATE_SERVICE, actor, true);
    access.restaurant(setup.restaurantId(), actor);
    catalog.lockMenu(setup.restaurantId(), true);
    Long prior = existing(token, actor);
    if (prior != null) return prior;
    var restaurant = access.available(setup.restaurantId(), actor);
    long slot = occurrenceSlot(restaurant.id(), date, start, end);
    var request =
        new Request(
            new Form(item, slot, setup.mode(), setup.contactName(), setup.contactPhone(), null),
            setup.quantities());
    return save(
        validate(restaurant, request, diner, planAddress(setup.mode(), diner), true, 0),
        token,
        actor);
  }

  @Transactional
  public boolean changeOccurrence(
      long id,
      boolean reschedule,
      LocalDate date,
      LocalTime start,
      LocalTime end,
      String reason,
      Actor resident,
      Actor approver) {
    var order =
        orders.occurrenceOrder(id, reschedule ? Action.RESCHEDULE : Action.CANCEL, resident);
    if (!catalog.bookable(
            new MealCatalog.Slot(0, order.serviceDate(), order.startTime(), order.endTime(), true))
        || (order.status() != MealStatus.RESERVED && order.status() != MealStatus.ACCEPTED)) {
      throw conflict("已开始或已结束的订单不能在周期计划中变更。");
    }
    if (approver == null && order.status() == MealStatus.ACCEPTED) {
      return false;
    }
    if (approver != null) {
      approver.requireRole(Role.RESTAURANT);
      access.restaurant(order.restaurantId(), approver);
    }
    Actor operator = approver == null ? resident : approver;
    MealStatus status = order.status();
    if (reschedule) {
      var diner = access.requireDiner(order.dinerId(), Action.RESCHEDULE, resident, true);
      catalog.lockMenu(order.restaurantId(), true);
      var restaurant = access.available(order.restaurantId(), resident);
      long slot = occurrenceSlot(restaurant.id(), date, start, end);
      Map<Long, Integer> quantities =
          jdbc
              .sql(
                  """
          SELECT variant_id, quantity FROM meal_order_line WHERE order_id = :order
          """)
              .param("order", id)
              .query((rs, row) -> Map.entry(rs.getLong(1), rs.getInt(2)))
              .list()
              .stream()
              .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
      var request =
          new Request(
              new Form(
                  order.dinerId(),
                  slot,
                  order.mode(),
                  order.contactName(),
                  order.contactPhone(),
                  null),
              quantities);
      validate(restaurant, request, diner, planAddress(order.mode(), diner), true, id);
      jdbc.sql(
              """
          UPDATE meal_order SET slot_id = :slot, service_date = :day, start_time = :start,
            end_time = :end, updated_at = CURRENT_TIMESTAMP WHERE id = :id
          """)
          .param("slot", slot)
          .param("day", date)
          .param("start", start)
          .param("end", end)
          .param("id", id)
          .update();
    } else {
      status = MealStatus.CANCELLED;
      jdbc.sql(
              """
          UPDATE meal_order SET status = 'CANCELLED', updated_at = CURRENT_TIMESTAMP WHERE id = :id
          """)
          .param("id", id)
          .update();
    }
    String message = (reschedule ? "周期安排改约：" : "周期安排取消：") + reason;
    if (message.length() > 250) {
      message = message.substring(0, 250);
    }
    orders.event(id, status, operator, message);
    return true;
  }

  private long occurrenceSlot(long restaurant, LocalDate date, LocalTime start, LocalTime end) {
    return jdbc.sql(
            """
        SELECT id FROM meal_slot
        WHERE restaurant_id = :restaurant AND service_date = :date
          AND start_time = :start AND end_time = :end
        """)
        .param("restaurant", restaurant)
        .param("date", date)
        .param("start", start)
        .param("end", end)
        .query(Long.class)
        .optional()
        .orElseThrow(() -> conflict("餐厅当天没有与计划时段匹配的开放预约。"));
  }

  private long save(Preview current, UUID token, Actor actor) {
    var saved =
        jdbc.sql(
                """
        INSERT INTO meal_order (community_id, restaurant_id, slot_id, household_id, diner_id,
          created_by, request_key, mode, status, restaurant_name, restaurant_address, service_date,
          start_time, end_time, diner_name, preferences, restrictions, delivery_address, contact_name, contact_phone, booking_kind)
        VALUES (:community, :restaurant, :slot, :household, :diner, :creator, :request, :mode,
          'RESERVED', :restaurantName, :restaurantAddress, :day, :start, :end, :dinerName,
          :preferences, :restrictions, :address, :contact, :phone, :bookingKind)
        ON CONFLICT (created_by, request_key) DO NOTHING RETURNING id
        """)
            .param("community", actor.communityId())
            .param("restaurant", current.restaurant().id())
            .param("slot", current.slot().id())
            .param("household", current.householdId())
            .param("diner", current.dinerId())
            .param("creator", actor.accountId())
            .param("request", token)
            .param("mode", current.mode().name())
            .param("restaurantName", current.restaurant().name())
            .param("restaurantAddress", current.restaurant().address())
            .param("day", current.slot().serviceDate())
            .param("start", current.slot().startTime())
            .param("end", current.slot().endTime())
            .param("dinerName", current.dinerName())
            .param("preferences", current.preferences())
            .param("restrictions", current.restrictions())
            .param("address", current.deliveryAddress(), Types.VARCHAR)
            .param("contact", current.contactName())
            .param("phone", current.contactPhone())
            .param(
                "bookingKind",
                current.bookingKind() == null ? null : current.bookingKind().name(),
                Types.VARCHAR)
            .query(Long.class)
            .optional();
    if (saved.isEmpty()) {
      return existing(token, actor);
    }
    long id = saved.get();
    for (Line line : current.lines()) {
      jdbc.sql(
              """
          INSERT INTO meal_order_line (order_id, variant_id, dish_name, ingredients, portion, texture,
            unit_price, quantity)
          VALUES (:order, :variant, :name, :ingredients, :portion, :texture, :price, :quantity)
          """)
          .param("order", id)
          .param("variant", line.variantId())
          .param("name", line.dishName())
          .param("ingredients", line.ingredients())
          .param("portion", line.portion())
          .param("texture", line.texture())
          .param("price", line.unitPrice())
          .param("quantity", line.quantity())
          .update();
    }
    orders.event(id, MealStatus.RESERVED, actor, "已核对菜品、就餐对象和饮食要求。");
    return id;
  }

  private Long existing(Review review, Actor actor) {
    return existing(review.token(), actor);
  }

  private Long existing(UUID token, Actor actor) {
    return jdbc.sql(
            """
        SELECT id FROM meal_order WHERE created_by = :account AND request_key = :token
          AND community_id = :community
        """)
        .param("account", actor.accountId())
        .param("token", token)
        .param("community", actor.communityId())
        .query(Long.class)
        .optional()
        .orElse(null);
  }

  private String bookingAddress(Form form) {
    return form.mode() == MealMode.DELIVERY
        ? FormText.required(FormText.trimWhitespace(form.deliveryAddress()), "本次送餐地址", 250)
        : null;
  }

  private String planAddress(MealMode mode, MealAccess.Diner diner) {
    if (mode != MealMode.DELIVERY) {
      return null;
    }
    if (diner.address().isBlank()) {
      throw MealCatalog.invalid("该就餐人没有可用送餐地址，请联系家庭负责人补充档案。");
    }
    return diner.address();
  }

  private Preview validate(
      MealAccess.Restaurant restaurant,
      Request request,
      MealAccess.Diner diner,
      String address,
      boolean lock,
      long excluding) {
    Form form = request.form();
    long restaurantId = restaurant.id();
    var slot = catalog.slot(restaurantId, form.slotId(), false, lock);
    if (form.bookingKind() != null && form.bookingKind().mode != form.mode()) {
      throw MealCatalog.invalid("所选预约时间类型与取餐方式不符。");
    }
    if (form.bookingKind() != null && form.bookingKind().immediate) {
      if (!catalog.serving(slot)) {
        throw conflict("所选时段当前未在供餐，不能立即预订，请选择有效时段。");
      }
    } else if (!catalog.bookable(slot)) {
      throw conflict("所选日期的时段未开放或已开始，请选择其他时段。");
    }
    if (form.mode() == null) {
      throw MealCatalog.invalid("请选择就餐方式。");
    }
    String contact = FormText.required(form.contactName(), "联系人", 80);
    String phone = FormText.required(form.contactPhone(), "联系方式", 80);
    if (request.quantities().isEmpty() || request.quantities().size() > 20) {
      throw MealCatalog.invalid("请选择 1 至 20 种菜品规格。");
    }
    List<Line> lines = new ArrayList<>();
    Map<Long, Integer> requestedByDish = new TreeMap<>();
    for (var entry : new TreeMap<>(request.quantities()).entrySet()) {
      var option = catalog.option(restaurantId, slot.id(), entry.getKey(), lock);
      int quantity = entry.getValue();
      if (quantity < 1 || quantity > 99) {
        throw MealCatalog.invalid("每个规格的订单数量须为 1 至 99 份。");
      }
      if (option.availability() != MealCatalog.Supply.AVAILABLE) {
        throw conflict(
            option.dishName()
                + "（"
                + option.portion()
                + "／"
                + option.texture()
                + "）在该时段"
                + option.availability().label
                + "，请选择其他规格或时段。");
      }
      requestedByDish.merge(option.dishId(), quantity, Integer::sum);
      lines.add(
          new Line(
              option.id(),
              option.dishName(),
              option.ingredients(),
              option.portion(),
              option.texture(),
              option.price(),
              quantity));
    }
    inventory.requireAvailable(restaurantId, slot.id(), requestedByDish, excluding);
    return new Preview(
        restaurant,
        slot,
        diner.householdId(),
        diner.id(),
        diner.name(),
        diner.preferences(),
        diner.restrictions(),
        form.mode(),
        address,
        contact,
        phone,
        form.bookingKind(),
        List.copyOf(lines));
  }

  static ResponseStatusException conflict(String message) {
    return new ResponseStatusException(HttpStatus.CONFLICT, message);
  }
}
