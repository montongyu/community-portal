package com.community.portal.web;

import com.community.portal.identity.Actor;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
class SquareActivityController {
  record ReplySaved(long id) {}

  private final SquareActivity activity;

  SquareActivityController(SquareActivity activity) {
    this.activity = activity;
  }

  @PostMapping("/resident/square/posts/{id}/replies")
  String reply(
      @PathVariable long id,
      @RequestParam(required = false) Long parentId,
      @RequestParam String body,
      @RequestParam UUID submissionKey,
      @ModelAttribute("currentActor") Actor actor,
      HttpServletRequest request,
      RedirectAttributes redirect) {
    preserveFilters(request, redirect);
    try {
      return topic(id) + "#reply-" + activity.reply(id, parentId, body, submissionKey, actor);
    } catch (ResponseStatusException failure) {
      if (failure.getStatusCode() != HttpStatus.BAD_REQUEST) throw failure;
      redirect.addFlashAttribute("replyError", failure.getReason());
      redirect.addFlashAttribute("replyBody", body);
      redirect.addFlashAttribute("replyParent", parentId);
      redirect.addFlashAttribute("retryReplyKey", submissionKey);
      return topic(id) + (parentId == null ? "#replies" : "#reply-" + parentId);
    }
  }

  @ResponseBody
  @PostMapping(value = "/resident/square/posts/{id}/replies", headers = "Accept=application/json")
  ReplySaved replyInline(
      @PathVariable long id,
      @RequestParam(required = false) Long parentId,
      @RequestParam String body,
      @RequestParam UUID submissionKey,
      @ModelAttribute("currentActor") Actor actor) {
    return new ReplySaved(activity.reply(id, parentId, body, submissionKey, actor));
  }

  @PostMapping("/resident/square/posts/{id}/vote")
  String vote(
      @PathVariable long id,
      @RequestParam boolean support,
      @RequestParam(defaultValue = "false") boolean fromFeed,
      @ModelAttribute("currentActor") Actor actor,
      HttpServletRequest request,
      RedirectAttributes redirect) {
    activity.vote(id, support, actor);
    preserveFilters(request, redirect);
    return fromFeed ? "redirect:/resident/square" : topic(id);
  }

  @ResponseBody
  @PostMapping(value = "/resident/square/posts/{id}/vote", headers = "Accept=application/json")
  SquareActivity.Engagement likeInline(
      @PathVariable long id,
      @RequestParam boolean support,
      @ModelAttribute("currentActor") Actor actor) {
    return activity.vote(id, support, actor);
  }

  @PostMapping("/resident/square/posts/{id}/replies/{replyId}/vote")
  String replyVote(
      @PathVariable long id,
      @PathVariable long replyId,
      @RequestParam boolean support,
      @ModelAttribute("currentActor") Actor actor,
      HttpServletRequest request,
      RedirectAttributes redirect) {
    activity.replyVote(id, replyId, support, actor);
    preserveFilters(request, redirect);
    return topic(id) + "#reply-" + replyId;
  }

  @ResponseBody
  @PostMapping(
      value = "/resident/square/posts/{id}/replies/{replyId}/vote",
      headers = "Accept=application/json")
  SquareActivity.Engagement replyVoteInline(
      @PathVariable long id,
      @PathVariable long replyId,
      @RequestParam boolean support,
      @ModelAttribute("currentActor") Actor actor) {
    return activity.replyVote(id, replyId, support, actor);
  }

  @PostMapping("/resident/square/posts/{id}/replies/{replyId}/pin")
  String pin(
      @PathVariable long id,
      @PathVariable long replyId,
      @RequestParam boolean pinned,
      @ModelAttribute("currentActor") Actor actor,
      HttpServletRequest request,
      RedirectAttributes redirect) {
    activity.pin(id, replyId, pinned, actor);
    preserveFilters(request, redirect);
    return topic(id) + "#reply-" + replyId;
  }

  @PostMapping("/resident/square/posts/{id}/report")
  String report(
      @PathVariable long id,
      @RequestParam int version,
      @RequestParam(required = false) Long replyId,
      @RequestParam String evidence,
      @ModelAttribute("currentActor") Actor actor,
      HttpServletRequest request,
      RedirectAttributes flash) {
    activity.report(id, version, replyId, evidence, actor);
    preserveFilters(request, flash);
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

  static void preserveFilters(HttpServletRequest request, RedirectAttributes redirect) {
    for (String parameter : List.of("sort", "q", "category", "tag", "squareBack", "replySort")) {
      var value = request.getParameter(parameter);
      if (value != null) redirect.addAttribute(parameter, value);
    }
  }
}
