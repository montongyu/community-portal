package com.community.portal.web;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.meal.MealStatus;
import com.community.portal.repair.RepairCategory;
import com.community.portal.repair.RepairStatus;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class CommunityCatalog {
  record Restaurant(long id, String name, String address, boolean enabled, int revision) {}

  record Person(long id, String name, String username) {}

  record Assignment(long restaurantId, long accountId, String name, String username) {}

  record Facility(
      long id,
      String code,
      String name,
      String location,
      RepairCategory category,
      boolean enabled,
      int revision) {}

  record MealWork(long id, MealStatus status) {}

  record RepairWork(long id, RepairStatus status) {}

  record Courier(long id, String name, String username, boolean enabled, boolean eligible) {}

  record StaffHistory(
      String previous,
      String successor,
      String operator,
      String reason,
      OffsetDateTime occurredAt,
      long orderCount) {}

  private static final String RESTAURANTS =
      "SELECT id,name,address,enabled,catalog_revision AS revision FROM meal_restaurant WHERE community_id=:community";
  private static final String FACILITIES =
      """
      SELECT id,code,display_name AS name,location,service_category AS category,enabled,catalog_revision AS revision
      FROM repair_facility WHERE community_id=:community
      """;
  private static final String MEAL_OPEN =
      "status NOT IN ('ARRIVED','DINED','CONFIRMED','CANCELLED')";
  private static final String PLAN_REFERENCES =
      """
      SELECT v.plan_id,v.ends_on FROM recurring_plan_version v JOIN recurring_plan p ON p.id=v.plan_id
      WHERE p.community_id=:community AND p.kind='MEAL' AND v.setup->>'restaurantId'=cast(:id AS text)
      """;
  private static final String COURIERS =
      """
      SELECT a.id,a.display_name AS name,a.username,r.delivery_enabled AS enabled,
        a.account_status='ENABLED' AS eligible
      FROM portal_account a JOIN community_role r ON r.account_id=a.id
      WHERE r.community_id=:community AND r.role='COURIER'
      """;

  private final JdbcClient jdbc;

  private final ZoneId zone;

  CommunityCatalog(JdbcClient jdbc, ZoneId zone) {
    this.jdbc = jdbc;
    this.zone = zone;
  }

  List<Restaurant> restaurants(Actor actor) {
    return scoped(RESTAURANTS + " ORDER BY name,id", actor).query(Restaurant.class).list();
  }

  List<Person> people(Actor actor) {
    return scoped(
            """
        SELECT a.id,a.display_name AS name,a.username FROM community_role r
        JOIN portal_account a ON a.id=r.account_id
        WHERE r.community_id=:community AND r.role='RESTAURANT' AND a.account_status='ENABLED'
        ORDER BY a.display_name,a.id
        """,
            actor)
        .query(Person.class)
        .list();
  }

  List<Assignment> assignments(Actor actor) {
    return scoped(
            """
        SELECT m.id AS restaurant_id,a.id AS account_id,a.display_name AS name,a.username
        FROM meal_restaurant m JOIN meal_restaurant_staff s ON s.restaurant_id=m.id
        JOIN portal_account a ON a.id=s.account_id
        WHERE m.community_id=:community ORDER BY m.id,a.display_name,a.id
        """,
            actor)
        .query(Assignment.class)
        .list();
  }

  @Transactional(
      readOnly = true,
      isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  BusinessList.Page<?> page(String tab, BusinessList.Request request, Actor actor) {
    var active =
        List.of(new BusinessList.Option("true", "启用"), new BusinessList.Option("false", "已停用"));
    return switch (tab) {
      case "restaurants" ->
          BusinessList.read(
              sql -> scoped(sql, actor),
              RESTAURANTS,
              null,
              new BusinessList.Fields(
                  "concat(id,' ',name,' ',address)",
                  null,
                  null,
                  "enabled::text",
                  active,
                  null,
                  "name,id",
                  "搜索餐厅名称、编号或地址"),
              request,
              Restaurant.class);
      case "facilities" ->
          BusinessList.read(
              sql -> scoped(sql, actor),
              FACILITIES,
              null,
              new BusinessList.Fields(
                  "concat(id,' ',code,' ',name,' ',location)",
                  null,
                  null,
                  "enabled::text",
                  active,
                  null,
                  "code,id",
                  "搜索设施名称、编号或位置"),
              request,
              Facility.class);
      case "couriers" ->
          BusinessList.read(
              sql -> scoped(sql, actor),
              COURIERS,
              null,
              new BusinessList.Fields(
                  "concat(id,' ',name,' ',username)",
                  null,
                  null,
                  "CASE WHEN NOT eligible THEN 'unavailable' ELSE enabled::text END",
                  List.of(
                      new BusinessList.Option("true", "接收新分配"),
                      new BusinessList.Option("false", "暂停新分配"),
                      new BusinessList.Option("unavailable", "账号未启用")),
                  null,
                  "name,id",
                  "搜索配送人员姓名、账号或编号"),
              request,
              Courier.class);
      default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择餐厅、设施或配送人员。");
    };
  }

  Courier courier(long id, Actor actor, boolean lock) {
    return scoped(
            COURIERS + " AND a.id=:id" + (lock ? " FOR UPDATE OF r FOR SHARE OF a" : ""), actor)
        .param("id", id)
        .query(Courier.class)
        .optional()
        .orElseThrow(() -> missing("未找到本社区配送人员。"));
  }

  Restaurant restaurant(long id, Actor actor, boolean lock) {
    return scoped(RESTAURANTS + " AND id=:id" + (lock ? " FOR UPDATE" : ""), actor)
        .param("id", id)
        .query(Restaurant.class)
        .optional()
        .orElseThrow(() -> missing("未找到本社区餐厅。"));
  }

  Facility facility(long id, Actor actor, boolean lock) {
    return scoped(FACILITIES + " AND id=:id" + (lock ? " FOR UPDATE" : ""), actor)
        .param("id", id)
        .query(Facility.class)
        .optional()
        .orElseThrow(() -> missing("未找到本社区公共设施。"));
  }

  List<MealWork> mealWork(long id, Actor actor, boolean delivery) {
    return scoped(
            "SELECT id,status FROM meal_order WHERE community_id=:community AND "
                + MEAL_OPEN
                + (delivery ? " AND courier_account_id=:id" : " AND restaurant_id=:id")
                + " ORDER BY service_date,start_time,id",
            actor)
        .param("id", id)
        .query(MealWork.class)
        .list();
  }

  List<RepairWork> repairWork(long id, Actor actor) {
    return scoped(
            """
        SELECT id,status FROM repair_order r WHERE community_id=:community
          AND facility_id=:id AND status<>'COMPLETED'
          AND NOT EXISTS (SELECT 1 FROM repair_public_merge m WHERE m.original_id=r.id)
        ORDER BY id
        """,
            actor)
        .param("id", id)
        .query(RepairWork.class)
        .list();
  }

  List<Long> plans(long id, Actor actor) {
    return scoped(
            "SELECT DISTINCT plan_id FROM ("
                + PLAN_REFERENCES
                + ") versions WHERE ends_on >= (CURRENT_TIMESTAMP AT TIME ZONE :zone)::date ORDER BY plan_id",
            actor)
        .param("id", id)
        .param("zone", zone.getId())
        .query(Long.class)
        .list();
  }

  List<StaffHistory> staffHistory(long id, Actor actor) {
    return scoped(
            """
        SELECT old.display_name AS previous,next.display_name AS successor,op.display_name AS operator,
          h.reason,h.occurred_at,(SELECT count(*) FROM meal_staff_handoff_order x WHERE x.handoff_id=h.id) AS order_count
        FROM meal_staff_handoff h JOIN meal_restaurant r ON r.id=h.restaurant_id
        JOIN portal_account old ON old.id=h.previous_id JOIN portal_account op ON op.id=h.operator_id
        LEFT JOIN portal_account next ON next.id=h.successor_id
        WHERE r.community_id=:community AND r.id=:id ORDER BY h.id DESC
        """,
            actor)
        .param("id", id)
        .query(StaffHistory.class)
        .list();
  }

  boolean createRestaurant(String name, String address, Actor actor) {
    return scoped(
                """
        INSERT INTO meal_restaurant (community_id,name,address) VALUES (:community,:name,:address)
        ON CONFLICT (community_id,name) DO NOTHING
        """,
                actor)
            .param("name", FormText.required(name, "餐厅名称", 120))
            .param("address", FormText.required(address, "餐厅地址", 250))
            .update()
        == 1;
  }

  boolean createFacility(
      String code, String name, String location, RepairCategory category, Actor actor) {
    expectPublic(category);
    return scoped(
                """
        INSERT INTO repair_facility (community_id,code,display_name,location,service_category)
        VALUES (:community,:code,:name,:location,:category) ON CONFLICT (community_id,code) DO NOTHING
        """,
                actor)
            .param("code", FormText.required(code, "设施编号", 40))
            .param("name", FormText.optional(name, "设施名称", 120))
            .param("location", FormText.required(location, "设置位置", 160))
            .param("category", category.name())
            .update()
        == 1;
  }

  void editRestaurant(long id, int revision, String name, String address, Actor actor) {
    restaurant(id, actor, false);
    try {
      revised(
          scoped(
                  """
          UPDATE meal_restaurant SET name=:name,address=:address,catalog_revision=catalog_revision+1
          WHERE id=:id AND community_id=:community AND catalog_revision=:revision
          """,
                  actor)
              .param("id", id)
              .param("revision", revision)
              .param("name", FormText.required(name, "餐厅名称", 120))
              .param("address", FormText.required(address, "餐厅地址", 250))
              .update());
    } catch (DuplicateKeyException duplicate) {
      throw conflict("本社区已有同名餐厅，请修改餐厅名称。");
    }
  }

  void editFacility(
      long id,
      int revision,
      String code,
      String name,
      String location,
      RepairCategory category,
      Actor actor) {
    facility(id, actor, false);
    expectPublic(category);
    try {
      revised(
          scoped(
                  """
          UPDATE repair_facility SET code=:code,display_name=:name,location=:location,
            service_category=:category,catalog_revision=catalog_revision+1
          WHERE id=:id AND community_id=:community AND catalog_revision=:revision
          """,
                  actor)
              .param("id", id)
              .param("revision", revision)
              .param("code", FormText.required(code, "设施编号", 40))
              .param("name", FormText.optional(name, "设施名称", 120))
              .param("location", FormText.required(location, "设置位置", 160))
              .param("category", category.name())
              .update());
    } catch (DuplicateKeyException duplicate) {
      throw conflict("本社区已有该设施编号，请核对后修改。");
    }
  }

  @Transactional
  void restaurantState(long id, int revision, boolean enabled, Long staff, Actor actor) {
    var old = restaurant(id, actor, true);
    if (old.revision() != revision || old.enabled() == enabled) throw changed();
    if (enabled && staff != null) link(id, staff, actor);
    if (enabled
        && scoped(
                """
        SELECT 1 FROM meal_restaurant_staff s JOIN community_role r ON r.account_id=s.account_id
        JOIN portal_account a ON a.id=r.account_id
        WHERE s.restaurant_id=:id AND r.community_id=:community AND r.role='RESTAURANT'
          AND a.account_status='ENABLED' LIMIT 1 FOR SHARE OF r,a
        """,
                actor)
            .param("id", id)
            .query(Integer.class)
            .optional()
            .isEmpty()) {
      throw conflict("恢复餐厅前，请先分配本社区已启用的餐厅人员。");
    }
    setState("meal_restaurant", id, enabled, actor);
  }

  @Transactional
  void facilityState(long id, int revision, boolean enabled, Actor actor) {
    var old = facility(id, actor, true);
    if (old.revision() != revision || old.enabled() == enabled) throw changed();
    expectPublic(old.category());
    setState("repair_facility", id, enabled, actor);
  }

  private void setState(String table, long id, boolean enabled, Actor actor) {
    scoped(
            "UPDATE "
                + table
                + " SET enabled=:enabled,catalog_revision=catalog_revision+1 WHERE id=:id AND community_id=:community",
            actor)
        .param("id", id)
        .param("enabled", enabled)
        .update();
  }

  @Transactional
  void deleteRestaurant(long id, int revision, Actor actor) {
    if (restaurant(id, actor, true).revision() != revision) throw changed();
    if (scoped(
            """
        SELECT EXISTS (SELECT 1 FROM meal_restaurant_staff WHERE restaurant_id=:id
          UNION ALL SELECT 1 FROM meal_dish WHERE restaurant_id=:id
          UNION ALL SELECT 1 FROM meal_slot WHERE restaurant_id=:id
          UNION ALL SELECT 1 FROM meal_order WHERE restaurant_id=:id
          UNION ALL SELECT 1 FROM meal_staff_handoff WHERE restaurant_id=:id
          UNION ALL SELECT 1 FROM (
        """
                + PLAN_REFERENCES
                + ") versions)",
            actor)
        .param("id", id)
        .query(Boolean.class)
        .single()) {
      throw conflict("餐厅已有人员、菜单、时段、订单、周期计划或交接引用，请停用并保留原记录。");
    }
    scoped("DELETE FROM meal_restaurant WHERE id=:id AND community_id=:community", actor)
        .param("id", id)
        .update();
  }

  @Transactional
  void deleteFacility(long id, int revision, Actor actor) {
    if (facility(id, actor, true).revision() != revision) throw changed();
    if (scoped(
            "SELECT EXISTS(SELECT 1 FROM repair_order WHERE facility_id=:id AND community_id=:community)",
            actor)
        .param("id", id)
        .query(Boolean.class)
        .single()) {
      throw conflict("设施已有工单引用，请停用并保留历史。");
    }
    scoped("DELETE FROM repair_facility WHERE id=:id AND community_id=:community", actor)
        .param("id", id)
        .update();
  }

  @Transactional
  void courierState(long id, boolean expected, boolean enabled, Actor actor) {
    var old = courier(id, actor, true);
    if (old.enabled() != expected || expected == enabled) throw changed();
    if (enabled && !old.eligible()) throw conflict("请先按账号审核流程启用该配送员账号。");
    scoped(
            """
        UPDATE community_role SET delivery_enabled=:enabled
        WHERE community_id=:community AND account_id=:id AND role='COURIER'
        """,
            actor)
        .param("id", id)
        .param("enabled", enabled)
        .update();
  }

  @Transactional
  void assign(long restaurant, long account, Actor actor) {
    var target = restaurant(restaurant, actor, true);
    if (!target.enabled()) {
      throw conflict("停用餐厅不能新增分配。可交接在办事项，或在恢复启用时分配人员。");
    }
    link(restaurant, account, actor);
  }

  private void link(long restaurant, long account, Actor actor) {
    if (scoped(
            """
        SELECT 1 FROM community_role r JOIN portal_account a ON a.id=r.account_id
        WHERE r.community_id=:community AND r.role='RESTAURANT' AND a.id=:account
          AND a.account_status='ENABLED' FOR SHARE OF r,a
        """,
            actor)
        .param("account", account)
        .query(Integer.class)
        .optional()
        .isEmpty()) {
      throw conflict("请选择本社区已启用的餐厅人员。");
    }
    jdbc.sql(
            """
        INSERT INTO meal_restaurant_staff(restaurant_id,account_id) VALUES(:restaurant,:account)
        ON CONFLICT DO NOTHING
        """)
        .param("restaurant", restaurant)
        .param("account", account)
        .update();
  }

  @Transactional
  void handoffStaff(long restaurant, long previous, Long next, String reason, Actor actor) {
    var target = restaurant(restaurant, actor, true);
    var affected = mealWork(restaurant, actor, false);
    if (next == null && !affected.isEmpty()) throw conflict("餐厅仍有在办订单，请选择合格的接手人员。");
    if (next != null && next == previous) throw conflict("请选择不同的接手人员。");
    if (!target.enabled() && affected.isEmpty() && next != null) {
      throw conflict("该餐厅已停用且没有在办订单。可解除原分配，恢复时再安排人员。");
    }
    String note = FormText.required(reason, "交接原因", 400);
    if (jdbc.sql("DELETE FROM meal_restaurant_staff WHERE restaurant_id=:id AND account_id=:old")
            .param("id", restaurant)
            .param("old", previous)
            .update()
        != 1) throw changed();
    if (next != null) link(restaurant, next, actor);
    long audit =
        jdbc.sql(
                """
        INSERT INTO meal_staff_handoff(restaurant_id,previous_id,successor_id,operator_id,reason)
        VALUES(:id,:old,:next,:operator,:note) RETURNING id
        """)
            .param("id", restaurant)
            .param("old", previous)
            .param("next", next, Types.BIGINT)
            .param("operator", actor.accountId())
            .param("note", note)
            .query(Long.class)
            .single();
    for (var order : affected) {
      jdbc.sql(
              """
          INSERT INTO meal_staff_handoff_order(handoff_id,order_id,status) VALUES(:handoff,:id,:status)
          """)
          .param("handoff", audit)
          .param("id", order.id())
          .param("status", order.status().name())
          .update();
    }
    notifyStaff(actor, audit, previous, "餐厅分配已解除", "/staff/restaurant/meals/orders");
    if (next != null)
      notifyStaff(actor, audit, next, "有餐厅在办事项交接给您", "/staff/restaurant/meals/orders");
  }

  private void notifyStaff(Actor actor, long handoff, long recipient, String title, String path) {
    jdbc.sql("SELECT portal_notify(:community,:key,:title,:path,'RESTAURANT',:account)")
        .param("community", actor.communityId())
        .param("key", "staff-handoff:" + handoff)
        .param("title", title)
        .param("path", path)
        .param("account", recipient)
        .query()
        .singleRow();
  }

  private static void expectPublic(RepairCategory category) {
    if (category == null || category.privateService) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择公共设施服务类别。");
    }
  }

  private JdbcClient.StatementSpec scoped(String sql, Actor actor) {
    actor.requireRole(Role.ADMIN);
    return jdbc.sql(sql).param("community", actor.communityId());
  }

  private static void revised(int updated) {
    if (updated != 1) throw changed();
  }

  private static ResponseStatusException changed() {
    return conflict("资料或业务分配已被更新，请刷新后核对最新状态。");
  }

  private static ResponseStatusException conflict(String note) {
    return new ResponseStatusException(HttpStatus.CONFLICT, note);
  }

  private static ResponseStatusException missing(String note) {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, note);
  }
}
