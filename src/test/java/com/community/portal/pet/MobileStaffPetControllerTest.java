package com.community.portal.pet;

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

class MobileStaffPetControllerTest {
  private static final ZoneId ZONE = ZoneId.of("Asia/Singapore");
  private static final Actor CARER =
      new Actor(5, 5, "照护者", 1, "桂雨社区", Role.CARER, "LIGHT", null, "v1");
  private static final Actor RESIDENT =
      new Actor(1, 1, "居民甲", 1, "桂雨社区", Role.RESIDENT, "LIGHT", null, "v1");

  private PetCare pets;
  private PetRefusals refusals;
  private PetDossier dossier;
  private MobileStaffPetController controller;

  @BeforeEach
  void setUp() {
    pets = mock(PetCare.class);
    refusals = mock(PetRefusals.class);
    dossier = mock(PetDossier.class);
    controller = new MobileStaffPetController(pets, refusals, dossier, ZONE);
  }

  @Test
  void nonCarerCannotAccessStaffPets() {
    assertThrows(AccessDeniedException.class, () -> controller.list(1, RESIDENT));
  }

  @Test
  void carerCanListPetTasks() {
    when(pets.list(any(), eq(CARER), isNull()))
        .thenReturn(new BusinessList.Page<>(List.of(), 0L, 0L, 0L, 1, 20, 1, null, null));
    assertEquals(0, controller.list(1, CARER).entries().size());
  }
}
