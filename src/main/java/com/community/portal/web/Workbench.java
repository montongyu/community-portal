package com.community.portal.web;

import com.community.portal.bill.BillQueries;
import com.community.portal.bill.IncidentCases;
import com.community.portal.calendar.CalendarEntry;
import com.community.portal.calendar.ResidentCalendar;
import com.community.portal.household.UtilityLinkRequests;
import com.community.portal.identity.Actor;
import com.community.portal.identity.RegistrationService;
import com.community.portal.meal.MealOrders;
import com.community.portal.meal.MealWorkQueue;
import com.community.portal.pet.PetCare;
import com.community.portal.pet.PetDossier;
import com.community.portal.pet.PetRefusals;
import com.community.portal.recurring.PlanRepository;
import com.community.portal.repair.RepairService;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Workbench {
  public record Item(String label, String href, long count) {}

  public record Group(String label, List<Item> items) {
    public List<Item> active() {
      return items.stream().filter(item -> item.count() > 0).toList();
    }
  }

  public record Activity(String label, String href, OffsetDateTime at) {}

  public record Board(
      List<Group> groups,
      List<IncidentCases.WorkbenchUpdate> incidents,
      List<Activity> history,
      List<CalendarEntry> upcoming) {}

  private final JdbcClient jdbc;
  private final ZoneId zone;
  private final RegistrationService registrations;
  private final SquarePosts square;
  private final PetDossier dossier;
  private final PetRefusals refusals;
  private final UtilityLinkRequests links;
  private final RepairService repairs;
  private final MealOrders meals;
  private final MealWorkQueue kitchen;
  private final PetCare pets;
  private final BillQueries bills;
  private final IncidentCases incidents;
  private final ResidentCalendar calendar;
  private final PlanRepository plans;

  Workbench(
      JdbcClient jdbc,
      ZoneId zone,
      RegistrationService registrations,
      SquarePosts square,
      PetDossier dossier,
      PetRefusals refusals,
      UtilityLinkRequests links,
      RepairService repairs,
      MealOrders meals,
      MealWorkQueue kitchen,
      PetCare pets,
      BillQueries bills,
      IncidentCases incidents,
      ResidentCalendar calendar,
      PlanRepository plans) {
    this.jdbc = jdbc;
    this.zone = zone;
    this.registrations = registrations;
    this.square = square;
    this.dossier = dossier;
    this.refusals = refusals;
    this.links = links;
    this.repairs = repairs;
    this.meals = meals;
    this.kitchen = kitchen;
    this.pets = pets;
    this.bills = bills;
    this.incidents = incidents;
    this.calendar = calendar;
    this.plans = plans;
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Board load(Actor actor) {
    return switch (actor.role()) {
      case ADMIN -> admin(actor);
      case RESTAURANT ->
          tasks(
              "订单履约",
              List.of(
                  kitchen("待接单", MealWorkQueue.Stage.NEW, null, actor),
                  kitchen("制作队列", MealWorkQueue.Stage.PREPARING, null, actor),
                  kitchen("待配送员取餐", null, MealWorkQueue.Focus.PICKUP, actor),
                  kitchen("待分配配送", null, MealWorkQueue.Focus.ASSIGN, actor),
                  kitchen("待跟进订单", MealWorkQueue.Stage.FOLLOW_UP, null, actor),
                  planChanges(actor)));
      case COURIER ->
          tasks(
              "我的配送",
              List.of(
                  meal("待取餐", "READY", actor),
                  meal("已取餐待配送", "PICKED_UP", actor),
                  meal("配送中 · 待送达", "IN_TRANSIT", actor)));
      case PARTNER ->
          tasks(
              "我的派单",
              List.of(
                  partner("待履约", RepairService.Work.VISIT, actor),
                  partner("待报价", RepairService.Work.QUOTE, actor),
                  partner("待提交结果", RepairService.Work.RESULT, actor)));
      case CARER ->
          tasks(
              "照护待办",
              List.of(
                  pet("本人待履约", "visits", actor),
                  pet("待回应改约", "reschedule", actor),
                  pet("已提交待雇主处理", "applications", actor),
                  planChanges(actor)));
      case RESIDENT ->
          new Board(
              List.of(
                  new Group(
                      "待确认事项",
                      List.of(
                          new Item(
                              "待确认收餐",
                              "/resident/meals/orders?state=DELIVERED&confirmOnly=true",
                              meals.list(browse("DELIVERED"), actor, true).matches()),
                          pet("待处理照护申请", "review", actor),
                          pet("待验收照护回执", "verify", actor),
                          new Item(
                              "待验收便民服务",
                              "/resident/repairs?work=RESIDENT_CONFIRM",
                              repairs
                                  .list(browse(null), actor, RepairService.Work.RESIDENT_CONFIRM)
                                  .matches())))),
              List.of(),
              List.of(),
              calendar.upcoming(LocalDate.now(zone), zone, actor));
    };
  }

  private Board admin(Actor actor) {
    return new Board(
        List.of(
            new Group(
                "待审核",
                List.of(
                    new Item(
                        "账号申请",
                        "/admin/registrations?state=PENDING",
                        registrations.applications(browse("PENDING"), actor).matches()),
                    new Item(
                        "帖子审核",
                        "/admin/square/reviews?state=PENDING",
                        square.reviewQueue(false, browse("PENDING"), actor).matches()),
                    new Item(
                        "照护资格",
                        "/admin/pet-qualifications?pending=true",
                        dossier.managed(actor).stream()
                            .filter(q -> "PENDING".equals(q.status()))
                            .count()),
                    new Item(
                        "户号关联",
                        "/admin/utility-links?status=PENDING",
                        links.list(actor, UtilityLinkRequests.Status.PENDING).size()),
                    new Item(
                        "拒绝派单申请",
                        "/admin/pet-refusals?pending=true",
                        refusals.managed(actor).stream()
                            .filter(entry -> entry.decision() == null)
                            .count()))),
            new Group(
                "待办理",
                List.of(
                    repair("待受理工单", "SUBMITTED", actor),
                    repair("待派单工单", "ACCEPTED", actor),
                    repair("待社区验收", "AWAITING_INSPECTION", actor),
                    new Item(
                        "待核对缴费反馈", "/admin/bills?status=PENDING", bills.pendingReviews(actor))))),
        incidents.openUpdates(actor),
        history(actor),
        List.of());
  }

  private List<Activity> history(Actor actor) {
    return jdbc.sql(
            """
        SELECT label, href, at FROM (
          SELECT '工单 #'||r.id||' · '||
            CASE e.to_status WHEN 'ACCEPTED' THEN '受理' WHEN 'ASSIGNED' THEN '派单' ELSE '验收' END AS label,
            '/admin/repairs/'||r.id AS href, e.occurred_at AS at
          FROM repair_event e JOIN repair_order r ON r.id=e.order_id
          WHERE r.community_id=:community AND e.actor_role='ADMIN'
            AND e.to_status IN ('ACCEPTED','ASSIGNED','COMPLETED')
            AND e.from_status IS DISTINCT FROM e.to_status
          UNION ALL
          SELECT '账号审核 · '||CASE v.result WHEN 'ENABLED' THEN '已通过' ELSE '已驳回' END,
            '/admin/registrations?state='||v.result, v.reviewed_at
          FROM registration_review v JOIN community_role r ON r.account_id=v.account_id
          WHERE r.community_id=:community
          UNION ALL
          SELECT '户号关联 #'||q.id||' · '||CASE q.status WHEN 'APPROVED' THEN '已通过' ELSE '已驳回' END,
            '/admin/utility-links/requests/'||q.id, q.reviewed_at
          FROM utility_link_request q WHERE q.community_id=:community AND q.reviewed_at IS NOT NULL
          UNION ALL
          SELECT '帖子 #'||p.id||' · '||CASE v.decision WHEN 'APPROVED' THEN '已通过' ELSE '已驳回' END,
            '/admin/square/reviews/'||p.id, v.reviewed_at
          FROM square_post_review v JOIN square_post p ON p.id=v.post_id
          WHERE p.community_id=:community AND p.deleted_at IS NULL
        ) activities ORDER BY at DESC, href LIMIT 8
        """)
        .param("community", actor.communityId())
        .query(Activity.class)
        .list();
  }

  private Item repair(String label, String status, Actor actor) {
    return new Item(
        label,
        "/admin/repairs?work=ADMIN&state=" + status,
        repairs.list(browse(status), actor, RepairService.Work.ADMIN).matches());
  }

  private Item partner(String label, RepairService.Work kind, Actor actor) {
    return new Item(
        label,
        "/partner/repairs?work=" + kind.name(),
        repairs.list(browse(null), actor, kind).matches());
  }

  private Item kitchen(
      String label, MealWorkQueue.Stage stage, MealWorkQueue.Focus focus, Actor actor) {
    String filter = stage != null ? "stage=" + stage.name() : "focus=" + focus.name();
    return new Item(
        label,
        "/staff/restaurant/meals/orders?" + filter,
        kitchen
            .list(new MealWorkQueue.Filter(stage, null, null, null, focus), browse(null), actor)
            .matches());
  }

  private Item meal(String label, String status, Actor actor) {
    return new Item(
        label,
        "/staff/courier/meals/orders?state=" + status,
        meals.list(browse(status), actor).matches());
  }

  private Item pet(String label, String work, Actor actor) {
    return new Item(
        label,
        actor.role().getPath() + "/pets?work=" + work,
        pets.list(browse(null), actor, work).matches());
  }

  private Item planChanges(Actor actor) {
    return new Item(
        "待处理周期变更", actor.role().getPath() + "/plan-changes", plans.pendingStaffChanges(actor));
  }

  private static Board tasks(String label, List<Item> items) {
    return new Board(List.of(new Group(label, items)), List.of(), List.of(), List.of());
  }

  private static BusinessList.Request browse(String state) {
    return new BusinessList.Request(null, state, null, null, null, 1, 1);
  }
}
