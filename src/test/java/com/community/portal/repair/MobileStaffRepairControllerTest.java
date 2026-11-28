package com.community.portal.repair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.BusinessList;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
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
  private PublicRepairTracking tracking;
  private MobileStaffRepairController controller;

  @BeforeEach
  void setUp() {
    repairs = mock(RepairService.class);
    tracking = mock(PublicRepairTracking.class);
    controller = new MobileStaffRepairController(repairs, tracking, ZONE);
  }

  @Test
  void residentCannotAccessStaffRepairs() {
    assertThrows(AccessDeniedException.class, () -> controller.list(1, null, RESIDENT));
  }

  @Test
  void partnerAndAdminCanListRepairs() {
    when(repairs.list(any(), eq(PARTNER), isNull()))
        .thenReturn(new BusinessList.Page<>(List.of(), 0L, 0L, 0L, 1, 20, 1, null, null));
    when(repairs.list(any(), eq(ADMIN), isNull()))
        .thenReturn(new BusinessList.Page<>(List.of(), 0L, 0L, 0L, 1, 20, 1, null, null));
    assertEquals(0, controller.list(1, null, PARTNER).entries().size());
    assertEquals(0, controller.list(1, null, ADMIN).entries().size());
  }

  @Test
  void adminCanInspectPublicRepairWithPhotosWhenAwaitingInspection() {
    RepairOrder order =
        spy(new RepairOrder(1L, 1L, 10L, "LIGHTING", "东门路灯", "路灯不亮", Instant.now()));
    when(order.getId()).thenReturn(1L);
    order.moveTo(RepairStatus.ACCEPTED, Instant.now());
    order.assignTo(6L, Instant.now());
    order.moveTo(RepairStatus.AWAITING_INSPECTION, Instant.now());
    var serviceDetail =
        new RepairService.Detail(
            order,
            new RepairService.Facility(10L, "LAMP-01", "东门一号灯", "东门", RepairCategory.LIGHTING),
            List.of(),
            List.of(new RepairService.Photo(99L, UUID.randomUUID(), "image/jpeg", "REPORT", 1)),
            List.of(),
            "管理员",
            null,
            List.of(),
            null,
            true,
            false,
            false,
            false,
            false,
            false,
            List.of());
    when(repairs.detail(1L, ADMIN)).thenReturn(serviceDetail);
    when(tracking.canonical(1L)).thenReturn(1L);

    var detail = controller.detail(1L, ADMIN);
    assertTrue(detail.canInspect());
    assertFalse(detail.archived());
    assertEquals("LAMP-01", detail.facilityCode());
    assertEquals(1, detail.photos().size());

    controller.decideQuote(
        1L,
        5L,
        new MobileStaffRepairController.QuoteDecisionInput(RepairFees.Decision.APPROVED),
        ADMIN);
    verify(repairs).decideQuote(1L, 5L, RepairFees.Decision.APPROVED, ADMIN);
  }
}
