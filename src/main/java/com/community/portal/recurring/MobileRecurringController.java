package com.community.portal.recurring;

import com.community.portal.household.FamilyPermission.Action;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import com.community.portal.meal.MealCheckout;
import com.community.portal.meal.MealMode;
import com.community.portal.pet.PetTypes;
import com.community.portal.recurring.PlanTypes.Business;
import com.community.portal.recurring.PlanTypes.Change;
import com.community.portal.recurring.PlanTypes.ChangeForm;
import com.community.portal.recurring.PlanTypes.ChangeKind;
import com.community.portal.recurring.PlanTypes.Day;
import com.community.portal.recurring.PlanTypes.Form;
import com.community.portal.recurring.PlanTypes.Occurrence;
import com.community.portal.recurring.PlanTypes.PetSetup;
import com.community.portal.recurring.PlanTypes.Plan;
import com.community.portal.recurring.PlanTypes.Schedule;
import com.community.portal.recurring.PlanTypes.State;
import com.community.portal.recurring.PlanTypes.Target;
import com.community.portal.recurring.PlanTypes.Version;
import jakarta.servlet.http.HttpSession;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/plans")
public class MobileRecurringController {
  static final String DRAFT = "mobile-recurring-plan-change";
  private static final String[] WEEKDAY_LABELS = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};
  private static final DateTimeFormatter DATE_TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
  private static final DateTimeFormatter TIME_ONLY = DateTimeFormatter.ofPattern("HH:mm");

  private final RecurringPlans plans;
  private final PlanRepository repository;
  private final MealCheckout meals;
  private final ZoneId zone;

  MobileRecurringController(
      RecurringPlans plans, PlanRepository repository, MealCheckout meals, ZoneId zone) {
    this.plans = plans;
    this.repository = repository;
    this.meals = meals;
    this.zone = zone;
  }

  record Option(String id, String label) {}

  record RestaurantOption(long id, String name) {}

  record PlanSummary(long id, long itemId, String name, Business business, String businessLabel) {}

  record PlanList(List<PlanSummary> plans) {}

  record OptionsResponse(
      Business business,
      String businessLabel,
      LocalDate today,
      int windowDays,
      List<Option> weekdays,
      List<Target> targets,
      List<RestaurantOption> restaurants,
      List<MealCheckout.PlanOption> mealOptions,
      List<Option> modes,
      List<Option> petKinds,
      List<Option> petItems,
      List<Option> feeBases) {}

  record VersionView(
      long id,
      LocalDate effectiveOn,
      LocalDate startsOn,
      LocalDate endsOn,
      List<DayOfWeek> weekdays,
      List<String> weekdayLabels,
      LocalTime startTime,
      LocalTime endTime) {}

  record MealSetupView(
      long restaurantId,
      MealMode mode,
      Map<Long, Integer> quantities,
      String contactName,
      String contactPhone) {}

  record PetSetupView(
      PetTypes.Kind petType,
      int durationMinutes,
      List<PetTypes.Item> items,
      BigDecimal fee,
      PetTypes.FeeBasis feeBasis,
      String careCard,
      String address,
      String contact,
      String handover) {}

  record PendingView(
      long id,
      ChangeKind kind,
      String kindLabel,
      LocalDate newDate,
      LocalTime newStart,
      LocalTime newEnd,
      String reason) {}

  record DayView(
      LocalDate date,
      Schedule schedule,
      Long occurrenceId,
      State state,
      String stateLabel,
      Long mealOrderId,
      Long petTaskId,
      String businessState,
      String agreedLabel,
      String failure,
      boolean eligible,
      PendingView pending,
      boolean canRetry,
      boolean canPauseOrCancel,
      boolean canReschedule) {}

  record ChangeView(
      long id,
      long occurrenceId,
      LocalDate originalDate,
      ChangeKind kind,
      String kindLabel,
      PlanTypes.Decision decision,
      String decisionLabel,
      LocalDate oldDate,
      LocalTime oldStart,
      LocalTime oldEnd,
      LocalDate newDate,
      LocalTime newStart,
      LocalTime newEnd,
      String reason,
      String requesterName,
      String requestedAt,
      String deciderName,
      String decidedAt) {}

  record DetailResponse(
      PlanSummary plan,
      LocalDate today,
      LocalDate until,
      int windowDays,
      List<VersionView> versions,
      List<DayView> days,
      List<ChangeView> history,
      boolean canCreate,
      boolean canReschedule,
      boolean canCancel) {}

  record EditResponse(
      PlanSummary plan,
      LocalDate today,
      List<Option> weekdays,
      VersionView version,
      boolean hidePrivate,
      MealSetupView meal,
      PetSetupView pet,
      List<RestaurantOption> restaurants,
      List<MealCheckout.PlanOption> mealOptions,
      List<Option> modes,
      List<Option> petKinds,
      List<Option> petItems,
      List<Option> feeBases) {}

  record PlanInput(
      Business business,
      Long itemId,
      LocalDate effectiveOn,
      LocalDate startsOn,
      LocalDate endsOn,
      List<DayOfWeek> weekdays,
      LocalTime startTime,
      LocalTime endTime,
      Long restaurantId,
      MealMode mode,
      Map<Long, Integer> quantities,
      String contactName,
      String contactPhone,
      PetTypes.Kind petType,
      Integer durationMinutes,
      List<PetTypes.Item> items,
      BigDecimal fee,
      PetTypes.FeeBasis feeBasis,
      String careCard,
      String address,
      String contact,
      String handover) {}

  record ImpactView(
      LocalDate date,
      Schedule current,
      Schedule proposed,
      String retained,
      Long mealOrderId,
      Long petTaskId) {}

  record PreviewResponse(UUID token, long planId, VersionView version, List<ImpactView> impact) {}

  record ReviseInput(UUID token) {}

  record GenerateInput(LocalDate date) {}

  record ChangeInput(
      ChangeKind kind,
      LocalDate serviceDate,
      LocalTime startTime,
      LocalTime endTime,
      String reason) {}

  record Saved(long id) {}

  @GetMapping
  PlanList list(@ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return new PlanList(
        repository.plans(actor).stream().map(MobileRecurringController::summary).toList());
  }

  @GetMapping("/options")
  OptionsResponse options(
      @RequestParam Business business, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    var targets = repository.targets(actor).stream().filter(t -> t.kind() == business).toList();
    var mealData = business == Business.MEAL ? loadMealOptions(actor) : null;
    return new OptionsResponse(
        business,
        business.label,
        plans.today(),
        plans.days(),
        weekdayOptions(),
        targets,
        mealData == null ? List.of() : mealData.restaurants(),
        mealData == null ? List.of() : mealData.options(),
        business == Business.MEAL ? enumOptions(MealMode.values(), mode -> mode.label) : List.of(),
        business == Business.PET
            ? enumOptions(PetTypes.Kind.values(), kind -> kind.label)
            : List.of(),
        business == Business.PET
            ? enumOptions(PetTypes.Item.values(), item -> item.label)
            : List.of(),
        business == Business.PET
            ? enumOptions(PetTypes.FeeBasis.values(), basis -> basis.label)
            : List.of());
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  Saved create(@RequestBody PlanInput input, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    long id =
        plans.create(
            toForm(input, input.business(), input.itemId()), quantities(input.quantities()), actor);
    return new Saved(id);
  }

  @GetMapping("/{id}")
  DetailResponse detail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return detailView(id, actor);
  }

  @GetMapping("/{id}/edit")
  EditResponse edit(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    var plan = repository.plan(id, actor, false);
    if (!repository.can(plan.itemId(), Action.RESCHEDULE, actor, false)) {
      throw new AccessDeniedException("当前账号无权修改后续计划。");
    }
    var version = repository.versions(id).getFirst();
    boolean hidePrivate =
        plan.kind() == Business.PET && !repository.can(plan.itemId(), Action.CONFIRM, actor, false);
    MealSetupView meal = null;
    PetSetupView pet = null;
    MealOptionBundle mealData = null;
    if (plan.kind() == Business.MEAL) {
      var setup = plans.read(version, MealCheckout.PlanSetup.class);
      meal =
          new MealSetupView(
              setup.restaurantId(),
              setup.mode(),
              setup.quantities() == null ? Map.of() : setup.quantities(),
              setup.contactName(),
              setup.contactPhone());
      mealData = loadMealOptions(actor);
    } else {
      var setup = plans.read(version, PetSetup.class);
      pet =
          new PetSetupView(
              setup.petType(),
              setup.durationMinutes(),
              setup.items() == null ? List.of() : setup.items(),
              setup.fee(),
              setup.feeBasis(),
              setup.careCard(),
              hidePrivate ? null : setup.address(),
              hidePrivate ? null : setup.contact(),
              hidePrivate ? null : setup.handover());
    }
    return new EditResponse(
        summary(plan),
        plans.today(),
        weekdayOptions(),
        versionView(version),
        hidePrivate,
        meal,
        pet,
        mealData == null ? List.of() : mealData.restaurants(),
        mealData == null ? List.of() : mealData.options(),
        plan.kind() == Business.MEAL
            ? enumOptions(MealMode.values(), mode -> mode.label)
            : List.of(),
        plan.kind() == Business.PET
            ? enumOptions(PetTypes.Kind.values(), kind -> kind.label)
            : List.of(),
        plan.kind() == Business.PET
            ? enumOptions(PetTypes.Item.values(), item -> item.label)
            : List.of(),
        plan.kind() == Business.PET
            ? enumOptions(PetTypes.FeeBasis.values(), basis -> basis.label)
            : List.of());
  }

  @PostMapping("/{id}/preview")
  PreviewResponse preview(
      @PathVariable long id,
      @RequestBody PlanInput input,
      @ModelAttribute("currentActor") Actor actor,
      HttpSession session) {
    actor.requireRole(Role.RESIDENT);
    var draft =
        plans.preview(
            id,
            toForm(input, input.business(), input.itemId()),
            quantities(input.quantities()),
            actor);
    session.setAttribute(DRAFT, draft);
    return new PreviewResponse(
        draft.token(),
        draft.planId(),
        versionView(draft.version()),
        draft.impact().stream().map(MobileRecurringController::impactView).toList());
  }

  @PostMapping("/{id}/revise")
  DetailResponse revise(
      @PathVariable long id,
      @RequestBody ReviseInput input,
      HttpSession session,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (input == null
        || input.token() == null
        || !(session.getAttribute(DRAFT) instanceof RecurringPlans.Draft draft)
        || draft.planId() != id
        || !draft.token().equals(input.token())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "预览已失效，请重新预览。");
    }
    plans.revise(draft, actor);
    session.removeAttribute(DRAFT);
    return detailView(id, actor);
  }

  @PostMapping("/{id}/generate")
  DetailResponse generate(
      @PathVariable long id,
      @RequestBody(required = false) GenerateInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    plans.generate(id, input == null ? null : input.date(), actor);
    return detailView(id, actor);
  }

  @PostMapping("/{id}/days/{date}/change")
  DetailResponse change(
      @PathVariable long id,
      @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
      @RequestBody ChangeInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (input == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写变更内容。");
    }
    plans.change(
        id,
        date,
        new ChangeForm(
            input.kind(), input.serviceDate(), input.startTime(), input.endTime(), input.reason()),
        actor);
    return detailView(id, actor);
  }

  private DetailResponse detailView(long id, Actor actor) {
    var detail = plans.detail(id, actor);
    LocalDate today = plans.today();
    int windowDays = plans.days();
    LocalDate until = today.plusDays(windowDays - 1);
    return new DetailResponse(
        summary(detail.plan()),
        today,
        until,
        windowDays,
        detail.versions().stream().map(MobileRecurringController::versionView).toList(),
        detail.days().stream()
            .map(
                day ->
                    dayView(
                        day,
                        detail.canCreate(),
                        detail.canReschedule(),
                        detail.canCancel(),
                        today,
                        until))
            .toList(),
        detail.history().stream().map(this::changeView).toList(),
        detail.canCreate(),
        detail.canReschedule(),
        detail.canCancel());
  }

  private DayView dayView(
      Day day,
      boolean canCreate,
      boolean canReschedule,
      boolean canCancel,
      LocalDate today,
      LocalDate until) {
    Occurrence o = day.occurrence();
    State state = o == null ? State.PLANNED : o.state();
    boolean changeable =
        (o == null || !o.closed())
            && day.pending() == null
            && !day.schedule().day().isBefore(today);
    boolean canRetry =
        canCreate
            && day.eligible()
            && o != null
            && o.state() == State.FAILED
            && !day.schedule().day().isBefore(today)
            && !day.schedule().day().isAfter(until);
    return new DayView(
        day.date(),
        day.schedule(),
        o == null ? null : o.id(),
        state,
        state.label,
        o == null ? null : o.mealOrderId(),
        o == null ? null : o.petTaskId(),
        o == null ? null : o.businessState(),
        o == null ? null : formatAgreed(o.agreedStart(), o.agreedEnd()),
        o == null ? null : o.failure(),
        day.eligible(),
        day.pending() == null ? null : pendingView(day.pending()),
        canRetry,
        changeable && canCancel,
        changeable && canReschedule);
  }

  private ChangeView changeView(Change entry) {
    return new ChangeView(
        entry.id(),
        entry.occurrenceId(),
        entry.originalDate(),
        entry.kind(),
        entry.kind().label,
        entry.decision(),
        entry.decision().label,
        entry.oldDate(),
        entry.oldStart(),
        entry.oldEnd(),
        entry.newDate(),
        entry.newStart(),
        entry.newEnd(),
        entry.reason(),
        entry.requesterName(),
        formatInstant(entry.requestedAt()),
        entry.deciderName(),
        formatInstant(entry.decidedAt()));
  }

  private String formatAgreed(OffsetDateTime start, OffsetDateTime end) {
    if (start == null || end == null) {
      return null;
    }
    return DATE_TIME.format(start.atZoneSameInstant(zone))
        + "–"
        + TIME_ONLY.format(end.atZoneSameInstant(zone));
  }

  private String formatInstant(OffsetDateTime instant) {
    return instant == null ? null : DATE_TIME.format(instant.atZoneSameInstant(zone));
  }

  private record MealOptionBundle(
      List<RestaurantOption> restaurants, List<MealCheckout.PlanOption> options) {}

  private MealOptionBundle loadMealOptions(Actor actor) {
    var options = meals.planOptions(actor);
    Map<Long, String> restaurants = new LinkedHashMap<>();
    options.forEach(
        option -> restaurants.putIfAbsent(option.restaurantId(), option.restaurantName()));
    return new MealOptionBundle(
        restaurants.entrySet().stream()
            .map(entry -> new RestaurantOption(entry.getKey(), entry.getValue()))
            .toList(),
        options);
  }

  private static PlanSummary summary(Plan plan) {
    return new PlanSummary(plan.id(), plan.itemId(), plan.name(), plan.kind(), plan.kind().label);
  }

  private static VersionView versionView(Version version) {
    List<DayOfWeek> days = Arrays.stream(DayOfWeek.values()).filter(version::repeats).toList();
    List<String> labels = days.stream().map(day -> WEEKDAY_LABELS[day.getValue() - 1]).toList();
    return new VersionView(
        version.id(),
        version.effectiveOn(),
        version.startsOn(),
        version.endsOn(),
        days,
        labels,
        version.startTime(),
        version.endTime());
  }

  private static PendingView pendingView(Change pending) {
    return new PendingView(
        pending.id(),
        pending.kind(),
        pending.kind().label,
        pending.newDate(),
        pending.newStart(),
        pending.newEnd(),
        pending.reason());
  }

  private static ImpactView impactView(RecurringPlans.Impact impact) {
    Long mealOrderId = parseId(impact.href(), "/resident/meals/orders/");
    Long petTaskId = parseId(impact.href(), "/resident/pets/");
    return new ImpactView(
        impact.date(),
        impact.current(),
        impact.proposed(),
        impact.retained(),
        mealOrderId,
        petTaskId);
  }

  private static Long parseId(String href, String prefix) {
    if (href == null || !href.startsWith(prefix)) {
      return null;
    }
    try {
      return Long.parseLong(href.substring(prefix.length()));
    } catch (NumberFormatException ignored) {
      return null;
    }
  }

  private static Form toForm(PlanInput input, Business business, Long itemId) {
    return new Form(
        business,
        itemId,
        input.effectiveOn(),
        input.startsOn(),
        input.endsOn(),
        input.weekdays(),
        input.startTime(),
        input.endTime(),
        input.restaurantId(),
        input.mode(),
        input.contactName(),
        input.contactPhone(),
        input.petType(),
        input.durationMinutes(),
        input.items(),
        input.fee(),
        input.feeBasis(),
        input.careCard(),
        input.address(),
        input.contact(),
        input.handover());
  }

  private static Map<Long, Integer> quantities(Map<Long, Integer> raw) {
    if (raw == null || raw.isEmpty()) {
      return Map.of();
    }
    Map<Long, Integer> result = new LinkedHashMap<>();
    raw.forEach(
        (id, count) -> {
          if (id != null && count != null && count != 0) {
            result.put(id, count);
          }
        });
    return result;
  }

  private static List<Option> weekdayOptions() {
    var days = DayOfWeek.values();
    return Arrays.stream(days)
        .map(day -> new Option(day.name(), WEEKDAY_LABELS[day.getValue() - 1]))
        .toList();
  }

  private static <E extends Enum<E>> List<Option> enumOptions(
      E[] values, java.util.function.Function<E, String> label) {
    return Arrays.stream(values).map(v -> new Option(v.name(), label.apply(v))).toList();
  }
}
