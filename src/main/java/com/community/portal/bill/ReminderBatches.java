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
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
class ReminderBatches {
  private static final String SESSION_KEY = ReminderBatches.class.getName();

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

  ReminderBatches(ManualUtilityReminders reminders, BillQueries bills) {
    this.reminders = reminders;
    this.bills = bills;
  }

  Pending preview(List<Long> ids, Registration form, Actor actor, HttpSession session) {
    actor.requireRole(Role.ADMIN);
    if (ids == null
        || ids.isEmpty()
        || ids.size() > 20
        || ids.stream().anyMatch(java.util.Objects::isNull)) throw invalid("每次请选择 1 至 20 个户号。");
    if (form == null || form.category() == null || form.informationAt() == null)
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
    return pending;
  }

  List<Result> createDrafts(UUID key, boolean confirmed, Actor actor, HttpSession session) {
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
    return List.copyOf(result);
  }

  private static ResponseStatusException invalid(String reason) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
  }
}
