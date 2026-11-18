package com.community.portal.web;

import com.community.portal.identity.Actor;
import com.community.portal.web.SquarePosts.Status;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
@RequestMapping("/admin/square/reviews")
class SquareReviewController {
  private final SquarePosts posts;

  SquareReviewController(SquarePosts posts) {
    this.posts = posts;
  }

  @GetMapping
  String queue(@ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("posts", posts.reviewQueue(actor));
    return "square/review-list";
  }

  @GetMapping("/{id}")
  String detail(
      @PathVariable long id,
      @RequestParam(required = false) Integer version,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    model.addAttribute("post", posts.reviewPost(id, version, actor));
    model.addAttribute("versions", posts.history(id, actor));
    return "square/review";
  }

  @PostMapping("/{id}")
  String decide(
      @PathVariable long id,
      @RequestParam(required = false) Integer version,
      @RequestParam Status decision,
      @RequestParam(required = false) String reason,
      @ModelAttribute("currentActor") Actor actor) {
    posts.review(id, version, decision, reason, actor);
    return "redirect:/admin/square/reviews/" + id;
  }
}
