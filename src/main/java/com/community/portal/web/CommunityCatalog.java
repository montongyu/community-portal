package com.community.portal.web;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.repair.RepairCategory;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
class CommunityCatalog {
  record Restaurant(long id, String name, String address) {}

  record Person(long id, String name, String username) {}

  record Assignment(long restaurantId, String name, String username) {}

  record Facility(String code, String location, RepairCategory category) {}

  private final JdbcClient jdbc;

  CommunityCatalog(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  List<Restaurant> restaurants(Actor actor) {
    actor.requireRole(Role.ADMIN);
    return jdbc.sql(
            "SELECT id, name, address FROM meal_restaurant WHERE community_id = :community ORDER BY name")
        .param("community", actor.communityId())
        .query(Restaurant.class)
        .list();
  }

  List<Person> people(Actor actor) {
    actor.requireRole(Role.ADMIN);
    return jdbc.sql(
            """
        SELECT a.id, a.display_name AS name, a.username FROM community_role r
        JOIN portal_account a ON a.id = r.account_id
        WHERE r.community_id = :community AND r.role = 'RESTAURANT' AND a.account_status = 'ENABLED'
        ORDER BY a.display_name, a.id
        """)
        .param("community", actor.communityId())
        .query(Person.class)
        .list();
  }

  List<Assignment> assignments(Actor actor) {
    actor.requireRole(Role.ADMIN);
    return jdbc.sql(
            """
        SELECT m.id AS restaurant_id, a.display_name AS name, a.username FROM meal_restaurant m
        JOIN meal_restaurant_staff s ON s.restaurant_id = m.id JOIN portal_account a ON a.id = s.account_id
        WHERE m.community_id = :community ORDER BY m.id, a.display_name, a.id
        """)
        .param("community", actor.communityId())
        .query(Assignment.class)
        .list();
  }

  List<Facility> facilities(Actor actor) {
    actor.requireRole(Role.ADMIN);
    return jdbc.sql(
            """
        SELECT code, location, service_category AS category FROM repair_facility
        WHERE community_id = :community ORDER BY code
        """)
        .param("community", actor.communityId())
        .query(Facility.class)
        .list();
  }

  boolean createRestaurant(String name, String address, Actor actor) {
    actor.requireRole(Role.ADMIN);
    return jdbc.sql(
                """
        INSERT INTO meal_restaurant (community_id, name, address) VALUES (:community, :name, :address)
        ON CONFLICT (community_id, name) DO NOTHING
        """)
            .param("community", actor.communityId())
            .param("name", FormText.required(name, "餐厅名称", 120))
            .param("address", FormText.required(address, "餐厅地址", 250))
            .update()
        == 1;
  }

  void assign(long restaurant, long account, Actor actor) {
    actor.requireRole(Role.ADMIN);
    // A single statement checks both records and the current account status before linking them.
    int linked =
        jdbc.sql(
                """
        WITH permitted AS (
          SELECT m.id AS restaurant_id, a.id AS account_id FROM meal_restaurant m
          JOIN community_role r ON r.community_id = m.community_id
          JOIN portal_account a ON a.id = r.account_id
          WHERE m.community_id = :community AND m.id = :restaurant AND a.id = :account
            AND r.role = 'RESTAURANT' AND a.account_status = 'ENABLED'
          FOR SHARE OF m, r, a
        ), inserted AS (
          INSERT INTO meal_restaurant_staff (restaurant_id, account_id) SELECT * FROM permitted
          ON CONFLICT DO NOTHING
        ) SELECT COUNT(*) FROM permitted
        """)
            .param("community", actor.communityId())
            .param("restaurant", restaurant)
            .param("account", account)
            .query(Integer.class)
            .single();
    if (linked == 0) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "请选择本社区餐厅和已启用的餐厅人员。");
    }
  }

  boolean createFacility(String code, String location, RepairCategory category, Actor actor) {
    actor.requireRole(Role.ADMIN);
    if (category == null || category.privateService) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择公共设施服务类别。");
    }
    return jdbc.sql(
                """
        INSERT INTO repair_facility (community_id, code, location, service_category)
        VALUES (:community, :code, :location, :category) ON CONFLICT (community_id, code) DO NOTHING
        """)
            .param("community", actor.communityId())
            .param("code", FormText.required(code, "设施编号", 40))
            .param("location", FormText.required(location, "设置位置", 160))
            .param("category", category.name())
            .update()
        == 1;
  }
}
