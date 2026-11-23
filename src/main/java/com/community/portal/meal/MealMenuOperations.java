package com.community.portal.meal;

import com.community.portal.identity.Actor;
import com.community.portal.meal.MealCatalog.Supply;
import com.community.portal.web.ImageStorage;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class MealMenuOperations {
  enum Kind {
    DISH,
    VARIANT,
    SLOT
  }

  enum Operation {
    DELETE,
    DISABLE,
    ENABLE
  }

  record Entry(long id, long dishId, String label, boolean enabled) {}

  record Impact(int orders, int plans, int proposals) {
    public boolean referenced() {
      return orders + plans + proposals > 0;
    }
  }

  record RelatedOrder(long id, LocalDate serviceDate, MealStatus status, MealMode mode) {}

  record Availability(
      long id,
      LocalDate serviceDate,
      java.time.LocalTime startTime,
      java.time.LocalTime endTime,
      boolean open,
      Supply supply) {}

  private static final String VARIANTS =
      "SELECT v.id FROM meal_variant v WHERE "
          + "(:kind = 'DISH' AND v.dish_id = :id OR :kind = 'VARIANT' AND v.id = :id)";
  private final JdbcClient jdbc;
  private final MealCatalog catalog;
  private final ImageStorage storage;

  MealMenuOperations(JdbcClient jdbc, MealCatalog catalog, ImageStorage storage) {
    this.jdbc = jdbc;
    this.catalog = catalog;
    this.storage = storage;
  }

  Entry entry(long restaurant, Kind kind, long id, Actor actor) {
    catalog.staff(restaurant, actor);
    String query =
        switch (kind) {
          case DISH ->
              """
          SELECT id,id AS dish_id,name AS label,enabled FROM meal_dish
          WHERE restaurant_id = :restaurant AND id = :id
          """;
          case VARIANT ->
              """
          SELECT v.id,d.id AS dish_id,concat(d.name,' · ',v.portion,' · ',v.texture) AS label,v.enabled
          FROM meal_variant v JOIN meal_dish d ON d.id=v.dish_id
          WHERE d.restaurant_id = :restaurant AND v.id = :id
          """;
          case SLOT ->
              """
          SELECT id,0 AS dish_id,concat(service_date,' ',start_time,'–',end_time) AS label,is_open AS enabled
          FROM meal_slot WHERE restaurant_id = :restaurant AND id = :id
          """;
        };
    return jdbc.sql(query)
        .param("restaurant", restaurant)
        .param("id", id)
        .query(Entry.class)
        .optional()
        .orElseThrow(() -> MealAccess.notFound("未找到该餐厅的管理项。"));
  }

  Impact impact(long restaurant, Kind kind, long id) {
    if (kind == Kind.SLOT) {
      return jdbc.sql(
              """
          WITH slot AS (SELECT * FROM meal_slot WHERE id=:id),
          plans AS (
            SELECT DISTINCT p.id FROM recurring_plan p JOIN recurring_plan_version v ON v.plan_id=p.id
            CROSS JOIN slot t
            WHERE p.kind='MEAL' AND v.setup->>'restaurantId' = CAST(:restaurant AS text)
              AND (t.service_date BETWEEN greatest(v.starts_on,v.effective_on) AND v.ends_on
                AND v.start_time=t.start_time AND v.end_time=t.end_time
                AND (v.weekdays & (1 << (extract(isodow FROM t.service_date)::int - 1))) <> 0
                OR EXISTS (
                  SELECT 1 FROM recurring_occurrence o LEFT JOIN recurring_change c ON c.occurrence_id=o.id
                  WHERE o.plan_id=p.id AND ((o.service_date,o.start_time,o.end_time)=(t.service_date,t.start_time,t.end_time)
                    OR (c.old_date,c.old_start,c.old_end)=(t.service_date,t.start_time,t.end_time)
                    OR (c.new_date,c.new_start,c.new_end)=(t.service_date,t.start_time,t.end_time))
                ))
          )
          SELECT (SELECT count(*) FROM meal_order WHERE slot_id=:id) AS orders,
                 (SELECT count(*) FROM plans) AS plans, 0 AS proposals
          """)
          .param("id", id)
          .param("restaurant", restaurant)
          .query(Impact.class)
          .single();
    }
    return jdbc.sql(
            """
        WITH options AS (%s)
        SELECT (SELECT count(DISTINCT order_id) FROM meal_order_line WHERE variant_id IN (SELECT id FROM options)) AS orders,
          (SELECT count(DISTINCT v.plan_id) FROM recurring_plan_version v JOIN recurring_plan p ON p.id=v.plan_id
             WHERE p.kind='MEAL' AND EXISTS (SELECT 1 FROM options x
               WHERE jsonb_exists(v.setup->'quantities', CAST(x.id AS text)))) AS plans,
          (SELECT count(*) FROM meal_substitution WHERE original_variant_id IN (SELECT id FROM options)
             OR replacement_variant_id IN (SELECT id FROM options)) AS proposals
        """
                .formatted(VARIANTS))
        .param("kind", kind.name())
        .param("id", id)
        .query(Impact.class)
        .single();
  }

  @Transactional
  public Entry change(long restaurant, Kind kind, long id, Operation operation, Actor actor) {
    catalog.staff(restaurant, actor);
    catalog.lockMenu(restaurant, true);
    catalog.staff(restaurant, actor);
    Entry entry = entry(restaurant, kind, id, actor);
    if (operation == Operation.DELETE) {
      if (impact(restaurant, kind, id).referenced()) {
        throw MealCheckout.conflict("已有订单、周期计划或替换引用，请改用下架、停用或关闭。");
      }
      if (kind == Kind.SLOT) {
        jdbc.sql("DELETE FROM meal_supply WHERE slot_id=:id").param("id", id).update();
      } else {
        jdbc.sql("DELETE FROM meal_supply WHERE variant_id IN (" + VARIANTS + ")")
            .param("id", id)
            .param("kind", kind.name())
            .update();
      }
      if (kind == Kind.DISH) {
        jdbc.sql("DELETE FROM meal_variant WHERE dish_id=:id").param("id", id).update();
        jdbc.sql("DELETE FROM meal_asset WHERE dish_id=:id RETURNING storage_key")
            .param("id", id)
            .query(UUID.class)
            .list()
            .forEach(storage::removeAfterCommit);
      }
      jdbc.sql("DELETE FROM " + table(kind) + " WHERE id=:id").param("id", id).update();
    } else {
      jdbc.sql(
              "UPDATE "
                  + table(kind)
                  + " SET "
                  + (kind == Kind.SLOT ? "is_open" : "enabled")
                  + " = :enabled WHERE id=:id")
          .param("enabled", operation == Operation.ENABLE)
          .param("id", id)
          .update();
    }
    return entry;
  }

  List<RelatedOrder> relatedOrders(long restaurant, Kind kind, long id) {
    return jdbc.sql(
            """
        WITH options AS (%s)
        SELECT o.id,o.service_date,o.status,o.mode FROM meal_order o
        WHERE o.restaurant_id=:restaurant AND (
          (:kind='SLOT' AND o.slot_id=:id)
          OR (:kind<>'SLOT' AND (
            EXISTS (SELECT 1 FROM meal_order_line l WHERE l.order_id=o.id AND l.variant_id IN (SELECT id FROM options))
            OR EXISTS (SELECT 1 FROM meal_substitution s WHERE s.order_id=o.id AND
              (s.original_variant_id IN (SELECT id FROM options) OR s.replacement_variant_id IN (SELECT id FROM options))))))
        ORDER BY CASE WHEN o.status IN ('ARRIVED','DINED','CONFIRMED','CANCELLED') THEN 1 ELSE 0 END,
          o.service_date,o.start_time,o.id LIMIT 20
        """
                .formatted(VARIANTS))
        .param("restaurant", restaurant)
        .param("id", id)
        .param("kind", kind.name())
        .query(RelatedOrder.class)
        .list();
  }

  List<Availability> availability(long restaurant, long variant, LocalDate from, LocalDate to) {
    if (to.isBefore(from) || to.isAfter(from.plusDays(92))) {
      throw MealCatalog.invalid("请选择不超过 93 天的供应查询范围。");
    }
    return jdbc.sql(
            """
        SELECT t.id,t.service_date,t.start_time,t.end_time,t.is_open AS open,
          COALESCE(s.status,'UNAVAILABLE') AS supply
        FROM meal_slot t LEFT JOIN meal_supply s ON s.slot_id=t.id AND s.variant_id=:variant
        WHERE t.restaurant_id=:restaurant AND t.service_date BETWEEN :from AND :to
        ORDER BY t.service_date,t.start_time,t.id
        """)
        .param("restaurant", restaurant)
        .param("variant", variant)
        .param("from", from)
        .param("to", to)
        .query(Availability.class)
        .list();
  }

  @Transactional
  public void supply(
      long restaurant, long dish, long variant, List<Long> slots, Supply supply, Actor actor) {
    catalog.staff(restaurant, actor);
    catalog.lockMenu(restaurant, true);
    catalog.staff(restaurant, actor);
    catalog.requireDish(restaurant, dish);
    if (catalog.option(restaurant, 0, variant, false).dishId() != dish) {
      throw MealCatalog.invalid("所选规格不属于这道菜。");
    }
    if (slots == null || slots.isEmpty() || slots.size() > 500) {
      throw MealCatalog.invalid("请选择 1 至 500 个已有营业时段。");
    }
    for (long slot : slots.stream().distinct().sorted().toList()) {
      catalog.slot(restaurant, slot, true, false);
      catalog.writeSupply(slot, variant, supply);
    }
  }

  private String table(Kind kind) {
    return switch (kind) {
      case DISH -> "meal_dish";
      case VARIANT -> "meal_variant";
      case SLOT -> "meal_slot";
    };
  }
}
