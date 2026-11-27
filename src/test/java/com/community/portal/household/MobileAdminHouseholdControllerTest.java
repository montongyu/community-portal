package com.community.portal.household;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.community.portal.household.FamilyPermission.UtilityKind;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class MobileAdminHouseholdControllerTest {
  private static final ZoneId ZONE = ZoneId.of("Asia/Singapore");
  private static final Actor ADMIN =
      new Actor(2, 2, "管理员", 1, "桂雨社区", Role.ADMIN, "LIGHT", null, "v1");
  private static final Actor RESIDENT =
      new Actor(1, 1, "居民甲", 1, "桂雨社区", Role.RESIDENT, "LIGHT", null, "v1");

  private HouseholdService households;
  private FamilyHandoffs handoffs;
  private UtilityLinkRequests utilityRequests;
  private MobileAdminHouseholdController controller;

  @BeforeEach
  void setUp() {
    households = mock(HouseholdService.class);
    handoffs = mock(FamilyHandoffs.class);
    utilityRequests = mock(UtilityLinkRequests.class);
    controller = new MobileAdminHouseholdController(households, handoffs, utilityRequests, ZONE);
  }

  @Test
  void nonAdminIsDenied() {
    assertThrows(AccessDeniedException.class, () -> controller.handoffs(RESIDENT));
    assertThrows(AccessDeniedException.class, () -> controller.audit(RESIDENT));
    assertThrows(AccessDeniedException.class, () -> controller.linkUtility(null, RESIDENT));
  }

  @Test
  void adminListsHandoffsAndAudit() {
    when(handoffs.list(null, ADMIN)).thenReturn(List.of());
    when(households.membershipConflicts(ADMIN)).thenReturn(List.of());
    when(households.adminList(ADMIN)).thenReturn(List.of());
    when(utilityRequests.list(ADMIN, null)).thenReturn(List.of());
    assertEquals(0, controller.handoffs(ADMIN).entries().size());
    assertEquals(0, controller.audit(ADMIN).conflicts().size());
  }

  @Test
  void manualUtilityLinkUsesExistingHouseholdRules() {
    var input =
        new MobileAdminHouseholdController.ManualUtilityLinkInput(
            12, UtilityKind.WATER, "QA-12", "服务地址");
    controller.linkUtility(input, ADMIN);
    verify(households).linkUtility(12, UtilityKind.WATER, "QA-12", "服务地址", ADMIN);
  }
}
