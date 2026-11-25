package com.community.portal.bill;

import static com.community.portal.web.WorkflowProgress.link;

import com.community.portal.identity.Role;
import com.community.portal.web.WorkflowProgress;
import com.community.portal.web.WorkflowProgress.Step;

final class BillProgress {
  private BillProgress() {}

  static WorkflowProgress detail(BillTypes.Detail detail, Role role) {
    var bill = detail.bill();
    return forRow(bill, role, detail.canFeedback());
  }

  static WorkflowProgress forRow(BillTypes.Summary bill, Role role, boolean mayFeedback) {
    var time = bill.updatedAt();
    boolean canReview =
        role == Role.ADMIN
            && bill.status() == BillTypes.Status.PENDING
            && bill.latestFeedback() != null;
    boolean canFeedback = mayFeedback && bill.acceptsPaymentFeedback();
    String resident = "有缴费反馈权限的居民";
    return switch (bill.status()) {
      case WAITING ->
          new WorkflowProgress(
              "等待居民提交缴费反馈",
              new Step(resident, "在原渠道缴费后，登记缴费反馈。", link(canFeedback, "前往填写缴费反馈", "#bill-payment")),
              canFeedback ? null : "当前账单等待有反馈权限的居民登记缴费情况。",
              time);
      case PENDING ->
          new WorkflowProgress(
              "等待核对缴费反馈",
              new Step("本社区管理员", "核对本版的最新反馈。", link(canReview, "前往核对反馈", "#bill-review")),
              canReview ? null : "缴费反馈已提交，正在等待社区管理员核对。",
              time);
      case RETURNED ->
          new WorkflowProgress(
              "缴费反馈退回补充",
              new Step(
                  resident, "按核对记录中的退回理由补充并重新提交。", link(canFeedback, "前往补充反馈", "#bill-payment")),
              canFeedback ? null : "社区已登记退回理由，等待居民补充材料。",
              time);
      case RECHECK ->
          new WorkflowProgress(
              "账单已更正，等待重新反馈",
              new Step(
                  resident, "按当前版本重新提交反馈，供社区复核。", link(canFeedback, "前往填写本版反馈", "#bill-payment")),
              "旧反馈和历史核对结果可在原版本查询。",
              time);
      case CONFIRMED -> WorkflowProgress.ended("本版缴费反馈已核对", "本版核对已结束，可查阅已登记的结论和凭证。", time);
    };
  }
}
