package com.community.portal.repair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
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

class MobileStaffRepairControllerTest {
  private static final ZoneId ZONE = ZoneId.of("Asia/Singapore");
  private static final Actor PARTNER =
      new Actor(6, 6, "维修人员", 1, "桂雨社区", Role.PARTNER, "LIGHT", null, "v1");
  private static final Actor ADMIN =
      new Actor(2, 2, "管理员", 1, "桂雨社区", Role.ADMIN, "LIGHT", null, "v1");
  private static final Actor RESIDENT =
      new Actor(1, 1, "居民甲", 1, "桂雨社区", Role.RESIDENT, "LIGHT", null, "v1");

  private RepairService repairs;
  private MobileStaffRepairController controller;

  @BeforeEach
  void setUp() {
    repairs = mock(RepairService.class);
    controller = new MobileStaffRepairController(repairs, ZONE);
  }

  @Test
  void residentCannotAccessStaffRepairs() {
    assertThrows(AccessDeniedException.class, () -> controller.list(1, RESIDENT));
  }

  @Test
  void partnerAndAdminCanListRepairs() {
    when(repairs.list(any(), eq(PARTNER), isNull()))
        .thenReturn(new BusinessList.Page<>(List.of(), 0L, 0L, 0L, 1, 20, 1, null, null));
    when(repairs.list(any(), eq(ADMIN), isNull()))
        .thenReturn(new BusinessList.Page<>(List.of(), 0L, 0L, 0L, 1, 20, 1, null, null));
    assertEquals(0, controller.list(1, PARTNER).entries().size());
    assertEquals(0, controller.list(1, ADMIN).entries().size());
  }
}
