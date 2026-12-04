package com.community.portal.pet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.BusinessList;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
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
  private PetRescheduling rescheduling;
  private PetReplacements replacements;
  private MobileStaffPetController controller;

  @BeforeEach
  void setUp() {
    pets = mock(PetCare.class);
    refusals = mock(PetRefusals.class);
    dossier = mock(PetDossier.class);
    rescheduling = mock(PetRescheduling.class);
    replacements = mock(PetReplacements.class);
    controller =
        new MobileStaffPetController(pets, refusals, dossier, rescheduling, replacements, ZONE);
  }

  @Test
  void nonCarerCannotAccessStaffPets() {
    assertThrows(AccessDeniedException.class, () -> controller.list(1, null, null, RESIDENT));
  }

  @Test
  void carerCanListPetTasksAndSeeOtherSelectedStatus() {
    var summary =
        new PetCare.Summary(
            12L,
            "桂雨社区",
            PetTypes.Kind.CAT,
            OffsetDateTime.parse("2026-12-01T09:00:00+08:00"),
            OffsetDateTime.parse("2026-12-01T11:00:00+08:00"),
            45,
            new BigDecimal("60.00"),
            PetTypes.FeeBasis.VISIT,
            PetTypes.State.CONFIRMED,
            "添粮、换水");
    when(pets.list(any(), eq(CARER), isNull()))
        .thenReturn(new BusinessList.Page<>(List.of(summary), 0L, 0L, 1L, 1, 20, 1, null, null));
    when(pets.carerStatuses(List.of(12L), CARER))
        .thenReturn(Map.of(12L, new PetCare.CarerTaskStatus(true, false, true)));

    var page = controller.list(1, null, null, CARER);
    assertEquals(1, page.entries().size());
    assertEquals("雇主已同意他人申请", page.entries().getFirst().status());
    assertTrue(page.entries().getFirst().otherSelected());
    assertFalse(page.entries().getFirst().selected());
  }

  @Test
  void unselectedCarerDetailShowsOtherSelectedProgressAndLocksActions() {
    var summary =
        new PetCare.Summary(
            15L,
            "桂雨社区",
            PetTypes.Kind.DOG,
            OffsetDateTime.parse("2026-12-02T09:00:00+08:00"),
            OffsetDateTime.parse("2026-12-02T11:00:00+08:00"),
            30,
            new BigDecimal("50.00"),
            PetTypes.FeeBasis.VISIT,
            PetTypes.State.CONFIRMED,
            "添粮");
    var app =
        new PetCare.Application(
            201L,
            5L,
            "照护者",
            OffsetDateTime.parse("2026-12-02T09:30:00+08:00"),
            OffsetDateTime.parse("2026-12-02T10:00:00+08:00"),
            "我可按时到访",
            "养犬5年",
            null,
            null,
            null,
            null,
            false,
            false,
            false,
            null,
            OffsetDateTime.parse("2026-11-28T18:00:00+08:00"));
    var detail =
        new PetCare.Detail(
            summary,
            null,
            null,
            List.of(new PetCare.Entry(app, List.of(), null)),
            false,
            false,
            false,
            null,
            false,
            false,
            null,
            null,
            List.of(),
            List.of(),
            List.of(),
            null,
            false,
            false,
            false,
            new PetCare.KeyProgress(false, false, false, false),
            new PetDossier.Qualification(
                5L, "照护者", "carer1", PetTypes.Kind.DOG, "养犬5年", "APPROVED", null),
            null,
            null);
    when(pets.detail(15L, CARER)).thenReturn(detail);
    when(pets.progressFacts(15L, CARER))
        .thenReturn(
            new PetCare.ProgressFacts(PetTypes.State.CONFIRMED, true, false, OffsetDateTime.now()));
    when(rescheduling.panel(detail, CARER))
        .thenReturn(new PetRescheduling.Panel(List.of(), false, false, false, false));

    var view = controller.detail(15L, CARER);
    assertTrue(view.otherCarerSelected());
    assertFalse(view.selectedCarer());
    assertFalse(view.canApply());
    assertFalse(view.canArrive());
    assertEquals("雇主已同意他人申请", view.progressState());
    assertEquals("雇主已同意他人申请", view.task().status());
    assertEquals("雇主已同意他人申请", view.applications().getFirst().statusLabel());
    assertFalse(view.applications().getFirst().canMessage());
  }

  @Test
  void carerQualificationsCoverAllKindsAndSubmitDelegates() {
    when(dossier.qualification(5L, 1L, PetTypes.Kind.CAT))
        .thenReturn(
            new PetDossier.Qualification(
                5L, "照护者", "carer1", PetTypes.Kind.CAT, "3年经验", "APPROVED", null));
    var board = controller.qualifications(CARER);
    assertEquals(3, board.items().size());
    assertEquals("APPROVED", board.items().getFirst().status());
    assertFalse(board.items().getFirst().canSubmit());
    assertEquals("NONE", board.items().get(1).status());
    assertTrue(board.items().get(1).canSubmit());

    controller.submitQualification(
        new MobileStaffPetController.QualificationInput(PetTypes.Kind.DOG, "有照顾柯基经验"), CARER);
    verify(dossier).apply(PetTypes.Kind.DOG, "有照顾柯基经验", CARER);
  }
}
