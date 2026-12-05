package com.community.portal.web;

import com.community.portal.bill.BillQueries;
import com.community.portal.bill.IncidentCases;
import com.community.portal.calendar.CalendarEntry;
import com.community.portal.calendar.ResidentCalendar;
import com.community.portal.health.HealthCare;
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
import java.util.function.Function;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

@Service
public class Workbench {
  public record Item(
      String label, String href, long count, String direct, String context, boolean risk) {
    public Item(String label, String href, long count) {
      this(label, href, count, null, null, false);
    }

    public String target() {
      return count == 1 && direct != null ? direct : href;
    }
  }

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
  private final com.community.portal.household.HouseholdInvitations invitations;
  private final HealthCare health;
  private final PortalView view;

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
      PlanRepository plans,
      com.community.portal.household.HouseholdInvitations invitations,
      HealthCare health,
      PortalView view) {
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
    this.invitations = invitations;
    this.health = health;
    this.view = view;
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
      case RESIDENT -> resident(actor);
    };
  }

  public record QueueRow(String title, String context, String href) {}

  public record Queue(List<QueueRow> entries, int page, int lastPage) {}

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Queue queue(String href, int page, Actor actor) {
    var task =
        load(actor).groups().stream()
            .flatMap(group -> group.items().stream())
            .filter(item -> item.href().equals(href))
            .findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到该工作队列。"));
    var uri = UriComponentsBuilder.fromUriString(task.href()).build();
    String path = uri.getPath();
    var params = uri.getQueryParams();
    String state = params.getFirst("state");
    String work = params.getFirst("work");
    var browse = new BusinessList.Request(null, state, null, null, null, page, 20);
    return switch (path) {
      case "/resident/repairs", "/admin/repairs", "/partner/repairs" ->
          mapped(
              repairs.list(browse, actor, RepairService.Work.valueOf(work)),
              row ->
                  new QueueRow(
                      "工单 " + row.id() + " · " + row.location(),
                      row.status().label,
                      path + "/" + row.id()));
      case "/resident/pets", "/staff/carer/pets" ->
          mapped(
              pets.list(browse, actor, work),
              row ->
                  new QueueRow(
                      "照护 " + row.id() + " · " + row.services(),
                      row.state().label,
                      path + "/" + row.id()));
      case "/resident/meals/orders", "/staff/courier/meals/orders" ->
          mapped(
              meals.list(
                  browse,
                  actor,
                  params.containsKey("confirmOnly"),
                  params.containsKey("substitutionOnly")),
              row ->
                  new QueueRow(
                      "订单 " + row.id() + " · " + row.restaurantName(),
                      row.status().labelFor(row.mode()),
                      path + "/" + row.id()));
      case "/staff/restaurant/meals/orders" -> {
        String stage = params.getFirst("stage");
        String focus = params.getFirst("focus");
        yield mapped(
            kitchen.list(
                new MealWorkQueue.Filter(
                    stage == null ? null : MealWorkQueue.Stage.valueOf(stage),
                    null,
                    null,
                    null,
                    focus == null ? null : MealWorkQueue.Focus.valueOf(focus)),
                browse,
                actor),
            row ->
                new QueueRow(
                    "订单 " + row.id() + " · " + row.restaurantName(),
                    row.nextStep(),
                    path + "/" + row.id()));
      }
      case "/resident/bills", "/admin/bills" ->
          mapped(
              bills.workbenchQueue(browse, actor),
              row ->
                  new QueueRow(
                      "账单 " + row.id() + " · " + row.label(),
                      row.context(),
                      path + "/" + row.id()));
      default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到该工作队列。");
    };
  }

  private static <T> Queue mapped(BusinessList.Page<T> page, Function<T, QueueRow> row) {
    return new Queue(page.entries().stream().map(row).toList(), page.page(), page.lastPage());
  }

  private Board resident(Actor actor) {
    var delivery = meals.list(browse("DELIVERED"), actor, true);
    var replacements = meals.list(browse(null), actor, false, true);
    var repairWork = repairs.list(browse(null), actor, RepairService.Work.RESIDENT_CONFIRM);
    var payment = bills.paymentWork(actor);
    var repairReviews = repairs.list(browse(null), actor, RepairService.Work.RESIDENT_REVIEW);
    var suggestions =
        new Group(
            "可选评价",
            List.of(
                pet("评价照护服务", "evaluate", actor),
                item(
                    "评价报修或便民服务",
                    "/resident/repairs?work=RESIDENT_REVIEW",
                    repairReviews,
                    row -> "/resident/repairs/" + row.id() + "#repair-feedback")));
    var today = LocalDate.now(zone);
    String billNote = payment.deadline() == null ? null : "最近截止 " + payment.deadline();
    String base = "/resident/meals/orders";
    var required =
        new Group(
            "我的事项",
            List.of(
                new Item(
                    "今日待服药品",
                    "/resident/health?tab=today",
                    health.pendingDoseCountToday(actor)),
                item(
                    "售罄替换待确认",
                    base + "?substitutionOnly=true",
                    replacements,
                    row -> base + "/" + row.id() + "/substitutions/" + row.substitutionId()),
                item(
                    "待确认收餐",
                    base + "?state=DELIVERED&confirmOnly=true",
                    delivery,
                    row -> base + "/" + row.id() + "#meal-advance"),
                new Item(
                    "待填写或补充缴费反馈",
                    "/resident/bills?feedbackOnly=true",
                    payment.total(),
                    payment.singleId() == null
                        ? null
                        : "/resident/bills/" + payment.singleId() + "#bill-payment",
                    billNote,
                    payment.deadline() != null && payment.deadline().isBefore(today)),
                new Item(
                    "待回应家庭邀请", "/resident/households#invitations", invitations.pendingCount(actor)),
                pet("待处理照护申请", "review", actor),
                pet("待回应照护改约", "changes", actor),
                pet("待验收照护回执", "verify", actor),
                item(
                    "待验收便民服务",
                    "/resident/repairs?work=RESIDENT_CONFIRM",
                    repairWork,
                    row ->
                        detailLink(
                                "/resident/repairs/" + row.id(),
                                "/resident/repairs?work=RESIDENT_CONFIRM")
                            + "#repair-inspection")));
    return new Board(
        suggestions.active().isEmpty() ? List.of(required) : List.of(required, suggestions),
        List.of(),
        List.of(),
        calendar.upcoming(today, zone, actor));
  }

  private static <T> Item item(
      String label,
      String href,
      BusinessList.Page<T> page,
      java.util.function.Function<T, String> direct) {
    return new Item(
        label,
        href,
        page.matches(),
        page.matches() == 1 ? direct.apply(page.entries().getFirst()) : null,
        null,
        false);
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
          SELECT '工单 '||r.id||' · '||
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
          SELECT '户号关联 '||q.id||' · '||CASE q.status WHEN 'APPROVED' THEN '已通过' ELSE '已驳回' END,
            '/admin/utility-links/requests/'||q.id, q.reviewed_at
          FROM utility_link_request q WHERE q.community_id=:community AND q.reviewed_at IS NOT NULL
          UNION ALL
          SELECT '帖子 '||p.id||' · '||CASE v.decision WHEN 'APPROVED' THEN '已通过' ELSE '已驳回' END,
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
    var page = repairs.list(browse(status), actor, RepairService.Work.ADMIN);
    String list = "/admin/repairs?work=ADMIN&state=" + status;
    if (page.matches() != 1) return new Item(label, list, page.matches());
    var first = page.entries().getFirst();
    String fragment =
        switch (status) {
          case "SUBMITTED" -> "#repair-accept";
          case "ACCEPTED" -> "#repair-assign";
          default -> "#repair-inspection";
        };
    var time = first.stageSince();
    String elapsed = time == null ? "暂无可核实时间" : "本阶段已过 " + view.waiting(time);
    return new Item(
        label,
        list,
        1,
        detailLink("/admin/repairs/" + first.id(), list) + fragment,
        elapsed,
        false);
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
    String base = actor.role().getPath() + "/pets";
    var page = pets.list(browse(null), actor, work);
    String list = base + "?work=" + work;
    return item(
        label,
        list,
        page,
        row -> {
          String url = detailLink(base + "/" + row.id(), list);
          return switch (work) {
            case "review" -> url + "#pet-applications";
            case "changes" -> url + "#pet-reschedule";
            case "verify" -> url + "#pet-visit";
            case "evaluate" -> base + "/" + row.id() + "/records#pet-evaluation";
            case "reschedule" -> url + "&tab=reschedule#pet-reschedule";
            case "visits" -> url + "&tab=visit#pet-visit";
            default -> url + "&tab=applications#pet-applications";
          };
        });
  }

  private Item planChanges(Actor actor) {
    return new Item(
        "待处理周期变更", actor.role().getPath() + "/plan-changes", plans.pendingStaffChanges(actor));
  }

  private static String detailLink(String path, String list) {
    return org.springframework.web.util.UriComponentsBuilder.fromPath(path)
        .queryParam("returnTo", "{back}")
        .encode()
        .buildAndExpand(list)
        .toUriString();
  }

  private static Board tasks(String label, List<Item> items) {
    return new Board(List.of(new Group(label, items)), List.of(), List.of(), List.of());
  }

  private static BusinessList.Request browse(String state) {
    return new BusinessList.Request(null, state, null, null, null, 1, 1);
  }
}
