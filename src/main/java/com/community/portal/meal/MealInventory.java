package com.community.portal.meal;

import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class MealInventory {
  public record Stock(Integer total, long booked, Long remaining, boolean stopped) {
    public boolean soldOut() {
      return remaining != null && remaining <= 0;
    }
  }

  private static final String COUNTS =
      """
      WITH occupied AS (
        SELECT v.dish_id, sum(l.quantity) AS booked
        FROM meal_order o JOIN meal_order_line l ON l.order_id = o.id
        JOIN meal_variant v ON v.id = l.variant_id
        WHERE o.slot_id = :slot AND o.status <> 'CANCELLED' AND o.id <> :excluding
        GROUP BY v.dish_id
      )
      SELECT d.id AS dish_id, d.name, i.total_quantity AS total, COALESCE(o.booked,0) AS booked,
        i.total_quantity - COALESCE(o.booked,0) AS remaining, COALESCE(i.stopped,false) AS stopped
      FROM meal_dish d LEFT JOIN meal_inventory i ON i.dish_id = d.id AND i.slot_id = :slot
      LEFT JOIN occupied o ON o.dish_id = d.id
      WHERE d.restaurant_id = :restaurant
      """;

  private record Entry(long dishId, String name, Stock stock) {}

  private final JdbcClient jdbc;

  MealInventory(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  Map<Long, Stock> forMenu(long restaurant, long slot) {
    return entries(restaurant, slot, 0).query(MealInventory::entry).list().stream()
        .collect(Collectors.toMap(Entry::dishId, Entry::stock));
  }

  private static Entry entry(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
    return new Entry(
        rs.getLong("dish_id"),
        rs.getString("name"),
        new Stock(
            rs.getObject("total", Integer.class), rs.getLong("booked"),
            rs.getObject("remaining", Long.class), rs.getBoolean("stopped")));
  }

  // Mutations that can increase occupancy hold the restaurant menu write lock
  // until commit. Occupancy is derived from persisted orders, including completed orders.
  void requireAvailable(long restaurant, long slot, Map<Long, Integer> requested, long excluding) {
    for (Entry entry : entries(restaurant, slot, excluding).query(MealInventory::entry).list()) {
      Integer amount = requested.get(entry.dishId());
      if (amount == null) continue;
      if (entry.stock().stopped()) {
        throw MealCheckout.conflict(entry.name() + "在所选时段已停止供应。");
      }
      Long remaining = entry.stock().remaining();
      if (remaining != null && amount > remaining) {
        throw MealCheckout.conflict(entry.name() + "在所选时段最多还可订 " + remaining + " 份。");
      }
    }
  }

  void save(long restaurant, long dish, long slot, int total, boolean stopped) {
    if (total < 0) throw MealCatalog.invalid("总供应数量须为非负整数。");
    Stock current =
        entries(restaurant, slot, 0, " AND d.id = :dish")
            .param("dish", dish)
            .query(MealInventory::entry)
            .single()
            .stock();
    if (total < current.booked()) {
      throw MealCheckout.conflict("总供应数量不能低于已订的 " + current.booked() + " 份。");
    }
    jdbc.sql(
            """
        INSERT INTO meal_inventory (restaurant_id,dish_id,slot_id,total_quantity,stopped)
        VALUES (:restaurant,:dish,:slot,:total,:stopped)
        ON CONFLICT (dish_id,slot_id) DO UPDATE SET total_quantity=EXCLUDED.total_quantity
        """)
        .param("restaurant", restaurant)
        .param("dish", dish)
        .param("slot", slot)
        .param("total", total)
        .param("stopped", stopped)
        .update();
  }

  void setStopped(long restaurant, long dish, long slot, boolean stopped) {
    jdbc.sql(
            """
        INSERT INTO meal_inventory (restaurant_id,dish_id,slot_id,stopped)
        VALUES (:restaurant,:dish,:slot,:stopped)
        ON CONFLICT (dish_id,slot_id) DO UPDATE SET stopped=EXCLUDED.stopped
        """)
        .param("restaurant", restaurant)
        .param("dish", dish)
        .param("slot", slot)
        .param("stopped", stopped)
        .update();
  }

  private JdbcClient.StatementSpec entries(long restaurant, long slot, long excluding) {
    return entries(restaurant, slot, excluding, "");
  }

  private JdbcClient.StatementSpec entries(
      long restaurant, long slot, long excluding, String filter) {
    return jdbc.sql(COUNTS + filter)
        .param("restaurant", restaurant)
        .param("slot", slot)
        .param("excluding", excluding);
  }
}
