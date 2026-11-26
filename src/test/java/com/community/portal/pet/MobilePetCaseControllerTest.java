package com.community.portal.pet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class MobilePetCaseControllerTest {
  private static final ZoneId ZONE = ZoneId.of("Asia/Singapore");
  private static final Actor RESIDENT =
      new Actor(1, 1, "居民甲", 1, "桂雨社区", Role.RESIDENT, "LIGHT", null, "v1");
  private static final Actor CARER =
      new Actor(5, 5, "照护者", 1, "桂雨社区", Role.CARER, "LIGHT", null, "v1");
  private static final Actor ADMIN =
      new Actor(2, 2, "管理员", 1, "桂雨社区", Role.ADMIN, "LIGHT", null, "v1");

  private PetCare pets;
  private PetReplacements replacements;
  private PetCaseRecords records;
  private MobilePetCaseController controller;

  @BeforeEach
  void setUp() {
    pets = mock(PetCare.class);
    replacements = mock(PetReplacements.class);
    records = mock(PetCaseRecords.class);
    controller = new MobilePetCaseController(pets, replacements, records, ZONE);
  }

  @Test
  void roleGuardsEnforced() {
    assertThrows(AccessDeniedException.class, () -> controller.replacements(1L, ADMIN));
    assertThrows(AccessDeniedException.class, () -> controller.records(1L, ADMIN));
    assertThrows(
        AccessDeniedException.class,
        () -> controller.review(1L, new MobilePetCaseController.ReviewInput(5, "很好"), CARER));
    assertThrows(AccessDeniedException.class, () -> controller.adminRecords(1L, RESIDENT));
  }

  @Test
  void residentAndAdminDelegateCleanly() {
    var emptyPage = new PetCaseRecords.Page(2L, List.of(), List.of(), true, true, null, false);
    when(records.page(2L, RESIDENT)).thenReturn(emptyPage);
    when(records.admin(9L, ADMIN)).thenReturn(emptyPage);

    var board = controller.review(2L, new MobilePetCaseController.ReviewInput(5, "准时负责"), RESIDENT);
    assertEquals(2L, board.taskId());
    verify(records).evaluate(2L, 5, "准时负责", RESIDENT);

    var adminBoard =
        controller.reconsiderAppeal(9L, 3L, new MobilePetCaseController.NoteInput("已复核"), ADMIN);
    assertEquals(2L, adminBoard.taskId());
    verify(records).reconsider(9L, 3L, "已复核", ADMIN);
  }
}
