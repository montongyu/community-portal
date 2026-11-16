package com.community.portal.meal;

import com.community.portal.household.FamilyPermission.Action;
import com.community.portal.identity.Actor;
import com.community.portal.web.FormText;
import java.math.BigDecimal;
import java.sql.Types;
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
      String deliveryAddress) {}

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
      List<Line> lines) {
    public BigDecimal total() {
      return lines.stream().map(Line::total).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
  }

  public record Review(
      UUID token, long accountId, long communityId, Request request, Preview preview) {}

  private final JdbcClient jdbc;
  private final MealAccess access;
  private final MealCatalog catalog;
  private final MealOrders orders;

  public MealCheckout(JdbcClient jdbc, MealAccess access, MealCatalog catalog, MealOrders orders) {
    this.jdbc = jdbc;
    this.access = access;
    this.catalog = catalog;
    this.orders = orders;
  }

  @Transactional(readOnly = true)
  public Review review(long restaurant, Request request, Actor actor) {
    var diner = access.requireDiner(request.form().itemId(), Action.CREATE_SERVICE, actor, false);
    return new Review(
        UUID.randomUUID(),
        actor.accountId(),
        actor.communityId(),
        request,
        validate(restaurant, request, diner, actor, false));
  }

  @Transactional
  public long reserve(Review review, Actor actor) {
    if (review == null
        || review.accountId() != actor.accountId()
        || review.communityId() != actor.communityId()) {
      throw conflict("核对页已失效，请返回菜单重新核对。");
    }
    var diner =
        access.requireDiner(review.request().form().itemId(), Action.CREATE_SERVICE, actor, true);
    var previous = existing(review, actor);
    if (previous != null) {
      return previous;
    }
    Preview current =
        validate(review.preview().restaurant().id(), review.request(), diner, actor, true);
    if (!current.equals(review.preview())) {
      throw conflict("菜单或就餐人信息刚有变更，请重新选择并核对。");
    }
    var saved =
        jdbc.sql(
                """
        INSERT INTO meal_order (community_id, restaurant_id, slot_id, household_id, diner_id,
          created_by, request_key, mode, status, restaurant_name, restaurant_address, service_date,
          start_time, end_time, diner_name, preferences, restrictions, delivery_address, contact_name, contact_phone)
        VALUES (:community, :restaurant, :slot, :household, :diner, :creator, :request, :mode,
          'RESERVED', :restaurantName, :restaurantAddress, :day, :start, :end, :dinerName,
          :preferences, :restrictions, :address, :contact, :phone)
        ON CONFLICT (created_by, request_key) DO NOTHING RETURNING id
        """)
            .param("community", actor.communityId())
            .param("restaurant", current.restaurant().id())
            .param("slot", current.slot().id())
            .param("household", current.householdId())
            .param("diner", current.dinerId())
            .param("creator", actor.accountId())
            .param("request", review.token())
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
            .query(Long.class)
            .optional();
    if (saved.isEmpty()) {
      return existing(review, actor);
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
    return jdbc.sql(
            """
        SELECT id FROM meal_order WHERE created_by = :account AND request_key = :token
          AND community_id = :community
        """)
        .param("account", actor.accountId())
        .param("token", review.token())
        .param("community", actor.communityId())
        .query(Long.class)
        .optional()
        .orElse(null);
  }

  private Preview validate(
      long restaurantId, Request request, MealAccess.Diner diner, Actor actor, boolean lock) {
    Form form = request.form();
    var restaurant = access.restaurant(restaurantId, actor);
    var slot = catalog.slot(restaurantId, form.slotId(), false, lock);
    if (!catalog.bookable(slot)) {
      throw conflict("所选日期的时段未开放或已开始，请选择其他时段。");
    }
    if (form.mode() == null) {
      throw MealCatalog.invalid("请选择就餐方式。");
    }
    String contact = FormText.required(form.contactName(), "联系人", 80);
    String phone = FormText.required(form.contactPhone(), "联系方式", 80);
    String address = null;
    if (form.mode() == MealMode.DELIVERY) {
      if (diner.address().isBlank()) {
        throw MealCatalog.invalid("该就餐人没有可用送餐地址，请联系家庭负责人补充档案。");
      }
      if (!diner.address().equals(form.deliveryAddress())) {
        throw MealCatalog.invalid("送餐地址与所选就餐人的档案不一致，请重新核对。");
      }
      address = diner.address();
    }
    if (request.quantities().isEmpty() || request.quantities().size() > 20) {
      throw MealCatalog.invalid("请选择 1 至 20 种菜品规格。");
    }
    List<Line> lines = new ArrayList<>();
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
        List.copyOf(lines));
  }

  static ResponseStatusException conflict(String message) {
    return new ResponseStatusException(HttpStatus.CONFLICT, message);
  }
}
