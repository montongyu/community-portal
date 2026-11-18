package com.community.portal.bill;

import com.community.portal.bill.ManualUtilityReminders.Category;
import com.community.portal.bill.ManualUtilityReminders.CheckForm;
import com.community.portal.bill.ManualUtilityReminders.Registration;
import com.community.portal.bill.ManualUtilityReminders.Status;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin/utility-reminders")
class ManualReminderController {
  private final ManualUtilityReminders reminders;
  private final IncidentCases incidents;
  private final BillQueries bills;
  private final ZoneId zone;

  ManualReminderController(
      ManualUtilityReminders reminders, IncidentCases incidents, BillQueries bills, ZoneId zone) {
    this.reminders = reminders;
    this.incidents = incidents;
    this.bills = bills;
    this.zone = zone;
  }

  @GetMapping
  String list(
      @RequestParam(required = false) Long accountId,
      @RequestParam(required = false) Category category,
      @RequestParam(required = false) Status status,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    model.addAttribute("reminders", reminders.list(accountId, category, status, actor));
    model.addAttribute("accounts", bills.accounts(actor));
    model.addAttribute("categories", Category.values());
    model.addAttribute("statuses", Status.values());
    model.addAttribute("accountId", accountId);
    model.addAttribute("category", category);
    model.addAttribute("status", status);
    return "manual-reminder/list";
  }

  @GetMapping("/new")
  String registration(@ModelAttribute("currentActor") Actor actor, Model model) {
    actor.requireRole(Role.ADMIN);
    model.addAttribute("accounts", bills.accounts(actor));
    model.addAttribute("categories", Category.values());
    model.addAttribute("now", LocalDateTime.now(zone).truncatedTo(ChronoUnit.MINUTES));
    return "manual-reminder/new";
  }

  @PostMapping
  String register(Registration form, @ModelAttribute("currentActor") Actor actor) {
    return redirect(reminders.register(form, actor));
  }

  @GetMapping("/{id}")
  String detail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("detail", reminders.detail(id, actor));
    model.addAttribute("incidentId", incidents.linked(id, actor));
    model.addAttribute("handlers", reminders.handlers(actor));
    model.addAttribute("statuses", Status.values());
    return "manual-reminder/detail";
  }

  @PostMapping("/{id}/send")
  String send(
      @PathVariable long id,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    var result = reminders.send(id, actor);
    redirect.addFlashAttribute(
        "notice",
        result.eligible() == 0
            ? "当前没有符合条件的接收人。"
            : "符合条件的接收人 %d 位，本次新增 %d 条消息。".formatted(result.eligible(), result.delivered()));
    return redirect(id);
  }

  @PostMapping("/{id}/checks")
  String check(
      @PathVariable long id,
      CheckForm form,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    reminders.check(id, form, actor);
    redirect.addFlashAttribute("notice", "已保存核查记录。");
    return redirect(id);
  }

  private static String redirect(long id) {
    return "redirect:/admin/utility-reminders/" + id;
  }
}
