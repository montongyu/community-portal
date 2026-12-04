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

@Controller
class MutualBankController {
  private final MutualBank bank;
  private final MutualGifts gifts;

  MutualBankController(MutualBank bank, MutualGifts gifts) {
    this.bank = bank;
    this.gifts = gifts;
  }

  @GetMapping("/resident/mutual")
  String board(@ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("board", bank.board(actor));
    model.addAttribute("gifts", gifts.resident(actor));
    model.addAttribute("categories", MutualBank.Category.values());
    return "mutual/board";
  }

  @PostMapping("/resident/mutual")
  String publish(
      @RequestParam String title,
      @RequestParam String description,
      @RequestParam(required = false) MutualBank.Category category,
      @RequestParam BigDecimal hours,
      @RequestParam(required = false) String location,
      @RequestParam(required = false)
          @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate neededBefore,
      @ModelAttribute("currentActor") Actor actor) {
    bank.publish(
        new MutualBank.PublishForm(title, description, category, hours, location, neededBefore),
        actor);
    return "redirect:/resident/mutual";
  }

  @PostMapping("/resident/mutual/{id}/claim")
  String claim(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    bank.claim(id, actor);
    return "redirect:/resident/mutual";
  }

  @PostMapping("/resident/mutual/{id}/finish")
  String finish(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    bank.finish(id, actor);
    return "redirect:/resident/mutual";
  }

  @PostMapping("/resident/mutual/{id}/confirm")
  String confirm(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    bank.confirm(id, actor);
    return "redirect:/resident/mutual";
  }

  @PostMapping("/resident/mutual/{id}/cancel")
  String cancel(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    bank.cancel(id, actor);
    return "redirect:/resident/mutual";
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
