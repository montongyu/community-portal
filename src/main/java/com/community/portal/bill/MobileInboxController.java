package com.community.portal.bill;

import com.community.portal.bill.ManualUtilityReminders.Outcome;
import com.community.portal.bill.ResidentInbox.Filter;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import com.community.portal.web.BusinessList;
import java.math.BigDecimal;
import java.net.URI;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/messages")
public class MobileInboxController {
  private static final DateTimeFormatter DATE_TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
  private static final Pattern REPAIR_PATH =
      Pattern.compile("/resident/repairs/([0-9]{1,18})(/public)?");
  private static final Pattern MEAL_PATH =
      Pattern.compile("/resident/meals/orders/([0-9]{1,18})(?:/substitutions/[0-9]{1,18})?");
  private static final Pattern PET_PATH = Pattern.compile("/resident/pets/([0-9]{1,18})");
  private static final Pattern BILL_PATH = Pattern.compile("/resident/bills/([0-9]{1,18})");
  private static final Pattern BILL_LINK_PATH =
      Pattern.compile("/resident/bills/link-requests/([0-9]{1,18})");
  private static final Pattern PLAN_PATH = Pattern.compile("/resident/plans/([0-9]{1,18})");
  private static final Pattern INCIDENT_PATH = Pattern.compile("/resident/incidents/([0-9]{1,18})");

  private final ResidentInbox inbox;
  private final ManualUtilityReminders reminders;
  private final IncidentCases incidents;
  private final ZoneId zone;

  MobileInboxController(
      ResidentInbox inbox, ManualUtilityReminders reminders, IncidentCases incidents, ZoneId zone) {
    this.inbox = inbox;
    this.reminders = reminders;
    this.incidents = incidents;
    this.zone = zone;
  }

  record Option(String id, String label) {}

  record Target(String kind, long id, boolean publicView, Long quoteId, String label) {}

  record Summary(
      long id,
      String title,
      String summary,
      String deliveredAt,
      String readAt,
      boolean unread,
      boolean expired,
      Target target) {}

  record Page(List<Summary> entries, int page, int lastPage, long unreadCount) {}

  record ManualInfo(
      String categoryLabel,
      String accountNumber,
      String reason,
      String note,
      String statusLabel,
      String handler,
      BigDecimal balance,
      String createdAt) {}

  record FeedbackView(String outcomeLabel, String note, String sender, String submittedAt) {}

  record BillInfo(
      String kindLabel,
      String accountNumber,
      LocalDate periodStart,
      LocalDate periodEnd,
      LocalDate dueDate,
      BigDecimal amountDue,
      boolean overdue) {}

  record Detail(
      long id,
      String title,
      String summary,
      String deliveredAt,
      String readAt,
      boolean unread,
      boolean expired,
      Target target,
      BillInfo bill,
      ManualInfo manual,
      Long incidentId,
      List<FeedbackView> feedback,
      List<Option> outcomes,
      boolean canFeedback) {}

  record FeedbackInput(Outcome outcome, String note) {}

  @GetMapping
  Page list(
      @RequestParam(defaultValue = "ALL") Filter filter,
      @RequestParam(defaultValue = "1") int page,
      @ModelAttribute("currentActor") Actor actor) {
    var result =
        inbox.list(
            filter,
            new BusinessList.Request(null, null, null, null, BusinessList.Sort.DEFAULT, page, 20),
            actor);
    return new Page(
        result.entries().stream().map(message -> summary(message, actor)).toList(),
        result.page(),
        result.lastPage(),
        inbox.unreadCount(actor));
  }

  @GetMapping("/unread")
  Map<String, Long> unread(@ModelAttribute("currentActor") Actor actor) {
    return Map.of("unreadCount", inbox.unreadCount(actor));
  }

  @GetMapping("/{id}")
  Detail detail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    return detailView(inbox.detail(id, actor), actor);
  }

  @PostMapping("/{id}/read")
  Detail read(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    var message = inbox.detail(id, actor);
    if (message.unread()) {
      inbox.markRead(id, actor);
    }
    return detailView(inbox.detail(id, actor), actor);
  }

  @PostMapping("/read-all")
  Map<String, Long> readAll(@ModelAttribute("currentActor") Actor actor) {
    inbox.markAllRead(actor);
    return Map.of("unreadCount", inbox.unreadCount(actor));
  }

  @PostMapping("/{id}/feedback")
  Detail feedback(
      @PathVariable long id,
      @RequestBody FeedbackInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (input == null || input.outcome() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择反馈结果。");
    }
    reminders.feedback(id, input.outcome(), input.note(), actor);
    return detailView(inbox.detail(id, actor), actor);
  }

  private Summary summary(ResidentInbox.Message message, Actor actor) {
    return new Summary(
        message.id(),
        message.title(),
        message.summary(),
        format(message.deliveredAt()),
        format(message.readAt()),
        message.unread(),
        message.expired(),
        resolveTarget(message, actor));
  }

  private Detail detailView(ResidentInbox.Message message, Actor actor) {
    BillInfo bill = null;
    if (actor.role() == Role.RESIDENT && message.billId() != null && !message.manual()) {
      bill =
          new BillInfo(
              message.kind() == null ? "" : message.kind().label,
              message.accountNumber(),
              message.periodStart(),
              message.periodEnd(),
              message.dueDate(),
              message.amountDue(),
              message.dueDate() != null && message.overdue(LocalDate.now(zone)));
    }
    ManualInfo manual = null;
    Long incidentId = null;
    List<FeedbackView> feedback = List.of();
    List<Option> outcomes = List.of();
    boolean canFeedback = false;
    if (actor.role() == Role.RESIDENT && message.manual()) {
      var r = reminders.residentReminder(message.manualReminderId());
      manual =
          new ManualInfo(
              r.category().label,
              r.accountNumber(),
              r.reason(),
              r.note(),
              r.status().label,
              r.handler(),
              r.balance(),
              format(r.createdAt()));
      incidentId = incidents.linked(message.manualReminderId(), actor);
      feedback =
          reminders.residentFeedback(message.id()).stream()
              .map(
                  f ->
                      new FeedbackView(
                          f.outcome().label, f.note(), f.sender(), format(f.submittedAt())))
              .toList();
      outcomes = Arrays.stream(Outcome.values()).map(o -> new Option(o.name(), o.label)).toList();
      canFeedback = !message.expired();
    }
    return new Detail(
        message.id(),
        message.title(),
        message.summary(),
        format(message.deliveredAt()),
        format(message.readAt()),
        message.unread(),
        message.expired(),
        resolveTarget(message, actor),
        bill,
        manual,
        incidentId,
        feedback,
        outcomes,
        canFeedback);
  }

  private Target resolveTarget(ResidentInbox.Message message, Actor actor) {
    String raw = WorkflowNotices.target(message);
    if (raw == null) {
      if (actor.role() == Role.RESIDENT && message.manual() && !message.expired()) {
        return new Target("BILLS", 0, false, null, "查看水电账单");
      }
      return null;
    }
    String path = URI.create(raw).getPath();
    if (path == null) return null;
    if (actor.role() != Role.RESIDENT) return staffTarget(path, actor.role());

    var repair = REPAIR_PATH.matcher(path);
    if (repair.matches()) {
      long id = Long.parseLong(repair.group(1));
      Long quoteId = null;
      if (message.progressKey() != null
          && message.progressKey().matches("REPAIR_QUOTE:[0-9]{1,18}")) {
        quoteId = Long.parseLong(message.progressKey().substring("REPAIR_QUOTE:".length()));
      }
      return new Target(
          "REPAIR",
          id,
          repair.group(2) != null,
          quoteId,
          quoteId == null ? "查看工单 #" + id : "查看工单 #" + id + " 报价");
    }
    var meal = MEAL_PATH.matcher(path);
    if (meal.matches()) {
      long id = Long.parseLong(meal.group(1));
      return new Target("MEAL", id, false, null, "查看助餐订单 #" + id);
    }
    if ("/resident/pets/new".equals(path)) {
      return new Target("PET_PUBLISH", 0, false, null, "去发布宠物照护需求");
    }
    var pet = PET_PATH.matcher(path);
    if (pet.matches()) {
      long id = Long.parseLong(pet.group(1));
      return new Target("PET", id, false, null, "查看宠物照护 #" + id);
    }
    var billLink = BILL_LINK_PATH.matcher(path);
    if (billLink.matches()) {
      long id = Long.parseLong(billLink.group(1));
      return new Target("BILL_LINK", id, false, null, "查看户号关联申请 #" + id);
    }
    var bill = BILL_PATH.matcher(path);
    if (bill.matches()) {
      long id = Long.parseLong(bill.group(1));
      return new Target("BILL", id, false, null, "查看水电账单 #" + id);
    }
    var plan = PLAN_PATH.matcher(path);
    if (plan.matches()) {
      long id = Long.parseLong(plan.group(1));
      return new Target("PLAN", id, false, null, "查看周期计划 #" + id);
    }
    var incident = INCIDENT_PATH.matcher(path);
    if (incident.matches()) {
      long id = Long.parseLong(incident.group(1));
      return new Target("INCIDENT", id, false, null, "查看异常记录 #" + id);
    }
    if ("/resident/square/mine".equals(path)) {
      return new Target("SQUARE_MINE", 0, false, null, "查看邻里广场");
    }
    return null;
  }

  private record StaffRoute(Role role, String path, String module, String label, boolean detail) {}

  private static final List<StaffRoute> STAFF_ROUTES =
      List.of(
          new StaffRoute(Role.ADMIN, "/admin/repairs", "AdminRepairs", "查看工单", true),
          new StaffRoute(Role.ADMIN, "/admin/bills", "AdminBills", "查看水电账单", true),
          new StaffRoute(Role.ADMIN, "/admin/incidents", "AdminIncidents", "查看异常记录", true),
          new StaffRoute(Role.ADMIN, "/admin/registrations", "AdminRegistrations", "查看账号审核", false),
          new StaffRoute(Role.ADMIN, "/admin/square/reviews", "AdminPostReviews", "查看帖子审核", true),
          new StaffRoute(
              Role.ADMIN, "/admin/utility-links/requests", "AdminUtilityLinks", "查看户号关联申请", true),
          new StaffRoute(
              Role.ADMIN, "/admin/pet-qualifications", "AdminPetQualifications", "查看宠物照护审核", false),
          new StaffRoute(Role.ADMIN, "/admin/pet-refusals", "AdminPetRefusals", "查看拒绝派单申请", true),
          new StaffRoute(Role.PARTNER, "/partner/repairs", "RepairDispatches", "查看工单", true),
          new StaffRoute(
              Role.RESTAURANT, "/staff/restaurant/meals/orders", "MealOrders", "查看助餐订单", true),
          new StaffRoute(
              Role.RESTAURANT, "/staff/restaurant/plan-changes", "PlanChanges", "查看周期变更", false),
          new StaffRoute(
              Role.COURIER, "/staff/courier/meals/orders", "CourierDeliveries", "查看配送订单", true),
          new StaffRoute(Role.CARER, "/staff/carer/pets", "CarerTasks", "查看照护任务", true),
          new StaffRoute(Role.CARER, "/staff/carer/plan-changes", "PlanChanges", "查看周期变更", false),
          new StaffRoute(
              Role.CARER, "/staff/carer/qualification", "CarerTasks", "查看照护任务与资格", false));

  private static Target staffTarget(String path, Role role) {
    for (StaffRoute route : STAFF_ROUTES) {
      if (route.role() != role) continue;
      if (path.equals(route.path())) {
        return new Target("STAFF_" + route.module(), 0, false, null, route.label());
      }
      if (!path.startsWith(route.path() + "/")) continue;
      String suffix = path.substring(route.path().length() + 1);
      if (!suffix.matches("[0-9]{1,18}")) continue;
      long id = route.detail() ? Long.parseLong(suffix) : 0L;
      return new Target(
          "STAFF_" + route.module(),
          id,
          false,
          null,
          id == 0 ? route.label() : route.label() + " #" + id);
    }
    return null;
  }

  private String format(OffsetDateTime value) {
    return value == null ? null : DATE_TIME.format(value.atZoneSameInstant(zone));
  }
}
