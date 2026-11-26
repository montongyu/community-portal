package com.community.portal.meal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.BusinessList;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class MobileStaffMealControllerTest {
  private static final ZoneId ZONE = ZoneId.of("Asia/Singapore");
  private static final Actor KITCHEN =
      new Actor(3, 3, "餐厅", 1, "桂雨社区", Role.RESTAURANT, "LIGHT", null, "v1");
  private static final Actor COURIER =
      new Actor(4, 4, "配送员", 1, "桂雨社区", Role.COURIER, "LIGHT", null, "v1");
  private static final Actor RESIDENT =
      new Actor(1, 1, "居民甲", 1, "桂雨社区", Role.RESIDENT, "LIGHT", null, "v1");

  private MealOrders orders;
  private MealAccess access;
  private MealCatalog catalog;
  private MealMenuOperations operations;
  private MobileStaffMealController controller;

  @BeforeEach
  void setUp() {
    orders = mock(MealOrders.class);
    access = mock(MealAccess.class);
    catalog = mock(MealCatalog.class);
    operations = mock(MealMenuOperations.class);
    controller = new MobileStaffMealController(orders, access, catalog, operations, ZONE);
  }

  @Test
  void residentCannotAccessStaffMeals() {
    assertThrows(AccessDeniedException.class, () -> controller.list(1, RESIDENT));
    assertThrows(AccessDeniedException.class, () -> controller.menu(null, COURIER));
  }

  @Test
  void restaurantAndCourierCanListOrders() {
    when(orders.list(any(), eq(KITCHEN)))
        .thenReturn(new BusinessList.Page<>(List.of(), 0L, 0L, 0L, 1, 20, 1, null, null));
    when(orders.list(any(), eq(COURIER)))
        .thenReturn(new BusinessList.Page<>(List.of(), 0L, 0L, 0L, 1, 20, 1, null, null));
    assertEquals(0, controller.list(1, KITCHEN).entries().size());
    assertEquals(0, controller.list(1, COURIER).entries().size());
  }
}
