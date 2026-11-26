package com.community.portal.repair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.BusinessList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class MobileAdminPartnerControllerTest {
  private static final Actor ADMIN =
      new Actor(2, 2, "管理员", 1, "桂雨社区", Role.ADMIN, "LIGHT", null, "v1");
  private static final Actor RESIDENT =
      new Actor(1, 1, "居民甲", 1, "桂雨社区", Role.RESIDENT, "LIGHT", null, "v1");

  private PartnerDirectory directory;
  private MobileAdminPartnerController controller;

  @BeforeEach
  void setUp() {
    directory = mock(PartnerDirectory.class);
    controller = new MobileAdminPartnerController(directory);
  }

  @Test
  void nonAdminIsDenied() {
    assertThrows(AccessDeniedException.class, () -> controller.list(1, RESIDENT));
  }

  @Test
  void adminListsPartners() {
    when(directory.list(any(), eq(ADMIN)))
        .thenReturn(new BusinessList.Page<>(List.of(), 0L, 0L, 0L, 1, 20, 1, null, null));
    assertEquals(0, controller.list(1, ADMIN).entries().size());
  }
}
