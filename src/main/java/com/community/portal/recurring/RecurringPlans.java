package com.community.portal.recurring;

import com.community.portal.household.FamilyPermission.Action;
import com.community.portal.identity.Actor;
import com.community.portal.identity.IdentityService;
import com.community.portal.identity.Role;
import com.community.portal.meal.MealCheckout;
import com.community.portal.meal.MealCheckout.PlanSetup;
import com.community.portal.pet.PetCare;
import com.community.portal.recurring.PlanTypes.Business;
import com.community.portal.recurring.PlanTypes.Change;
import com.community.portal.recurring.PlanTypes.ChangeForm;
import com.community.portal.recurring.PlanTypes.ChangeKind;
import com.community.portal.recurring.PlanTypes.Day;
import com.community.portal.recurring.PlanTypes.Decision;
import com.community.portal.recurring.PlanTypes.Detail;
import com.community.portal.recurring.PlanTypes.Form;
import com.community.portal.recurring.PlanTypes.Occurrence;
import com.community.portal.recurring.PlanTypes.PetSetup;
import com.community.portal.recurring.PlanTypes.Plan;
import com.community.portal.recurring.PlanTypes.Schedule;
import com.community.portal.recurring.PlanTypes.StaffChange;
import com.community.portal.recurring.PlanTypes.State;
import com.community.portal.recurring.PlanTypes.Target;
import com.community.portal.recurring.PlanTypes.Version;
import com.community.portal.web.FormText;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class RecurringPlans {
  private final PlanRepository repository;
  private final MealCheckout meals;
  private final PetCare pets;
  private final IdentityService identities;
  private final ObjectMapper json;
  private final TransactionTemplate transaction;
  private final ZoneId zone;
  private final int days;

  RecurringPlans(
      PlanRepository repository,
      MealCheckout meals,
      PetCare pets,
      IdentityService identities,
      ObjectMapper json,
      PlatformTransactionManager transactions,
      ZoneId zone,
      @Value("${app.recurring-window-days:14}") int days) {
    this.repository = repository;
    this.meals = meals;
    this.pets = pets;
    this.identities = identities;
    this.json = json;
    this.transaction = new TransactionTemplate(transactions);
    this.zone = zone;
    if (days < 1 || days > 60) {
      throw new IllegalArgumentException("app.recurring-window-days must be between 1 and 60");
    }
    this.days = days;
  }

  @Transactional
  public long create(Form form, Map<Long, Integer> quantities, Actor actor) {
    if (form.business() == null || form.itemId() == null) {
      throw invalid("请选择服务和家庭对象。");
    }
    Target target = repository.target(form.itemId(), form.business(), actor);
    Version version = version(form.business(), target.id(), today(), form, quantities, actor, null);
    if (form.business() == Business.MEAL) {
      meals.validatePlanForSave(read(version, PlanSetup.class), actor);
    }
    long id = repository.create(target, actor);
    repository.saveVersion(id, version, actor);
    return id;
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Detail detail(long id, Actor actor) {
    Plan plan = repository.plan(id, actor, false);
    List<Version> versions = repository.versions(id);
    List<Change> history = repository.history(id);
    var pending =
        history.stream()
            .filter(c -> c.decision() == Decision.PENDING)
            .collect(Collectors.toMap(Change::occurrenceId, Function.identity()));
    var stored =
        repository.occurrences(id).stream()
            .collect(Collectors.toMap(Occurrence::originalDate, Function.identity()));
    var dates = new TreeSet<>(stored.keySet());
    nearDates().stream().filter(date -> scheduled(versions, date) != null).forEach(dates::add);
    var rows =
        dates.stream()
            .map(
                date -> {
                  Occurrence occurrence = stored.get(date);
                  Version version = scheduled(versions, date);
                  Schedule schedule =
                      occurrence == null
                          ? version.on(date)
                          : plannedTime(occurrence, version, date);
                  return new Day(
                      date,
                      schedule,
                      occurrence,
                      occurrence == null ? null : pending.get(occurrence.id()),
                      version != null || (occurrence != null && occurrence.customTime()));
                })
            .toList();
    return new Detail(
        plan,
        versions,
        rows,
        history,
        repository.can(plan.itemId(), Action.CREATE_SERVICE, actor, false),
        repository.can(plan.itemId(), Action.RESCHEDULE, actor, false),
        repository.can(plan.itemId(), Action.CANCEL, actor, false));
  }

  public void requireVisible(long id, Actor actor) {
    repository.plan(id, actor, false);
  }

  public record Impact(
      LocalDate date, Schedule current, Schedule proposed, String retained, String href) {}

  public record Draft(
      UUID token,
      long planId,
      long baseVersion,
      Version version,
      boolean editsPrivateFields,
      List<Impact> impact) {}

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Draft preview(long id, Form form, Map<Long, Integer> quantities, Actor actor) {
    Plan plan = repository.plan(id, actor, false);
    if (!repository.can(plan.itemId(), Action.RESCHEDULE, actor, false)) {
      throw new AccessDeniedException("当前账号无权修改后续计划。");
    }
    var previous = repository.versions(id);
    boolean editsPrivateFields =
        plan.kind() == Business.PET && repository.can(plan.itemId(), Action.CONFIRM, actor, false);
    var unchanged =
        plan.kind() == Business.PET && !editsPrivateFields
            ? read(previous.getFirst(), PetSetup.class)
            : null;
    Version newVersion =
        version(plan.kind(), plan.itemId(), form.effectiveOn(), form, quantities, actor, unchanged);
    var stored =
        repository.occurrences(id).stream()
            .collect(Collectors.toMap(Occurrence::originalDate, Function.identity()));
    var dates = new TreeSet<>(nearDates());
    dates.addAll(stored.keySet());
    var impact =
        dates.stream()
            .filter(day -> !day.isBefore(newVersion.effectiveOn()))
            .map(
                day -> {
                  Version old = scheduled(previous, day);
                  Occurrence occurrence = stored.get(day);
                  if (occurrence != null
                      && (occurrence.linked() || occurrence.closed() || occurrence.customTime())) {
                    String kept = occurrence.state().label;
                    if (occurrence.linked()) {
                      kept += " · " + occurrence.businessState();
                    }
                    Schedule current = confirmedTime(occurrence, occurrence.schedule());
                    return new Impact(day, current, current, kept, occurrence.href());
                  }
                  return new Impact(
                      day,
                      old == null ? null : old.on(day),
                      newVersion.includes(day) ? newVersion.on(day) : null,
                      null,
                      null);
                })
            .filter(row -> row.current() != null || row.proposed() != null)
            .toList();
    return new Draft(
        UUID.randomUUID(), id, previous.getFirst().id(), newVersion, editsPrivateFields, impact);
  }

  @Transactional
  public void revise(Draft draft, Actor actor) {
    Plan plan = repository.plan(draft.planId(), actor, true);
    repository.require(plan.itemId(), Action.RESCHEDULE, actor);
    if (draft.editsPrivateFields()) {
      repository.require(plan.itemId(), Action.CONFIRM, actor);
    }
    if (repository.versions(plan.id()).getFirst().id() != draft.baseVersion()
        || draft.version().effectiveOn().isBefore(today())) {
      throw conflict("已有更新或生效日期已过，请重新预览。");
    }
    if (plan.kind() == Business.MEAL) {
      meals.validatePlanForSave(read(draft.version(), PlanSetup.class), actor);
    }
    repository.saveVersion(plan.id(), draft.version(), actor);
  }

  public void generate(long id, LocalDate requested, Actor actor) {
    List<LocalDate> dates =
        transaction.execute(
            status -> {
              Plan plan = repository.plan(id, actor, true);
              repository.require(plan.itemId(), Action.CREATE_SERVICE, actor);
              if (requested != null) {
                return List.of(requested);
              }
              var versions = repository.versions(id);
              var selected = new TreeSet<>(nearDates());
              selected.removeIf(day -> scheduled(versions, day) == null);
              repository.occurrences(id).stream()
                  .filter(
                      o ->
                          !o.linked() && !o.closed() && o.customTime() && inWindow(o.serviceDate()))
                  .map(Occurrence::originalDate)
                  .forEach(selected::add);
              return List.copyOf(selected);
            });
    for (LocalDate day : dates) {
      generateOne(id, day, requested != null, actor);
    }
  }

  private record Work(Plan plan, Version version, Schedule schedule, Occurrence existing) {}

  private void generateOne(long id, LocalDate date, boolean explicit, Actor actor) {
    // Business services join this per-occurrence transaction. A failure rolls back the new
    // business row before a separate transaction records the reason for a retry.
    Work[] attempt = new Work[1];
    try {
      transaction.executeWithoutResult(
          tx -> {
            Work work = pendingWork(id, date, actor);
            if (work == null) {
              return;
            }
            if (!inWindow(work.schedule().day())) {
              if (explicit) {
                throw invalid("实际服务日期不在当前生成窗口内。");
              }
              return;
            }
            attempt[0] = work;
            Occurrence occurrence =
                work.existing() == null
                    ? repository.materialize(id, date, work.schedule())
                    : work.existing();
            Schedule time = work.schedule();
            long linked =
                switch (work.plan().kind()) {
                  case MEAL ->
                      meals.reserveOccurrence(
                          work.plan().itemId(),
                          time.day(),
                          time.start(),
                          time.end(),
                          read(work.version(), PlanSetup.class),
                          UUID.nameUUIDFromBytes(
                              ("recurring-meal/" + id + "/" + date)
                                  .getBytes(StandardCharsets.UTF_8)),
                          actor);
                  case PET ->
                      pets.publish(
                          read(work.version(), PetSetup.class).publish(work.plan().itemId(), time),
                          actor);
                };
            repository.link(occurrence, time, work.plan().kind(), linked);
          });
    } catch (ResponseStatusException
        | AccessDeniedException
        | DataAccessException
        | TransactionException failure) {
      Work failed = attempt[0];
      if (failed == null) {
        throw failure;
      }
      String reason;
      if (failure instanceof ResponseStatusException business) {
        reason = Objects.requireNonNullElse(business.getReason(), "业务校验失败，请检查安排后重试。");
      } else if (failure instanceof AccessDeniedException denied) {
        reason = denied.getMessage();
      } else {
        LoggerFactory.getLogger(RecurringPlans.class)
            .warn("Occurrence generation failed for plan {}", id, failure);
        reason = "暂时无法生成，请稍后重试。";
      }
      String savedReason = reason.length() > 500 ? reason.substring(0, 500) : reason;
      transaction.executeWithoutResult(
          tx -> {
            Work current = pendingWork(id, date, actor);
            if (current != null
                && failed.version().id() == current.version().id()
                && failed.schedule().equals(current.schedule())) {
              Occurrence row =
                  current.existing() == null
                      ? repository.materialize(id, date, current.schedule())
                      : current.existing();
              repository.update(
                  row, current.schedule(), State.FAILED, row.customTime(), savedReason);
            }
          });
    }
  }

  private Work pendingWork(long id, LocalDate date, Actor actor) {
    Plan plan = repository.plan(id, actor, true);
    repository.require(plan.itemId(), Action.CREATE_SERVICE, actor);
    Occurrence stored = repository.occurrence(id, date);
    if (stored != null && (stored.closed() || stored.linked())) {
      return null;
    }
    List<Version> versions = repository.versions(id);
    Version version = scheduled(versions, date);
    if (version == null && (stored == null || !stored.customTime())) {
      return null;
    }
    Version setup = version != null ? version : effective(versions, date);
    return new Work(
        plan,
        setup,
        stored == null ? version.on(date) : plannedTime(stored, version, date),
        stored);
  }

  @Transactional
  public void change(long id, LocalDate date, ChangeForm requested, Actor actor) {
    Plan plan = repository.plan(id, actor, true);
    ChangeForm form = checkedChange(requested);
    repository.require(plan.itemId(), permission(form), actor);
    Occurrence row = repository.occurrence(id, date);
    Version version = scheduled(repository.versions(id), date);
    if (row == null && (version == null || date.isBefore(today()))) {
      throw PlanRepository.missing();
    }
    if (row == null) {
      row = repository.materialize(id, date, version.on(date));
    }
    Schedule old = plannedTime(row, version, date);
    Schedule actual = confirmedTime(row, old);
    if (row.closed() || !future(actual)) {
      throw conflict("这次安排已开始、暂停或取消。");
    }
    long occurrenceId = row.id();
    if (repository.history(id).stream()
        .anyMatch(
            change ->
                change.occurrenceId() == occurrenceId && change.decision() == Decision.PENDING)) {
      throw conflict("这次安排已有待确认的变更。");
    }
    if (form.kind() == ChangeKind.RESCHEDULE && old.equals(form.proposed())) {
      throw invalid("请选择不同的日期或时段。");
    }
    boolean immediate = apply(plan, row, old, form, actor, null);
    repository.change(row, actual, form, immediate ? Decision.APPLIED : Decision.PENDING, actor);
  }

  @Transactional
  public void decide(long id, boolean approve, Actor staff) {
    StaffChange visible = staffChange(id, staff);
    Plan plan = repository.staffPlan(visible.planId(), staff);
    staffChange(id, staff);
    Change request =
        repository.history(plan.id()).stream()
            .filter(change -> change.id() == id)
            .findFirst()
            .orElseThrow(PlanRepository::missing);
    if (approve) {
      Actor resident =
          identities
              .activeAccount(request.requestedBy())
              .filter(a -> a.role() == Role.RESIDENT && a.communityId() == plan.communityId())
              .orElseThrow(() -> conflict("申请账号已停用或不属于本社区。"));
      repository.plan(plan.id(), resident, true);
      repository.require(plan.itemId(), permission(request.form()), resident);
      Occurrence row = repository.occurrence(plan.id(), request.originalDate());
      if (!future(confirmedTime(row, row.schedule()))) {
        throw conflict("原安排已开始。请拒绝变更并保留原记录。");
      }
      apply(plan, row, row.schedule(), checkedChange(request.form()), resident, staff);
    }
    repository.decide(id, approve ? Decision.APPLIED : Decision.REJECTED, staff);
  }

  private StaffChange staffChange(long id, Actor staff) {
    return repository.staffChanges(staff).stream()
        .filter(change -> change.id() == id)
        .findFirst()
        .orElseThrow(PlanRepository::missing);
  }

  private boolean apply(
      Plan plan, Occurrence row, Schedule old, ChangeForm form, Actor resident, Actor staff) {
    boolean move = form.kind() == ChangeKind.RESCHEDULE;
    Schedule target = move ? form.proposed() : old;
    if (row.linked()) {
      boolean changed =
          plan.kind() == Business.MEAL
              ? meals.changeOccurrence(
                  row.mealOrderId(),
                  move,
                  target.day(),
                  target.start(),
                  target.end(),
                  form.reason(),
                  resident,
                  staff)
              : pets.changeOccurrence(
                  row.petTaskId(),
                  move,
                  target.day(),
                  target.start(),
                  target.end(),
                  form.reason(),
                  resident,
                  staff);
      if (!changed) {
        return false;
      }
    }
    State state =
        switch (form.kind()) {
          case PAUSE -> State.PAUSED;
          case CANCEL -> State.CANCELLED;
          case RESCHEDULE -> row.linked() ? State.GENERATED : State.PLANNED;
        };
    repository.update(row, target, state, move || row.customTime(), null);
    return true;
  }

  private Version version(
      Business kind,
      long item,
      LocalDate effective,
      Form form,
      Map<Long, Integer> quantities,
      Actor actor,
      PetSetup privateFields) {
    if (effective == null
        || effective.isBefore(today())
        || form.startsOn() == null
        || form.endsOn() == null
        || form.endsOn().isBefore(form.startsOn())
        || form.endsOn().isBefore(effective)
        || form.startsOn().getYear() < 1
        || form.endsOn().getYear() > 9999
        || form.weekdays() == null
        || form.weekdays().isEmpty()
        || !validTime(form.startTime(), form.endTime())) {
      throw invalid("请检查计划日期、重复星期、生效日和服务时段。");
    }
    Object setup;
    if (kind == Business.MEAL) {
      PlanSetup meal = form.meal(quantities);
      meals.validatePlan(meal, actor);
      setup = meal;
    } else {
      PetSetup pet = form.pet();
      if (privateFields != null) {
        pet =
            new PetSetup(
                pet.petType(),
                pet.durationMinutes(),
                pet.items(),
                pet.fee(),
                pet.feeBasis(),
                pet.careCard(),
                privateFields.address(),
                privateFields.contact(),
                privateFields.handover());
      }
      pets.validatePlan(
          pet.publish(item, new Schedule(effective, form.startTime(), form.endTime())));
      setup = pet;
    }
    int week = form.weekdays().stream().distinct().mapToInt(PlanTypes::bit).sum();
    return new Version(
        0,
        effective,
        form.startsOn(),
        form.endsOn(),
        week,
        form.startTime(),
        form.endTime(),
        encode(setup));
  }

  private ChangeForm checkedChange(ChangeForm form) {
    if (form.kind() == null) {
      throw invalid("请选择单次操作。");
    }
    String reason = FormText.required(form.reason(), "变更原因", 250);
    if (form.kind() != ChangeKind.RESCHEDULE) {
      return new ChangeForm(form.kind(), null, null, null, reason);
    }
    if (form.serviceDate() == null
        || form.serviceDate().getYear() > 9999
        || !validTime(form.startTime(), form.endTime())
        || !future(form.proposed())) {
      throw invalid("请填写未来的改约日期和有效时段。");
    }
    return new ChangeForm(
        form.kind(), form.serviceDate(), form.startTime(), form.endTime(), reason);
  }

  static Version scheduled(List<Version> versions, LocalDate day) {
    Version version = effective(versions, day);
    return version == null || !version.includes(day) ? null : version;
  }

  private static Version effective(List<Version> versions, LocalDate day) {
    return versions.stream().filter(v -> !day.isBefore(v.effectiveOn())).findFirst().orElse(null);
  }

  private static Schedule plannedTime(Occurrence row, Version version, LocalDate date) {
    return row.linked() || row.closed() || row.customTime() || version == null
        ? row.schedule()
        : version.on(date);
  }

  private Schedule confirmedTime(Occurrence row, Schedule fallback) {
    if (row.agreedStart() == null) {
      return fallback;
    }
    var start = row.agreedStart().atZoneSameInstant(zone);
    return new Schedule(
        start.toLocalDate(),
        start.toLocalTime(),
        row.agreedEnd().atZoneSameInstant(zone).toLocalTime());
  }

  public LocalDate today() {
    return LocalDate.now(zone);
  }

  public int days() {
    return days;
  }

  private List<LocalDate> nearDates() {
    return today().datesUntil(today().plusDays(days)).toList();
  }

  private boolean inWindow(LocalDate day) {
    return !day.isBefore(today()) && day.isBefore(today().plusDays(days));
  }

  private boolean future(Schedule time) {
    return time.day().atTime(time.start()).isAfter(LocalDateTime.now(zone));
  }

  private static boolean validTime(java.time.LocalTime start, java.time.LocalTime end) {
    return start != null && end != null && end.isAfter(start);
  }

  private static Action permission(ChangeForm form) {
    return form.kind() == ChangeKind.RESCHEDULE ? Action.RESCHEDULE : Action.CANCEL;
  }

  private String encode(Object value) {
    try {
      return json.writeValueAsString(value);
    } catch (JsonProcessingException error) {
      throw new IllegalStateException("Could not save recurring plan data", error);
    }
  }

  <T> T read(Version version, Class<T> type) {
    try {
      return json.readValue(version.setup(), type);
    } catch (JsonProcessingException error) {
      throw new IllegalStateException("Could not read recurring plan data", error);
    }
  }

  private static ResponseStatusException invalid(String message) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
  }

  private static ResponseStatusException conflict(String message) {
    return new ResponseStatusException(HttpStatus.CONFLICT, message);
  }
}
