package com.community.portal.meal;

import com.community.portal.household.FamilyPermission.Action;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class MealAccess {
  static final String GRANT =
      """
      EXISTS (SELECT 1 FROM family_grant g WHERE g.household_id = h.id AND g.item_id = %s
        AND g.grantee_account_id = :account AND g.area = 'MEAL' AND g.action = :action
        AND g.revoked_at IS NULL)
      """;
  private static final String DINERS =
      """
      SELECT i.id, h.id AS household_id, h.owner_account_id, h.name AS household_name,
        i.name, i.preferences, i.restrictions, i.address, i.contact
      FROM household_item i JOIN household h ON h.id = i.household_id
      WHERE h.community_id = :community AND i.kind = 'MEMBER'
      """;
  private final JdbcClient jdbc;

  MealAccess(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public record DinerOption(long id, String householdName, String name) {}

  public record Diner(
      long id,
      long householdId,
      long ownerAccountId,
      String householdName,
      String name,
      String preferences,
      String restrictions,
      String address,
      String contact) {}

  public record Restaurant(long id, String name, String address, boolean enabled) {}

  private static final String RESTAURANTS =
      """
      SELECT r.id, r.name, r.address, r.enabled FROM meal_restaurant r WHERE r.community_id = :community
        AND (:resident OR EXISTS (SELECT 1 FROM meal_restaurant_staff s
          WHERE s.restaurant_id = r.id AND s.account_id = :account))
      """;

  List<DinerOption> bookingDiners(Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return jdbc.sql(
            DINERS
                + " AND h.archived_at IS NULL AND (h.owner_account_id = :account OR "
                + GRANT.formatted("i.id")
                + ") ORDER BY h.name, i.name")
        .param("community", actor.communityId())
        .param("account", actor.accountId())
        .param("action", Action.CREATE_SERVICE.name())
        .query(DinerOption.class)
        .list();
  }

  Diner requireDiner(long id, Action action, Actor actor, boolean lock) {
    actor.requireRole(Role.RESIDENT);
    Diner diner =
        jdbc.sql(
                DINERS
                    + " AND i.id = :diner AND (h.archived_at IS NULL OR :history)"
                    + (lock ? " FOR SHARE OF h, i" : ""))
            .param("community", actor.communityId())
            .param("diner", id)
            .param("history", action == Action.VIEW_RECORD)
            .query(Diner.class)
            .optional()
            .orElseThrow(() -> new AccessDeniedException("无权访问该就餐对象。"));
    if (diner.ownerAccountId() != actor.accountId()
        && jdbc.sql(
                """
            SELECT 1 FROM family_grant
            WHERE household_id = :family AND item_id = :diner AND grantee_account_id = :account
              AND area = 'MEAL' AND action = :action AND revoked_at IS NULL
            """
                    + (lock ? " FOR SHARE" : ""))
            .param("family", diner.householdId())
            .param("diner", id)
            .param("account", actor.accountId())
            .param("action", action.name())
            .query(Integer.class)
            .optional()
            .isEmpty()) {
      throw new AccessDeniedException("当前账号没有该就餐人的" + action.label + "权限。");
    }
    return diner;
  }

  List<Restaurant> restaurants(Actor actor) {
    return restaurants(
            RESTAURANTS + " AND (NOT :resident OR r.enabled) ORDER BY r.name,r.id", actor)
        .query(Restaurant.class)
        .list();
  }

  private JdbcClient.StatementSpec restaurants(String sql, Actor actor) {
    if (actor.role() != Role.RESIDENT && actor.role() != Role.RESTAURANT) {
      throw new AccessDeniedException("当前角色无法读取菜单。");
    }
    return jdbc.sql(sql)
        .param("community", actor.communityId())
        .param("resident", actor.role() == Role.RESIDENT)
        .param("account", actor.accountId());
  }

  Restaurant restaurant(long id, Actor actor) {
    return restaurants(RESTAURANTS + " AND r.id=:id", actor)
        .param("id", id)
        .query(Restaurant.class)
        .optional()
        .orElseThrow(() -> notFound("无权查看该餐厅。"));
  }

  Restaurant available(long id, Actor actor) {
    var restaurant = restaurant(id, actor);
    if (!restaurant.enabled()) throw MealCheckout.conflict("餐厅已停用，当前无法新增预约。");
    return restaurant;
  }

  static ResponseStatusException notFound(String message) {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
  }
}
