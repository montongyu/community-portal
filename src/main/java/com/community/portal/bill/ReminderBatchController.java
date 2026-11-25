package com.community.portal.bill;

import com.community.portal.bill.ManualUtilityReminders.Category;
import com.community.portal.bill.ManualUtilityReminders.Registration;
import com.community.portal.household.FamilyPermission.UtilityKind;
import com.community.portal.household.HouseholdService.Utility;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.FormText;
import jakarta.servlet.http.HttpSession;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

@Controller
class ReminderBatchController {
  private static final String SESSION_KEY = ReminderBatchController.class.getName();

  record Result(long id, String label, String outcome, String reason, String href) {}

  record Pending(
      UUID key,
      long actor,
      long community,
      Instant expires,
      Registration form,
      List<Utility> accounts,
      List<Result> skipped) {}

  private final ManualUtilityReminders reminders;
  private final BillQueries bills;
  private final ZoneId zone;

  ReminderBatchController(ManualUtilityReminders reminders, BillQueries bills, ZoneId zone) {
    this.reminders = reminders;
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
    actor.requireRole(Role.ADMIN);
    if (ids.isEmpty() || ids.size() > 20) throw invalid("每次请选择 1 至 20 个户号。");
    if (form.category() == null || form.informationAt() == null)
      throw invalid("请选择提醒类型并填写核实或反馈时间。");
    FormText.required(form.reason(), "原因", 120);
    FormText.required(form.source(), "资料来源", 400);
    var rows = new ArrayList<Utility>();
    var skipped = new ArrayList<Result>();
    for (long id : new LinkedHashSet<>(ids)) {
      try {
        var item = bills.batchAccount(id, actor, false);
        if (form.category() == Category.OUTAGE_CHECK && item.kind() != UtilityKind.ELECTRICITY) {
          skipped.add(new Result(id, item.accountNumber(), "跳过", "停电待核实只适用于电费户号。", null));
        } else {
          rows.add(item);
        }
      } catch (ResponseStatusException failure) {
        if (!failure.getStatusCode().is4xxClientError()) throw failure;
        skipped.add(new Result(id, "", "跳过", failure.getReason(), null));
      }
    }
    var pending =
        new Pending(
            UUID.randomUUID(),
            actor.accountId(),
            actor.communityId(),
            Instant.now().plusSeconds(900),
            form,
            List.copyOf(rows),
            List.copyOf(skipped));
    session.setAttribute(SESSION_KEY, pending);
    model.addAttribute("batch", pending);
    return "manual-reminder/batch";
  }

  @PostMapping("/admin/utility-reminders/batch")
  String apply(
      @RequestParam UUID key,
      @RequestParam(defaultValue = "false") boolean confirmed,
      @ModelAttribute("currentActor") Actor actor,
      HttpSession session,
      Model model) {
    actor.requireRole(Role.ADMIN);
    if (!(session.getAttribute(SESSION_KEY) instanceof Pending pending)
        || pending.actor() != actor.accountId()
        || pending.community() != actor.communityId()
        || !pending.key().equals(key)
        || !pending.expires().isAfter(Instant.now())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "批量确认已失效，请重新选择户号。");
    }
    if (!confirmed || pending.accounts().isEmpty()) throw invalid("请先核对并确认草稿范围。");
    var result = new ArrayList<>(pending.skipped());
    for (var row : pending.accounts()) {
      try {
        var draft = reminders.batchDraft(key, row, pending.form(), actor);
        result.add(
            new Result(
                row.id(),
                row.accountNumber(),
                draft.created() ? "成功" : "跳过",
                draft.created() ? "已生成草稿，待单独核对发送。" : "此请求已经生成草稿。",
                "/admin/utility-reminders/" + draft.id()));
      } catch (ResponseStatusException failure) {
        if (!failure.getStatusCode().is4xxClientError()) throw failure;
        boolean validation = failure.getStatusCode().value() == 400;
        result.add(
            new Result(
                row.id(),
                validation ? row.accountNumber() : "",
                validation ? "失败" : "跳过",
                failure.getReason(),
                null));
      }
    }
    model.addAttribute("title", "批量提醒草稿结果");
    model.addAttribute("back", "/admin/utility-reminders");
    model.addAttribute("results", result);
    return "shared/batch-result";
  }

  private static ResponseStatusException invalid(String reason) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
  }
}
