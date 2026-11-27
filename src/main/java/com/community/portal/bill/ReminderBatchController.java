package com.community.portal.bill;

import com.community.portal.bill.ManualUtilityReminders.Category;
import com.community.portal.bill.ManualUtilityReminders.Registration;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import jakarta.servlet.http.HttpSession;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
class ReminderBatchController {
  private final ReminderBatches batches;
  private final BillQueries bills;
  private final ZoneId zone;

  ReminderBatchController(ReminderBatches batches, BillQueries bills, ZoneId zone) {
    this.batches = batches;
    this.bills = bills;
    this.zone = zone;
  }

  @GetMapping("/admin/utility-reminders/batch")
  String select(@ModelAttribute("currentActor") Actor actor, Model model) {
    actor.requireRole(Role.ADMIN);
    model.addAttribute("accounts", bills.accounts(actor));
    model.addAttribute("categories", Category.values());
    model.addAttribute("now", LocalDateTime.now(zone).truncatedTo(ChronoUnit.MINUTES));
    model.addAttribute("batchMode", true);
    return "manual-reminder/new";
  }

  @PostMapping("/admin/utility-reminders/batch/preview")
  String preview(
      @RequestParam List<Long> ids,
      Registration form,
      @ModelAttribute("currentActor") Actor actor,
      HttpSession session,
      Model model) {
    model.addAttribute("batch", batches.preview(ids, form, actor, session));
    return "manual-reminder/batch";
  }

  @PostMapping("/admin/utility-reminders/batch")
  String apply(
      @RequestParam UUID key,
      @RequestParam(defaultValue = "false") boolean confirmed,
      @ModelAttribute("currentActor") Actor actor,
      HttpSession session,
      Model model) {
    model.addAttribute("results", batches.createDrafts(key, confirmed, actor, session));
    model.addAttribute("title", "批量提醒草稿结果");
    model.addAttribute("back", "/admin/utility-reminders");
    return "shared/batch-result";
  }
}
