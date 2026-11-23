package com.community.portal.meal;

import com.community.portal.household.FamilyPermission.Action;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.meal.MealCatalog.Supply;
import com.community.portal.web.FormText;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MealSubstitutions {
  private static final List<MealStatus> REPLACEABLE =
      List.of(MealStatus.RESERVED, MealStatus.ACCEPTED, MealStatus.COOKING);
  private static final String HISTORY =
      """
      SELECT s.id, s.order_revision, s.decision, p.display_name AS proposer,
        d.display_name AS responder, s.proposed_at, s.decided_at, s.price_difference, s.withdrawal_note
      FROM meal_substitution s JOIN portal_account p ON p.id = s.proposed_by
        LEFT JOIN portal_account d ON d.id = s.decided_by
      WHERE s.order_id = :order
      """;

  public enum Decision {
    PENDING("待用户确认"),
    ACCEPTED("已同意"),
    REJECTED("已拒绝，待人工跟进"),
    WITHDRAWN("餐厅已撤回");

    public final String label;

    Decision(String label) {
      this.label = label;
    }
  }

  public record Candidate(long originalId, long replacementId, String label) {}

  public record History(
      long id,
      int orderRevision,
      Decision decision,
      String proposer,
      String responder,
      OffsetDateTime proposedAt,
      OffsetDateTime decidedAt,
      BigDecimal priceDifference,
      String withdrawalNote) {}

  public record Detail(
      History history, MealCheckout.Line original, MealCheckout.Line replacement) {}

  private record Booking(long slotId, int revision) {}

  private record Replacement(MealCheckout.Line original, MealCheckout.Line proposed) {}

  private final JdbcClient jdbc;
  private final MealOrders orders;
  private final MealCatalog catalog;
  private final MealInventory inventory;

  MealSubstitutions(
      JdbcClient jdbc, MealOrders orders, MealCatalog catalog, MealInventory inventory) {
    this.jdbc = jdbc;
    this.orders = orders;
    this.catalog = catalog;
    this.inventory = inventory;
  }

  public List<History> history(long order) {
    return jdbc.sql(HISTORY + " ORDER BY s.id DESC")
        .param("order", order)
        .query(History.class)
        .list();
  }

  public Detail detail(long order, long id) {
    History history =
        jdbc.sql(HISTORY + " AND s.id = :id")
            .param("order", order)
            .param("id", id)
            .query(History.class)
            .optional()
            .orElseThrow(() -> MealAccess.notFound("找不到该替换提案。"));
    return new Detail(history, snapshot(id, "original_line"), snapshot(id, "replacement_line"));
  }

  List<Candidate> candidates(MealOrders.Order order) {
    if (!REPLACEABLE.contains(order.status()) || pending(order.id())) {
      return List.of();
    }
    return jdbc.sql(
            """
        SELECT l.variant_id AS original_id, v.id AS replacement_id,
          l.dish_name || '（' || l.portion || '／' || l.texture || '）→ ' ||
          d.name || '（' || v.portion || '／' || v.texture || '）' AS label
        FROM meal_order o JOIN meal_order_line l ON l.order_id = o.id
          JOIN meal_slot t ON t.id = o.slot_id
          JOIN meal_variant ov ON ov.id=l.variant_id
          JOIN meal_dish od ON od.id=ov.dish_id
          LEFT JOIN meal_supply original ON original.slot_id = t.id AND original.variant_id = l.variant_id
          JOIN meal_supply replacement ON replacement.slot_id = t.id AND replacement.status = 'AVAILABLE'
          JOIN meal_variant v ON v.id = replacement.variant_id AND v.enabled
          JOIN meal_dish d ON d.id = v.dish_id AND d.restaurant_id = o.restaurant_id AND d.enabled
        WHERE o.id = :order AND COALESCE(v.price,d.price) = l.unit_price
          AND (NOT od.enabled OR NOT ov.enabled OR original.status IS DISTINCT FROM 'AVAILABLE')
          AND NOT EXISTS (SELECT 1 FROM meal_order_line other
            WHERE other.order_id = o.id AND other.variant_id = v.id)
        ORDER BY l.variant_id, v.id
        """)
        .param("order", order.id())
        .query(Candidate.class)
        .list();
  }

  @Transactional
  public long propose(long id, long originalId, long replacementId, Actor actor) {
    actor.requireRole(Role.RESTAURANT);
    var order = orders.authorized(id, actor, Action.VIEW_RECORD, true);
    requireReplaceable(order);
    if (pending(id)) {
      throw MealCheckout.conflict("已有待用户确认的提案。");
    }
    var booking = booking(id);
    checkSlot(order, booking, true);
    var original = orderLine(id, originalId);
    if (catalog.option(order.restaurantId(), booking.slotId(), originalId, true).availability()
        == Supply.AVAILABLE) {
      throw MealCheckout.conflict("原菜品当前可供，无需提出缺货替换。");
    }
    var replacement = replacement(order, booking, replacementId, original, true);
    long proposal =
        jdbc.sql(
                """
        INSERT INTO meal_substitution (order_id, order_revision, original_variant_id,
          replacement_variant_id, original_line, replacement_line, price_difference, proposed_by)
        SELECT :order, :revision, l.variant_id, :variant, to_jsonb(l),
          jsonb_build_object('variant_id', :variant, 'dish_name', :name, 'ingredients', :ingredients,
            'portion', :portion, 'texture', :texture, 'unit_price', :price, 'quantity', l.quantity),
          (:price - l.unit_price) * l.quantity, :actor
        FROM meal_order_line l WHERE l.order_id = :order AND l.variant_id = :original RETURNING id
        """)
            .param("order", id)
            .param("revision", booking.revision())
            .param("variant", replacement.variantId())
            .param("original", originalId)
            .param("name", replacement.dishName())
            .param("ingredients", replacement.ingredients())
            .param("portion", replacement.portion())
            .param("texture", replacement.texture())
            .param("price", replacement.unitPrice())
            .param("actor", actor.accountId())
            .query(Long.class)
            .single();
    jdbc.sql(
            """
        INSERT INTO portal_message (recipient_id, kind, meal_substitution_id)
        SELECT a.id, 'MEAL_SUBSTITUTION', :proposal
        FROM meal_order o JOIN community_role r ON r.community_id = o.community_id AND r.role = 'RESIDENT'
          JOIN portal_account a ON a.id = r.account_id AND a.account_status = 'ENABLED'
        WHERE o.id = :order AND (o.created_by = a.id OR EXISTS
          (SELECT 1 FROM family_grant g WHERE g.household_id = o.household_id AND g.item_id = o.diner_id
            AND g.grantee_account_id = a.id AND g.area = 'MEAL' AND g.action = 'RECEIVE_ALERT'
            AND g.revoked_at IS NULL))
        ON CONFLICT (meal_substitution_id, recipient_id) DO NOTHING
        """)
        .param("proposal", proposal)
        .param("order", id)
        .update();
    orders.event(id, order.status(), actor, "原菜无法供应，提出替换 #" + proposal + "，待用户确认。");
    return proposal;
  }

  @Transactional
  public void decide(long id, long proposal, boolean accepted, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    var order = orders.authorized(id, actor, Action.CONFIRM, true);
    orders.authorized(id, actor, Action.VIEW_RECORD, true);
    var detail = detail(id, proposal);
    if (detail.history().decision() != Decision.PENDING) {
      throw MealCheckout.conflict("此提案已处理，请刷新查看原处理结果。");
    }
    if (accepted) {
      var change = checkAcceptance(order, detail, true);
      var replacement = change.proposed();
      jdbc.sql(
              """
          UPDATE meal_order_line SET variant_id = :variant, dish_name = :name, ingredients = :ingredients,
            portion = :portion, texture = :texture, unit_price = :price
          WHERE order_id = :order AND variant_id = :original
          """)
          .param("variant", replacement.variantId())
          .param("name", replacement.dishName())
          .param("ingredients", replacement.ingredients())
          .param("portion", replacement.portion())
          .param("texture", replacement.texture())
          .param("price", replacement.unitPrice())
          .param("order", id)
          .param("original", change.original().variantId())
          .update();
      jdbc.sql(
              "UPDATE meal_order SET updated_at = clock_timestamp(), revision = revision + 1 WHERE id = :id")
          .param("id", id)
          .update();
    }
    jdbc.sql(
            """
        UPDATE meal_substitution SET decision = :decision, decided_by = :actor, decided_at = clock_timestamp()
        WHERE id = :id
        """)
        .param("id", proposal)
        .param("decision", accepted ? Decision.ACCEPTED.name() : Decision.REJECTED.name())
        .param("actor", actor.accountId())
        .update();
    orders.event(
        id,
        order.status(),
        actor,
        accepted ? "用户同意替换 #" + proposal : "用户拒绝替换 #" + proposal + "，原明细保留，待餐厅跟进。");
  }

  String acceptanceBlock(MealOrders.Order order, Detail detail) {
    try {
      checkAcceptance(order, detail, false);
      return null;
    } catch (org.springframework.web.server.ResponseStatusException error) {
      return error.getReason();
    }
  }

  boolean canWithdraw(MealOrders.Order order, Detail detail) {
    return detail.history().decision() == Decision.PENDING && REPLACEABLE.contains(order.status());
  }

  private Replacement checkAcceptance(MealOrders.Order order, Detail detail, boolean lock) {
    requireReplaceable(order);
    var booking = booking(order.id());
    if (booking.revision() != detail.history().orderRevision()) {
      throw MealCheckout.conflict("订单已有变更，请拒绝旧提案并请餐厅重新提出替换。");
    }
    if (lock) catalog.lockMenu(order.restaurantId(), true);
    checkSlot(order, booking, lock);
    var original = orderLine(order.id(), detail.original().variantId());
    var proposed = replacement(order, booking, detail.replacement().variantId(), original, lock);
    if (!detail.original().equals(original) || !detail.replacement().equals(proposed)) {
      throw MealCheckout.conflict("菜品资料或报价已经变化，请餐厅重新发起。");
    }
    return new Replacement(original, proposed);
  }

  @Transactional
  public void withdraw(long id, long proposal, String reason, Actor actor) {
    actor.requireRole(Role.RESTAURANT);
    var order = orders.authorized(id, actor, Action.VIEW_RECORD, true);
    requireReplaceable(order);
    if (jdbc.sql(
                """
        UPDATE meal_substitution SET decision='WITHDRAWN',decided_by=:actor,decided_at=clock_timestamp(),
          withdrawal_note=:note WHERE id=:proposal AND order_id=:order AND decision='PENDING'
        """)
            .param("actor", actor.accountId())
            .param("note", FormText.required(reason, "撤回原因", 180))
            .param("proposal", proposal)
            .param("order", id)
            .update()
        == 0) {
      throw MealCheckout.conflict("该提案已处理，请刷新订单。");
    }
    orders.event(id, order.status(), actor, "餐厅撤回替换 #" + proposal + "，原明细保留：" + reason.strip());
  }

  private Booking booking(long order) {
    return jdbc.sql("SELECT slot_id, revision FROM meal_order WHERE id = :id")
        .param("id", order)
        .query(Booking.class)
        .single();
  }

  private void checkSlot(MealOrders.Order order, Booking booking, boolean lock) {
    if (lock) catalog.lockMenu(order.restaurantId(), false);
    var slot = catalog.slot(order.restaurantId(), booking.slotId(), false, lock);
    if (!slot.serviceDate().equals(order.serviceDate())
        || !slot.startTime().equals(order.startTime())
        || !slot.endTime().equals(order.endTime())) {
      throw MealCheckout.conflict("原预约时段已变更。");
    }
  }

  private MealCheckout.Line orderLine(long order, long variant) {
    return jdbc.sql(
            """
        SELECT variant_id, dish_name, ingredients, portion, texture, unit_price, quantity
        FROM meal_order_line WHERE order_id = :order AND variant_id = :variant
        """)
        .param("order", order)
        .param("variant", variant)
        .query(MealCheckout.Line.class)
        .optional()
        .orElseThrow(() -> MealCheckout.conflict("原明细已变化，请刷新订单。"));
  }

  private MealCheckout.Line snapshot(long proposal, String column) {
    return jdbc.sql(
            """
        SELECT l.variant_id, l.dish_name, l.ingredients, l.portion, l.texture, l.unit_price, l.quantity
        FROM meal_substitution s CROSS JOIN LATERAL jsonb_populate_record(NULL::meal_order_line, s.%s) l
        WHERE s.id = :id
        """
                .formatted(column))
        .param("id", proposal)
        .query(MealCheckout.Line.class)
        .single();
  }

  private MealCheckout.Line replacement(
      MealOrders.Order order,
      Booking booking,
      long variant,
      MealCheckout.Line original,
      boolean lock) {
    if (jdbc.sql("SELECT 1 FROM meal_order_line WHERE order_id = :order AND variant_id = :variant")
        .param("order", order.id())
        .param("variant", variant)
        .query(Integer.class)
        .optional()
        .isPresent()) {
      throw MealCheckout.conflict("请选择订单中尚未包含的其他规格。");
    }
    if (supply(booking.slotId(), variant, lock) != Supply.AVAILABLE) {
      throw MealCheckout.conflict("替代菜在原时段已售罄或不可供。");
    }
    var option = catalog.option(order.restaurantId(), booking.slotId(), variant, lock);
    var originalOption =
        catalog.option(order.restaurantId(), booking.slotId(), original.variantId(), lock);
    inventory.requireAvailable(
        order.restaurantId(),
        booking.slotId(),
        java.util.Map.of(
            option.dishId(), option.dishId() == originalOption.dishId() ? 0 : original.quantity()),
        0);
    if (option.availability() != Supply.AVAILABLE
        || option.price().compareTo(original.unitPrice()) != 0) {
      throw MealCheckout.conflict("只支持同价且可供的替代规格，差价结算规则待定。");
    }
    return new MealCheckout.Line(
        variant,
        option.dishName(),
        option.ingredients(),
        option.portion(),
        option.texture(),
        option.price(),
        original.quantity());
  }

  private Supply supply(long slot, long variant, boolean lock) {
    return jdbc.sql(
            "SELECT status FROM meal_supply WHERE slot_id = :slot AND variant_id = :variant"
                + (lock ? " FOR SHARE" : ""))
        .param("slot", slot)
        .param("variant", variant)
        .query(Supply.class)
        .optional()
        .orElse(Supply.UNAVAILABLE);
  }

  private boolean pending(long order) {
    return jdbc.sql(
            "SELECT EXISTS (SELECT 1 FROM meal_substitution WHERE order_id = :id AND decision = 'PENDING')")
        .param("id", order)
        .query(Boolean.class)
        .single();
  }

  private void requireReplaceable(MealOrders.Order order) {
    if (!REPLACEABLE.contains(order.status())) {
      throw MealCheckout.conflict("仅制作完成前的预约可以替换菜品。");
    }
  }
}
