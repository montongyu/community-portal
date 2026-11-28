package com.community.portal.pet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class MobileAdminPetControllerTest {
  private static final ZoneId ZONE = ZoneId.of("Asia/Singapore");
  private static final Actor ADMIN =
      new Actor(2, 2, "管理员", 1, "桂雨社区", Role.ADMIN, "LIGHT", null, "v1");
  private static final Actor RESIDENT =
      new Actor(1, 1, "居民甲", 1, "桂雨社区", Role.RESIDENT, "LIGHT", null, "v1");

  private PetDossier dossier;
  private PetRefusals refusals;
  private MobileAdminPetController controller;

  @BeforeEach
  void setUp() {
    dossier = mock(PetDossier.class);
    refusals = mock(PetRefusals.class);
    controller = new MobileAdminPetController(dossier, refusals, ZONE);
  }

  @Test
  void nonAdminIsDenied() {
    assertThrows(AccessDeniedException.class, () -> controller.qualifications(RESIDENT));
    assertThrows(AccessDeniedException.class, () -> controller.refusals(RESIDENT));
  }

  @Test
  void adminListsQualificationsAndRefusals() {
    when(dossier.managed(ADMIN)).thenReturn(List.of());
    when(dossier.managedResidentVerifications(ADMIN)).thenReturn(List.of());
    when(refusals.managed(ADMIN)).thenReturn(List.of());
    var list = controller.qualifications(ADMIN);
    assertEquals(0, list.entries().size());
    assertEquals(0, list.residentRequests().size());
    assertEquals(0, controller.refusals(ADMIN).entries().size());

    controller.reviewResidentVerification(
        7L,
        new MobileAdminPetController.QualificationDecisionInput(
            PetTypes.QualificationDecision.APPROVED, "核对家庭档案通过"),
        ADMIN);
    org.mockito.Mockito.verify(dossier)
        .reviewResidentVerification(7L, PetTypes.QualificationDecision.APPROVED, "核对家庭档案通过", ADMIN);
  }
}
