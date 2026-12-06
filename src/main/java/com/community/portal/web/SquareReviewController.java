package com.community.portal.web;

import com.community.portal.identity.Actor;
import com.community.portal.web.SquarePosts.Status;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin/square/reviews")
class SquareReviewController {
  private final SquarePosts posts;
  private final SquareActivity activity;
  private final ImageStorage images;

  SquareReviewController(SquarePosts posts, SquareActivity activity) {
    this(posts, activity, null);
  }

  @Autowired
  SquareReviewController(SquarePosts posts, SquareActivity activity, ImageStorage images) {
    this.posts = posts;
    this.activity = activity;
    this.images = images;
  }

  @GetMapping
  String queue(
      @RequestParam(defaultValue = "false") boolean archived,
      @ModelAttribute BusinessList.Request browse,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    model.addAttribute("archived", archived);
    var page = posts.reviewQueue(archived, browse, actor);
    model.addAttribute("businessPage", page);
    model.addAttribute("posts", page.entries());
    return "square/review-list";
  }

  @GetMapping("/{id}")
  String detail(
      @PathVariable long id,
      @RequestParam(required = false) Integer version,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    var post = posts.reviewPost(id, version, actor);
    model.addAttribute("post", post);
    model.addAttribute("postImages", posts.imagesFor(post.id(), post.version()));
    model.addAttribute("versions", posts.history(id, actor));
    if (post.deleted()) model.addAttribute("audit", activity.audit(id, actor));
    return "square/review";
  }

  @GetMapping("/{postId}/images/{imageId}")
  ResponseEntity<Resource> image(
      @PathVariable long postId,
      @PathVariable long imageId,
      @ModelAttribute("currentActor") Actor actor) {
    var img = posts.visibleImage(postId, imageId, actor);
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(img.mediaType()))
        .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate())
        .body(images.read(img.storageKey()));
  }

  @PostMapping("/{id}")
  String decide(
      @PathVariable long id,
      @RequestParam(required = false) Integer version,
      @RequestParam Status decision,
      @RequestParam(required = false) String reason,
      @ModelAttribute("currentActor") Actor actor,
      Model model,
      HttpServletResponse response) {
    try {
      posts.review(id, version, decision, reason, actor);
    } catch (ResponseStatusException failure) {
      if (failure.getStatusCode() != HttpStatus.BAD_REQUEST
          && failure.getStatusCode() != HttpStatus.CONFLICT) throw failure;
      response.setStatus(failure.getStatusCode().value());
      model.addAttribute("reviewError", failure.getReason());
      model.addAttribute("reviewReason", reason);
      return detail(id, null, actor, model);
    }
    return "redirect:/admin/square/reviews/" + id;
  }

  @PostMapping("/{id}/delete")
  String remove(
      @PathVariable long id,
      @RequestParam(defaultValue = "") String reason,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    actor.requireRole(com.community.portal.identity.Role.ADMIN);
    boolean removed = posts.remove(id, reason, actor);
    redirect.addFlashAttribute("removalNotice", removed ? "帖子已删除。" : "帖子已删除，无需重复操作。");
    return "redirect:/admin/square/reviews";
  }
}
