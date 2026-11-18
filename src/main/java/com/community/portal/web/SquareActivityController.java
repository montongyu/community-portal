package com.community.portal.web;

import com.community.portal.identity.Actor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
class SquareActivityController {
  private final SquareActivity activity;

  SquareActivityController(SquareActivity activity) {
    this.activity = activity;
  }

  @PostMapping("/resident/square/posts/{id}/replies")
  String reply(
      @PathVariable long id,
      @RequestParam(required = false) Long parentId,
      @RequestParam String body,
      @ModelAttribute("currentActor") Actor actor) {
    return topic(id) + "#reply-" + activity.reply(id, parentId, body, actor);
  }

  @PostMapping("/resident/square/posts/{id}/vote")
  String vote(
      @PathVariable long id,
      @RequestParam boolean support,
      @ModelAttribute("currentActor") Actor actor) {
    activity.vote(id, support, actor);
    return topic(id);
  }

  @PostMapping("/resident/square/posts/{id}/best")
  String best(
      @PathVariable long id,
      @RequestParam(required = false) Long replyId,
      @ModelAttribute("currentActor") Actor actor) {
    activity.best(id, replyId, actor);
    return topic(id) + (replyId == null ? "#replies" : "#reply-" + replyId);
  }

  @PostMapping("/resident/square/posts/{id}/report")
  String report(
      @PathVariable long id,
      @RequestParam int version,
      @RequestParam(required = false) Long replyId,
      @RequestParam String evidence,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes flash) {
    activity.report(id, version, replyId, evidence, actor);
    flash.addFlashAttribute("reportNotice", "举报已登记，可由本社区管理员处理。");
    return topic(id);
  }

  @GetMapping("/admin/square/reports")
  String reports(@ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("reports", activity.reports(actor));
    return "square/reports";
  }

  @GetMapping("/admin/square/reports/{id}")
  String reportDetail(
      @PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("report", activity.reportDetail(id, actor));
    return "square/report";
  }

  @PostMapping("/admin/square/reports/{id}")
  String resolve(
      @PathVariable long id,
      @RequestParam String result,
      @ModelAttribute("currentActor") Actor actor) {
    activity.resolve(id, result, actor);
    return "redirect:/admin/square/reports/" + id;
  }

  private static String topic(long id) {
    return "redirect:/resident/square/topics/post-" + id;
  }
}
