package com.community.portal.web;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.SquareCommunity.WishStatus;
import java.util.List;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
class SquareCommunityController {
  private final SquareCommunity community;

  SquareCommunityController(SquareCommunity community) {
    this.community = community;
  }

  @PostMapping("/resident/square/groups/{id}")
  String membership(
      @PathVariable long id,
      @RequestParam boolean join,
      @ModelAttribute("currentActor") Actor actor) {
    community.join(id, join, actor);
    return "redirect:/resident/square/groups/" + id;
  }

  @GetMapping("/admin/square/groups")
  String manageGroups(@ModelAttribute("currentActor") Actor actor, Model model) {
    actor.requireRole(Role.ADMIN);
    model.addAttribute("groups", community.groups(false, actor));
    return "square/manage-groups";
  }

  @PostMapping("/admin/square/groups")
  String saveGroup(
      @RequestParam(required = false) Long id,
      @RequestParam String name,
      @RequestParam String description,
      @ModelAttribute("currentActor") Actor actor) {
    community.saveGroup(id, name, description, actor);
    return "redirect:/admin/square/groups";
  }

  @PostMapping("/resident/square/wishlist")
  String submitWish(
      @RequestParam String title,
      @RequestParam String description,
      @ModelAttribute("currentActor") Actor actor) {
    return "redirect:/resident/square/wishlist/" + community.submitWish(title, description, actor);
  }

  @PostMapping("/resident/square/wishlist/{id}/support")
  String support(
      @PathVariable long id,
      @RequestParam boolean support,
      @ModelAttribute("currentActor") Actor actor) {
    community.support(id, support, actor);
    return "redirect:/resident/square/wishlist/" + id;
  }

  @GetMapping("/admin/square/wishlist")
  String manageWishes(@ModelAttribute("currentActor") Actor actor, Model model) {
    actor.requireRole(Role.ADMIN);
    model.addAttribute("wishes", community.wishes(actor));
    return "square/manage-wishes";
  }

  @GetMapping("/admin/square/wishlist/{id}")
  String manageWish(
      @PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    actor.requireRole(Role.ADMIN);
    model.addAttribute("admin", true);
    model.addAttribute("wish", community.wish(id, actor));
    model.addAttribute("events", community.wishHistory(id, actor));
    model.addAttribute(
        "wishStates", List.of(WishStatus.REVIEWING, WishStatus.DONE, WishStatus.DECLINED));
    return "square/manage-wish";
  }

  @PostMapping("/admin/square/wishlist/{id}")
  String progress(
      @PathVariable long id,
      @RequestParam int revision,
      @RequestParam WishStatus status,
      @RequestParam String note,
      @ModelAttribute("currentActor") Actor actor) {
    community.progress(id, revision, status, note, actor);
    return "redirect:/admin/square/wishlist/" + id;
  }
}
