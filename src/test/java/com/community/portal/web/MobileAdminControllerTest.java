package com.community.portal.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.community.portal.identity.Actor;
import com.community.portal.identity.RegistrationService;
import com.community.portal.identity.Role;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class MobileAdminControllerTest {
  private static final ZoneId ZONE = ZoneId.of("Asia/Singapore");
  private static final Actor ADMIN =
      new Actor(2, 2, "管理员", 1, "桂雨社区", Role.ADMIN, "LIGHT", null, "v1");
  private static final Actor RESIDENT =
      new Actor(1, 1, "居民甲", 1, "桂雨社区", Role.RESIDENT, "LIGHT", null, "v1");

  private RegistrationService registrations;
  private SquarePosts posts;
  private SquareCommunity community;
  private SquareEvents events;
  private MobileAdminController controller;

  @BeforeEach
  void setUp() {
    registrations = mock(RegistrationService.class);
    posts = mock(SquarePosts.class);
    community = mock(SquareCommunity.class);
    events = mock(SquareEvents.class);
    controller = new MobileAdminController(registrations, posts, community, events, ZONE);
  }

  @Test
  void nonAdminIsDeniedAcrossAdminEndpoints() {
    assertThrows(AccessDeniedException.class, () -> controller.registrations(1, RESIDENT));
    assertThrows(AccessDeniedException.class, () -> controller.reviewPosts(1, RESIDENT));
    assertThrows(AccessDeniedException.class, () -> controller.wishes(RESIDENT));
    assertThrows(AccessDeniedException.class, () -> controller.events(RESIDENT));
  }

  @Test
  void adminListsRegistrationsAndWishes() {
    when(registrations.applications(any(), eq(ADMIN)))
        .thenReturn(new BusinessList.Page<>(List.of(), 0L, 0L, 0L, 1, 20, 1, null, null));
    var regPage = controller.registrations(1, ADMIN);
    assertEquals(0, regPage.entries().size());
    assertEquals(1, regPage.page());

    when(community.wishes(ADMIN)).thenReturn(List.of());
    var wishes = controller.wishes(ADMIN);
    assertEquals(0, wishes.wishes().size());
    verify(community).wishes(ADMIN);
  }
}
