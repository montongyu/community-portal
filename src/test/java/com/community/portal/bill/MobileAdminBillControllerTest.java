package com.community.portal.bill;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.community.portal.household.FamilyPermission.UtilityKind;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.BusinessList;
import com.community.portal.web.ImageStorage;
import java.time.LocalDate;
import java.time.YearMonth;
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
  private ImageStorage photos;
  private MobileAdminBillController controller;

  @BeforeEach
  void setUp() {
    bills = mock(UtilityBills.class);
    queries = mock(BillQueries.class);
    cases = mock(IncidentCases.class);
    photos = mock(ImageStorage.class);
    controller =
        new MobileAdminBillController(
            bills, queries, cases, mock(ManualUtilityReminders.class), photos, ZONE);
  }

  @Test
  void nonAdminIsDenied() {
    assertThrows(AccessDeniedException.class, () -> controller.listBills(null, 1, RESIDENT));
    assertThrows(AccessDeniedException.class, () -> controller.billOptions(RESIDENT));
    assertThrows(AccessDeniedException.class, () -> controller.enterBill(null, RESIDENT));
    assertThrows(AccessDeniedException.class, () -> controller.correctBill(1, null, RESIDENT));
    assertThrows(AccessDeniedException.class, () -> controller.receipt(1, 2, RESIDENT));
    assertThrows(AccessDeniedException.class, () -> controller.listIncidents(null, RESIDENT));
    verifyNoInteractions(bills, queries, cases, photos);
  }

  @Test
  void adminListsBillsAndIncidents() {
    when(queries.list(any(), any(), eq(ADMIN), eq(false)))
        .thenReturn(new BusinessList.Page<>(List.of(), 0L, 0L, 0L, 1, 20, 1, null, null));
    var filter =
        new IncidentTypes.Filter(
            IncidentTypes.Source.UTILITY_MANUAL,
            LocalDate.of(2026, 11, 1),
            LocalDate.of(2026, 11, 30),
            IncidentTypes.Severity.HIGH,
            2L,
            IncidentTypes.Status.PROCESSING);
    when(cases.list(eq(filter), eq(ADMIN))).thenReturn(List.of());
    when(cases.historicalHandlers(ADMIN))
        .thenReturn(List.of(new ManualUtilityReminders.Person(2, "admin", "管理员")));
    var billFilter =
        new BillTypes.Filter(
            UtilityKind.WATER, 4L, YearMonth.of(2026, 11), BillTypes.Status.PENDING);
    assertEquals(0, controller.listBills(billFilter, 1, ADMIN).entries().size());
    verify(queries).list(eq(billFilter), any(), eq(ADMIN), eq(false));
    var incidents = controller.listIncidents(filter, ADMIN);
    verify(cases).list(filter, ADMIN);
    assertEquals(0, incidents.incidents().size());
    assertEquals(2L, incidents.filters().handlers().getFirst().id());
  }
}
