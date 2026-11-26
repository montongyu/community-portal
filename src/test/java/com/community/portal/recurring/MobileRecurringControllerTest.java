package com.community.portal.recurring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.community.portal.household.FamilyPermission.Action;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.meal.MealCheckout;
import com.community.portal.meal.MealMode;
import com.community.portal.pet.PetTypes;
import com.community.portal.recurring.PlanTypes.Business;
import com.community.portal.recurring.PlanTypes.Change;
import com.community.portal.recurring.PlanTypes.ChangeForm;
import com.community.portal.recurring.PlanTypes.ChangeKind;
import com.community.portal.recurring.PlanTypes.Day;
import com.community.portal.recurring.PlanTypes.Decision;
import com.community.portal.recurring.PlanTypes.Detail;
import com.community.portal.recurring.PlanTypes.Occurrence;
import com.community.portal.recurring.PlanTypes.PetSetup;
import com.community.portal.recurring.PlanTypes.Plan;
import com.community.portal.recurring.PlanTypes.Schedule;
import com.community.portal.recurring.PlanTypes.State;
import com.community.portal.recurring.PlanTypes.Target;
import com.community.portal.recurring.PlanTypes.Version;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.server.ResponseStatusException;

class MobileRecurringControllerTest {
  private static final ZoneId ZONE = ZoneId.of("Asia/Singapore");
  private static final LocalDate TODAY = LocalDate.parse("2026-11-26");
  private static final Actor RESIDENT =
      new Actor(10, 10, "居民甲", 1, "桂雨社区", Role.RESIDENT, "LIGHT", null, "v1");
  private static final Actor STAFF =
      new Actor(20, 20, "餐厅员工", 1, "桂雨社区", Role.RESTAURANT, "LIGHT", null, "v1");

  private RecurringPlans plans;
  private PlanRepository repository;
  private MealCheckout meals;
  private MobileRecurringController controller;

  @BeforeEach
  void setUp() {
    plans = mock(RecurringPlans.class);
    repository = mock(PlanRepository.class);
    meals = mock(MealCheckout.class);
    controller = new MobileRecurringController(plans, repository, meals, ZONE);
    when(plans.today()).thenReturn(TODAY);
    when(plans.days()).thenReturn(14);
  }

  @Test
  void nonResidentCannotAccessPlanEndpoints() {
    assertThrows(AccessDeniedException.class, () -> controller.list(STAFF));
    assertThrows(AccessDeniedException.class, () -> controller.options(Business.MEAL, STAFF));
    assertThrows(AccessDeniedException.class, () -> controller.detail(1L, STAFF));
  }

  @Test
  void mealOptionsGroupRestaurantsAndFilterTargetsByBusiness() {
    when(repository.targets(RESIDENT))
        .thenReturn(
            List.of(
                new Target(1, 3, "李家", "李沐阳", Business.MEAL),
                new Target(2, 3, "李家", "云团", Business.PET)));
    when(meals.planOptions(RESIDENT))
        .thenReturn(
            List.of(
                new MealCheckout.PlanOption(5, "桂雨食堂", 11, "南瓜饭 · 小份"),
                new MealCheckout.PlanOption(5, "桂雨食堂", 12, "南瓜饭 · 大份")));

    var response = controller.options(Business.MEAL, RESIDENT);
    assertEquals(1, response.targets().size());
    assertEquals("李沐阳", response.targets().getFirst().name());
    assertEquals(1, response.restaurants().size());
    assertEquals("桂雨食堂", response.restaurants().getFirst().name());
    assertEquals(2, response.mealOptions().size());
    assertEquals(7, response.weekdays().size());
    assertTrue(response.petKinds().isEmpty());
  }

  @Test
  void editStripsPetPrivateFieldsWithoutConfirmPermission() {
    Plan petPlan = new Plan(7, 1, 8, "云团", Business.PET);
    Version v =
        new Version(
            2,
            TODAY,
            TODAY,
            TODAY.plusDays(30),
            PlanTypes.bit(DayOfWeek.MONDAY),
            LocalTime.of(9, 0),
            LocalTime.of(10, 0),
            "{}");
    PetSetup setup =
        new PetSetup(
            PetTypes.Kind.CAT,
            30,
            List.of(PetTypes.Item.FEED),
            new BigDecimal("40.00"),
            PetTypes.FeeBasis.VISIT,
            "喂粮换水",
            "3栋2单元501",
            "13800001111",
            "门卫处取钥匙");
    when(repository.plan(7L, RESIDENT, false)).thenReturn(petPlan);
    when(repository.can(8L, Action.RESCHEDULE, RESIDENT, false)).thenReturn(true);
    when(repository.can(8L, Action.CONFIRM, RESIDENT, false)).thenReturn(false);
    when(repository.versions(7L)).thenReturn(List.of(v));
    when(plans.read(v, PetSetup.class)).thenReturn(setup);

    var response = controller.edit(7L, RESIDENT);
    assertTrue(response.hidePrivate());
    assertNotNull(response.pet());
    assertEquals("喂粮换水", response.pet().careCard());
    assertNull(response.pet().address());
    assertNull(response.pet().contact());
    assertNull(response.pet().handover());
  }

  @Test
  void detailComputesRetryAndChangePermissionsMatchingWebRules() {
    Plan plan = new Plan(9, 1, 1, "李沐阳", Business.MEAL);
    Version v =
        new Version(
            1,
            TODAY,
            TODAY,
            TODAY.plusDays(20),
            PlanTypes.bit(DayOfWeek.FRIDAY),
            LocalTime.of(11, 30),
            LocalTime.of(12, 30),
            "{}");
    Schedule failedSchedule =
        new Schedule(TODAY.plusDays(1), LocalTime.of(11, 30), LocalTime.of(12, 30));
    Occurrence failedOccurrence =
        new Occurrence(
            100,
            9,
            TODAY.plusDays(1),
            TODAY.plusDays(1),
            LocalTime.of(11, 30),
            LocalTime.of(12, 30),
            State.FAILED,
            false,
            null,
            null,
            "当日无开放时段",
            null,
            null,
            null,
            null);
    Occurrence generatedWithPending =
        new Occurrence(
            101,
            9,
            TODAY.plusDays(2),
            TODAY.plusDays(2),
            LocalTime.of(11, 30),
            LocalTime.of(12, 30),
            State.GENERATED,
            false,
            55L,
            null,
            null,
            "ACCEPTED",
            null,
            OffsetDateTime.parse("2026-11-28T11:30+08:00"),
            OffsetDateTime.parse("2026-11-28T12:30+08:00"));
    Change pending =
        new Change(
            301,
            101,
            TODAY.plusDays(2),
            ChangeKind.PAUSE,
            Decision.PENDING,
            TODAY.plusDays(2),
            LocalTime.of(11, 30),
            LocalTime.of(12, 30),
            null,
            null,
            null,
            10,
            "临时外出",
            OffsetDateTime.parse("2026-11-26T10:00+08:00"),
            null,
            "居民甲",
            null);
    Detail detail =
        new Detail(
            plan,
            List.of(v),
            List.of(
                new Day(TODAY.plusDays(1), failedSchedule, failedOccurrence, null, true),
                new Day(
                    TODAY.plusDays(2),
                    generatedWithPending.schedule(),
                    generatedWithPending,
                    pending,
                    true)),
            List.of(pending),
            true,
            true,
            false);
    when(plans.detail(9L, RESIDENT)).thenReturn(detail);

    var response = controller.detail(9L, RESIDENT);
    assertEquals(TODAY.plusDays(13), response.until());
    assertEquals(2, response.days().size());

    var first = response.days().get(0);
    assertTrue(first.canRetry());
    assertTrue(first.canReschedule());
    assertFalse(first.canPauseOrCancel());
    assertEquals("当日无开放时段", first.failure());

    var second = response.days().get(1);
    assertFalse(second.canRetry());
    assertFalse(second.canReschedule());
    assertEquals(55L, second.mealOrderId());
    assertEquals("2026-11-28 11:30–12:30", second.agreedLabel());
    assertNotNull(second.pending());
  }

  @Test
  void previewAndReviseEnforceSessionTokenAndClearAfterApply() {
    MockHttpSession session = new MockHttpSession();
    UUID token = UUID.randomUUID();
    Version v =
        new Version(
            0,
            TODAY,
            TODAY,
            TODAY.plusDays(14),
            PlanTypes.bit(DayOfWeek.MONDAY),
            LocalTime.of(11, 0),
            LocalTime.of(12, 0),
            "{}");
    var draft =
        new RecurringPlans.Draft(
            token,
            4L,
            1L,
            v,
            false,
            List.of(
                new RecurringPlans.Impact(
                    TODAY.plusDays(1),
                    new Schedule(TODAY.plusDays(1), LocalTime.of(11, 0), LocalTime.of(12, 0)),
                    new Schedule(TODAY.plusDays(1), LocalTime.of(11, 0), LocalTime.of(12, 0)),
                    "已生成 · 待接单",
                    "/resident/meals/orders/88")));
    when(plans.preview(eq(4L), any(), any(), eq(RESIDENT))).thenReturn(draft);
    when(plans.detail(4L, RESIDENT))
        .thenReturn(
            new Detail(
                new Plan(4, 1, 1, "李沐阳", Business.MEAL),
                List.of(v),
                List.of(),
                List.of(),
                true,
                true,
                true));

    var input =
        new MobileRecurringController.PlanInput(
            Business.MEAL,
            1L,
            TODAY,
            TODAY,
            TODAY.plusDays(14),
            List.of(DayOfWeek.MONDAY),
            LocalTime.of(11, 0),
            LocalTime.of(12, 0),
            5L,
            MealMode.DELIVERY,
            Map.of(11L, 1, 12L, 0),
            "李沐阳",
            "13900000000",
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null);

    var preview = controller.preview(4L, input, RESIDENT, session);
    assertEquals(token, preview.token());
    assertEquals(88L, preview.impact().getFirst().mealOrderId());

    var wrongTokenError =
        assertThrows(
            ResponseStatusException.class,
            () ->
                controller.revise(
                    4L,
                    new MobileRecurringController.ReviseInput(UUID.randomUUID()),
                    session,
                    RESIDENT));
    assertEquals(HttpStatus.CONFLICT, wrongTokenError.getStatusCode());

    var revised =
        controller.revise(4L, new MobileRecurringController.ReviseInput(token), session, RESIDENT);
    assertEquals(4L, revised.plan().id());
    verify(plans).revise(draft, RESIDENT);
    assertNull(session.getAttribute(MobileRecurringController.DRAFT));
  }

  @Test
  void generateAndChangeDelegateToRecurringPlans() {
    Plan plan = new Plan(3, 1, 1, "李沐阳", Business.MEAL);
    Version v =
        new Version(
            1,
            TODAY,
            TODAY,
            TODAY.plusDays(10),
            PlanTypes.bit(DayOfWeek.THURSDAY),
            LocalTime.of(11, 0),
            LocalTime.of(12, 0),
            "{}");
    when(plans.detail(3L, RESIDENT))
        .thenReturn(new Detail(plan, List.of(v), List.of(), List.of(), true, true, true));

    controller.generate(
        3L, new MobileRecurringController.GenerateInput(TODAY.plusDays(1)), RESIDENT);
    verify(plans).generate(3L, TODAY.plusDays(1), RESIDENT);

    controller.change(
        3L,
        TODAY.plusDays(1),
        new MobileRecurringController.ChangeInput(ChangeKind.PAUSE, null, null, null, "外出"),
        RESIDENT);
    verify(plans)
        .change(
            3L,
            TODAY.plusDays(1),
            new ChangeForm(ChangeKind.PAUSE, null, null, null, "外出"),
            RESIDENT);
  }
}
