package com.community.portal.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class MobileSquareControllerTest {
  private static final ZoneId ZONE = ZoneId.of("Asia/Singapore");
  private static final Actor RESIDENT =
      new Actor(1, 1, "居民甲", 1, "桂雨社区", Role.RESIDENT, "LIGHT", null, "v1");
  private static final Actor ADMIN =
      new Actor(2, 2, "管理员", 1, "桂雨社区", Role.ADMIN, "LIGHT", null, "v1");

  private SquarePosts posts;
  private SquareActivity activity;
  private SquareEvents events;
  private SquareCommunity community;
  private MobileSquareController controller;

  @BeforeEach
  void setUp() {
    posts = mock(SquarePosts.class);
    activity = mock(SquareActivity.class);
    events = mock(SquareEvents.class);
    community = mock(SquareCommunity.class);
    controller = new MobileSquareController(posts, activity, events, community, ZONE);
  }

  @Test
  void nonResidentCannotAccessMobileSquare() {
    assertThrows(
        AccessDeniedException.class, () -> controller.posts("latest", "", "", false, ADMIN));
    assertThrows(AccessDeniedException.class, () -> controller.events(false, ADMIN));
    assertThrows(AccessDeniedException.class, () -> controller.wishes(ADMIN));
  }

  @Test
  void postsEventsAndWishesDelegateAndFormatCleanly() {
    var now = OffsetDateTime.parse("2026-11-26T12:00+08:00");
    String uploaded = "upload-01234567-89ab-cdef-0123-456789abcdef";
    when(activity.snapshot(RESIDENT))
        .thenReturn(
            new SquareActivity.Snapshot(
                List.of(
                    new SquareActivity.Comment(
                        20, 10, 3, null, 0, "居民乙", uploaded, "我也参加", now, 0, false, null)),
                List.of()));
    var post =
        new SquarePosts.Post(
            10,
            1,
            1,
            1,
            1,
            null,
            "周末互助",
            "一起整理楼道绿植",
            "邻里互助",
            "绿植",
            SquarePosts.Status.APPROVED,
            now,
            "居民甲",
            "mountain",
            null,
            null,
            null,
            null,
            null,
            null);
    when(posts.published(RESIDENT)).thenReturn(List.of(post));
    when(posts.residentPost(10, false, RESIDENT)).thenReturn(post);
    var list = controller.posts("latest", "邻里互助", "", false, RESIDENT);
    assertEquals(1, list.posts().size());
    assertEquals("周末互助", list.posts().getFirst().title());
    assertEquals(1, list.posts().getFirst().authorId());
    assertEquals("mountain", list.posts().getFirst().authorAvatarId());
    var detail = controller.postDetail(10, false, RESIDENT);
    assertEquals("mountain", detail.post().authorAvatarId());
    assertEquals(3, detail.replies().getFirst().authorId());
    assertEquals(uploaded, detail.replies().getFirst().authorAvatarId());

    when(events.now()).thenReturn(now);
    when(events.residentList(false, RESIDENT))
        .thenReturn(
            List.of(
                new SquareEvents.Event(
                    5,
                    "社区读书会",
                    "共享好书",
                    "活动室",
                    now.plusDays(2),
                    now.plusDays(2).plusHours(2),
                    20,
                    null,
                    3,
                    false)));
    var evs = controller.events(false, RESIDENT);
    assertEquals(1, evs.events().size());
    assertEquals("报名中", evs.events().getFirst().status());

    when(community.submitWish("增设长椅", "花园边增加座椅", RESIDENT)).thenReturn(9L);
    var saved =
        controller.createWish(new MobileSquareController.WishInput("增设长椅", "花园边增加座椅"), RESIDENT);
    assertEquals(9L, saved.id());
    verify(community).submitWish("增设长椅", "花园边增加座椅", RESIDENT);
  }
}
