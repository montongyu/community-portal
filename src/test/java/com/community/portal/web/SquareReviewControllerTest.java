package com.community.portal.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.community.portal.identity.Actor;
import com.community.portal.web.SquarePosts.Status;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.server.ResponseStatusException;

class SquareReviewControllerTest {
  @Test
  void invalidReviewRendersReasonAndKeepsInput() {
    var posts = mock(SquarePosts.class);
    var activity = mock(SquareActivity.class);
    var actor = mock(Actor.class);
    var post = mock(SquarePosts.Post.class);
    var model = new ExtendedModelMap();
    var response = new MockHttpServletResponse();
    doThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST, "请输入驳回原因。"))
        .when(posts)
        .review(1, 1, Status.REJECTED, "  ", actor);
    when(posts.reviewPost(eq(1L), eq(null), any(Actor.class))).thenReturn(post);

    var page =
        new SquareReviewController(posts, activity)
            .decide(1, 1, Status.REJECTED, "  ", actor, model, response);

    assertEquals("square/review", page);
    assertEquals(400, response.getStatus());
    assertEquals("请输入驳回原因。", model.get("reviewError"));
    assertEquals("  ", model.get("reviewReason"));
  }
}
