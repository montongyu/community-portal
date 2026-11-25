package com.community.portal.repair;

import static com.community.portal.web.WorkflowProgress.latest;
import static com.community.portal.web.WorkflowProgress.link;

import com.community.portal.identity.Role;
import com.community.portal.web.WorkflowProgress;
import com.community.portal.web.WorkflowProgress.Step;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

final class RepairProgress {
  private RepairProgress() {}

  static WorkflowProgress detail(
      RepairService.Detail detail, long primary, OffsetDateTime mergedAt, Role role) {
    var order = detail.order();
    var time = order.getUpdatedAt() == null ? null : order.getUpdatedAt().atOffset(ZoneOffset.UTC);
    for (var event : detail.history()) time = latest(time, event.occurredAt());
    if (primary != order.getId()) {
      return WorkflowProgress.ended("原工单已归档", "后续由主工单处理，可打开主工单查看进度。", latest(time, mergedAt));
    }
    boolean started =
        detail.booking() != null && detail.booking().startedRound() == order.getRoundNo();
    return stage(
        order.getStatus(),
        order.getCategory(),
        order.getRoundNo(),
        role,
        time,
        detail.quotes(),
        order.getAssigneeAccountId() != null,
        started,
        role == Role.ADMIN && !detail.partners().isEmpty(),
        detail.canConfirm(),
        detail.nextQuote() != null,
        detail.canStart(),
        detail.canSubmitResult());
  }

  static WorkflowProgress list(RepairService.Summary order, Role role) {
    if (order.mergedInto() != null)
      return WorkflowProgress.ended("原工单已归档", null, order.stageSince());
    if (order.status() == RepairStatus.ASSIGNED) {
      return new WorkflowProgress(
          order.status().label, new Step("已分派的合作人员", "查看工单确认当前履约步骤。"), null, order.stageSince());
    }
    boolean admin = role == Role.ADMIN;
    if (order.status() == RepairStatus.ACCEPTED && admin) {
      return new WorkflowProgress(
          "等待分派合作人员",
          new Step("本社区管理员", "按工单类别核对可选合作人员。", link(true, "查看派单条件", "#workflow-progress")),
          null,
          order.stageSince());
    }
    return stage(
        order.status(),
        order.category(),
        0,
        role,
        order.stageSince(),
        List.of(),
        false,
        false,
        false,
        admin && !order.category().privateService,
        false,
        false,
        false);
  }

  static WorkflowProgress publicDetail(PublicRepairTracking.Detail detail) {
    var time = detail.order().updatedAt();
    for (var event : detail.progress()) time = latest(time, event.occurredAt());
    return stage(
        detail.order().status(),
        detail.order().category(),
        detail.order().roundNo(),
        Role.RESIDENT,
        time,
        detail.quotes(),
        detail.worker() != null,
        false,
        false,
        false,
        false,
        false,
        false);
  }

  private static WorkflowProgress stage(
      RepairStatus status,
      RepairCategory category,
      int round,
      Role role,
      OffsetDateTime time,
      List<RepairFees.Quote> quotes,
      boolean assigned,
      boolean started,
      boolean canAssign,
      boolean canConfirm,
      boolean canQuote,
      boolean canStart,
      boolean canResult) {
    boolean admin = role == Role.ADMIN;
    String approver = category.privateService ? "有确认权限的居民" : "本社区管理员";
    for (var quote : quotes) time = latest(time, quote.proposedAt(), quote.decidedAt());
    return switch (status) {
      case SUBMITTED ->
          new WorkflowProgress(
              "等待社区受理",
              new Step("本社区管理员", "核对工单信息并受理。", link(admin, "前往受理", "#repair-accept")),
              admin ? null : "工单已提交，正在等待社区受理。",
              time);
      case ACCEPTED ->
          new WorkflowProgress(
              "等待分派合作人员",
              new Step("待社区管理员分配", "按工单类别安排合作人员。", link(canAssign, "前往分派", "#repair-assign")),
              admin ? (canAssign ? null : "当前没有符合该工单类别的可选合作人员。") : "社区已受理，正在安排合作人员。",
              time);
      case ASSIGNED -> {
        var pending =
            quotes.stream()
                .filter(q -> q.roundNo() == round && q.decision() == null)
                .findFirst()
                .orElse(null);
        if (pending != null) {
          yield new WorkflowProgress(
              "等待确认费用",
              new Step(
                  approver, "核对本轮报价并登记确认结果。", link(canConfirm, "前往核对报价", "#quote-" + pending.id())),
              canConfirm ? null : "报价已提交，正在等待有权人员确认费用。",
              time);
        }
        if (!assigned) {
          yield new WorkflowProgress(
              "处理人员待核对", new Step("本社区管理员", "核对本工单的派单记录。"), "当前记录缺少可核实的处理人员。", time);
        }
        String worker = role == Role.PARTNER ? "您（当前被分派人员）" : "已分派的合作人员";
        if (!RepairFees.ready(category, quotes)) {
          yield new WorkflowProgress(
              "等待合作人员提交报价",
              new Step(worker, "提交所需费用项目，退回的报价可按原流程重提。", link(canQuote, "前往填写报价", "#repair-fees")),
              canQuote ? null : "合作人员将按费用流程提交报价。",
              time);
        }
        if (category.privateService && !started) {
          yield new WorkflowProgress(
              "等待上门服务",
              new Step(worker, "按原预约开始服务并登记到达。", link(canStart, "前往登记上门", "#repair-start")),
              canStart ? null : "费用条件已满足，正在等待合作人员上门。",
              time);
        }
        yield new WorkflowProgress(
            "等待处理结果",
            new Step(worker, "按任务要求处理并提交结果。", link(canResult, "前往填写处理结果", "#repair-result")),
            canResult ? null : "工单已交给合作人员，正在等待处理结果。",
            time);
      }
      case AWAITING_INSPECTION ->
          new WorkflowProgress(
              category.privateService ? "等待居民验收" : "等待社区验收",
              new Step(approver, "核对本轮处理结果并登记验收。", link(canConfirm, "前往验收", "#repair-inspection")),
              canConfirm ? null : "合作人员已提交处理结果，正在等待验收。",
              time);
      case COMPLETED -> WorkflowProgress.ended("工单已验收", "本轮工单已结束，可查阅处理时间线及已有反馈。", time);
    };
  }
}
