package com.community.portal.recurring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class MobileStaffRecurringControllerTest {
  private static final Actor KITCHEN =
      new Actor(3, 3, "餐厅", 1, "桂雨社区", Role.RESTAURANT, "LIGHT", null, "v1");
  private static final Actor CARER =
      new Actor(5, 5, "照护者", 1, "桂雨社区", Role.CARER, "LIGHT", null, "v1");
  private static final Actor RESIDENT =
      new Actor(1, 1, "居民甲", 1, "桂雨社区", Role.RESIDENT, "LIGHT", null, "v1");

  private RecurringPlans plans;
  private PlanRepository repository;
  private MobileStaffRecurringController controller;

  @BeforeEach
  void setUp() {
    plans = mock(RecurringPlans.class);
    repository = mock(PlanRepository.class);
    controller = new MobileStaffRecurringController(plans, repository);
  }

  @Test
  void residentCannotAccessPlanChanges() {
    assertThrows(AccessDeniedException.class, () -> controller.list(RESIDENT));
    assertThrows(
        AccessDeniedException.class,
        () ->
            controller.decide(1L, new MobileStaffRecurringController.DecideInput(true), RESIDENT));
  }

  @Test
  void restaurantAndCarerCanListAndDecide() {
    when(repository.staffChanges(KITCHEN)).thenReturn(List.of());
    when(repository.staffChanges(CARER)).thenReturn(List.of());
    assertEquals(0, controller.list(KITCHEN).requests().size());
    controller.decide(9L, new MobileStaffRecurringController.DecideInput(true), CARER);
    verify(plans).decide(9L, true, CARER);
  }
}
