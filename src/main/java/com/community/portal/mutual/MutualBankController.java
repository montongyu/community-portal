package com.community.portal.mutual;

import com.community.portal.identity.Actor;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
class MutualBankController {
  private final MutualBank bank;
  private final MutualGifts gifts;

  MutualBankController(MutualBank bank, MutualGifts gifts) {
    this.bank = bank;
    this.gifts = gifts;
  }

  @GetMapping("/resident/mutual")
  String board(
      @RequestParam(defaultValue = "publish") String tab,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    String mutualTab =
        switch (tab) {
          case "open", "claimed", "gifts" -> tab;
          case "tasks" -> "open";
          default -> "publish";
        };
    model.addAttribute("mutualTab", mutualTab);
    model.addAttribute("board", bank.board(actor));
    model.addAttribute("gifts", gifts.resident(actor));
    model.addAttribute("contactDefaults", bank.defaultContact(actor));
    model.addAttribute("categories", MutualBank.Category.values());
    return "mutual/board";
  }

  @PostMapping("/resident/mutual")
  String publish(
      @RequestParam String title,
      @RequestParam String description,
      @RequestParam(required = false) MutualBank.Category category,
      @RequestParam BigDecimal hours,
      @RequestParam String contactName,
      @RequestParam String contactPhone,
      @RequestParam(required = false) String location,
      @RequestParam(required = false)
          @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate neededBefore,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    bank.publish(
        new MutualBank.PublishForm(
            title, description, category, hours, location, neededBefore, contactName, contactPhone),
        actor);
    redirect.addFlashAttribute("operationSaved", "已发布互助需求。");
    return "redirect:/resident/mutual?tab=publish";
  }

  @PostMapping("/resident/mutual/{id}/claim")
  String claim(
      @PathVariable long id,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    bank.claim(id, actor);
    redirect.addFlashAttribute("operationSaved", "已认领互助，请在完成后点击标记。");
    return "redirect:/resident/mutual?tab=claimed";
  }

  @PostMapping("/resident/mutual/{id}/unclaim")
  String unclaim(
      @PathVariable long id,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    bank.unclaim(id, actor);
    redirect.addFlashAttribute("operationSaved", "已取消认领，该互助已重新开放给邻里。");
    return "redirect:/resident/mutual?tab=open";
  }

  @PostMapping("/resident/mutual/{id}/finish")
  String finish(
      @PathVariable long id,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    bank.finish(id, actor);
    redirect.addFlashAttribute("operationSaved", "已标记帮完，等待发布人确认。");
    return "redirect:/resident/mutual?tab=claimed";
  }

  @PostMapping("/resident/mutual/{id}/confirm")
  String confirm(
      @PathVariable long id,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    bank.confirm(id, actor);
    redirect.addFlashAttribute("operationSaved", "已确认互助完成，时长已记入对方账户。");
    return "redirect:/resident/mutual?tab=publish";
  }

  @PostMapping("/resident/mutual/{id}/cancel")
  String cancel(
      @PathVariable long id,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    bank.cancel(id, actor);
    redirect.addFlashAttribute("operationSaved", "已撤销发布的互助需求。");
    return "redirect:/resident/mutual?tab=publish";
  }

  @PostMapping("/resident/mutual/redeem")
  String redeem(
      @RequestParam String reward,
      @RequestParam BigDecimal hours,
      @ModelAttribute("currentActor") Actor actor) {
    bank.redeem(new MutualBank.RedeemForm(reward, hours), actor);
    return "redirect:/resident/mutual";
  }

  @GetMapping("/admin/mutual")
  String admin(
      @RequestParam(required = false) String period,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    model.addAttribute("redemptions", bank.pending(actor));
    model.addAttribute("gifts", gifts.admin(actor, period));
    return "mutual/admin";
  }

  @PostMapping("/admin/mutual/gifts")
  String issue(
      @RequestParam(required = false) String period,
      @RequestParam(defaultValue = "3") int topN,
      @RequestParam String prize,
      @ModelAttribute("currentActor") Actor actor) {
    gifts.issue(period, topN, prize, actor);
    return "redirect:/admin/mutual?period=" + (period == null || period.isBlank() ? gifts.currentPeriod() : period);
  }

  @PostMapping("/admin/mutual/gifts/{id}/claim")
  String claimGift(
      @PathVariable long id,
      @RequestParam(required = false) String period,
      @ModelAttribute("currentActor") Actor actor) {
    gifts.toggleClaimed(id, actor);
    return "redirect:/admin/mutual?period=" + (period == null || period.isBlank() ? gifts.currentPeriod() : period);
  }

  @PostMapping("/admin/mutual/{id}/decide")
  String decide(
      @PathVariable long id,
      @RequestParam boolean approve,
      @RequestParam(required = false) String note,
      @ModelAttribute("currentActor") Actor actor) {
    bank.decide(id, approve, note, actor);
    return "redirect:/admin/mutual";
  }
}
