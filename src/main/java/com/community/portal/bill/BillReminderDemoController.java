package com.community.portal.bill;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@ConditionalOnProperty(name = "app.demo.enabled", havingValue = "true")
class BillReminderDemoController {
  private final BillQueries bills;
  private final BillReminders reminders;
  private final ZoneId zone;

  BillReminderDemoController(BillQueries bills, BillReminders reminders, ZoneId zone) {
    this.bills = bills;
    this.reminders = reminders;
    this.zone = zone;
  }

  @PostMapping("/admin/bills/{id}/reminder-demo")
  String deliver(
      @PathVariable long id,
      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate day,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    actor.requireRole(Role.ADMIN);
    if (!bills.current(id, actor).sample()) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "演示扫描仅用于本社区的样例账单。");
    }
    if (day.getYear() < 2 || day.getYear() > 9998) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "演示日期超出可用范围。");
    }
    int added = reminders.demo(id, day);
    redirect.addFlashAttribute(
        "reminderResult", "%s（%s）演示扫描完成，新增站内消息 %d 条。".formatted(day, zone, added));
    return "redirect:/admin/bills/" + id;
  }
}
