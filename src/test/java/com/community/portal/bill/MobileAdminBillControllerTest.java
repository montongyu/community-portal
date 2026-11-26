package com.community.portal.bill;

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

class MobileAdminBillControllerTest {
  private static final ZoneId ZONE = ZoneId.of("Asia/Singapore");
  private static final Actor ADMIN =
      new Actor(2, 2, "管理员", 1, "桂雨社区", Role.ADMIN, "LIGHT", null, "v1");
  private static final Actor RESIDENT =
      new Actor(1, 1, "居民甲", 1, "桂雨社区", Role.RESIDENT, "LIGHT", null, "v1");

  private UtilityBills bills;
  private BillQueries queries;
  private IncidentCases cases;
  private MobileAdminBillController controller;

  @BeforeEach
  void setUp() {
    bills = mock(UtilityBills.class);
    queries = mock(BillQueries.class);
    cases = mock(IncidentCases.class);
    controller = new MobileAdminBillController(bills, queries, cases, ZONE);
  }

  @Test
  void nonAdminIsDenied() {
    assertThrows(AccessDeniedException.class, () -> controller.listBills(1, RESIDENT));
    assertThrows(AccessDeniedException.class, () -> controller.listIncidents(RESIDENT));
  }

  @Test
  void adminListsBillsAndIncidents() {
    when(queries.list(any(), any(), eq(ADMIN), eq(false)))
        .thenReturn(new BusinessList.Page<>(List.of(), 0L, 0L, 0L, 1, 20, 1, null, null));
    when(cases.list(any(), eq(ADMIN))).thenReturn(List.of());
    assertEquals(0, controller.listBills(1, ADMIN).entries().size());
    assertEquals(0, controller.listIncidents(ADMIN).incidents().size());
  }
}
