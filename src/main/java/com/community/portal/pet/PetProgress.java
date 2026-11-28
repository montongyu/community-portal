package com.community.portal.pet;

import static com.community.portal.web.WorkflowProgress.latest;
import static com.community.portal.web.WorkflowProgress.link;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.pet.PetTypes.State;
import com.community.portal.web.WorkflowProgress;
import com.community.portal.web.WorkflowProgress.Step;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

final class PetProgress {
  private PetProgress() {}

  static WorkflowProgress detail(
      PetCare.Detail detail,
      PetCare.ProgressFacts facts,
      Actor actor,
      PetRescheduling.Panel rescheduling,
      List<PetReplacements.History> changes,
      List<PetRefusals.Entry> refusals,
      java.util.Map<Long, String> replacementBlocks) {
    var time = facts.changedAt();
    var pending = new ArrayList<Step>();
    var state = detail.task().state();
    for (var refusal : refusals) {
      time = latest(time, refusal.submittedAt(), refusal.reviewedAt());
      if (refusal.decision() == null) {
        pending.add(
            new Step(
                "本社区管理员",
                "登记拒绝派单申请的线下处理结果，原预约按当前状态办理。",
                link(true, "查看拒绝派单申请", "#dispatch-refusal")));
      }
    }
    for (var change : rescheduling.history()) {
      time = latest(time, change.proposedAt(), change.decidedAt());
      if (change.decision() == null && rescheduling.openForDecision()) {
        pending.add(
            new Step(
                change.proposerRole() == Role.RESIDENT ? "当前照护者" : "有改约权限的雇主",
                "核对单次改约提议。原约定继续有效，直至新时段确认。",
                link(
                    rescheduling.canDecide() || rescheduling.canWithdraw(),
                    "前往改约表单",
                    "#pet-reschedule-" + change.id())));
      }
    }
    for (var history : changes) {
      var proposal = history.proposal();
      time =
          latest(
              time,
              proposal.proposedAt(),
              proposal.ownerAt(),
              proposal.candidateAt(),
              proposal.effectiveAt(),
              proposal.withdrawnAt());
      if (proposal.pending() && (state == State.CONFIRMED || state == State.ARRIVED)) {
        String anchor = "#pet-replacement-" + proposal.id();
        if (replacementBlocks.containsKey(proposal.id())) {
          pending.add(
              new Step(
                  "雇主",
                  replacementBlocks.get(proposal.id()),
                  link(detail.canManage(), "查看换人提案", anchor)));
          continue;
        }
        if (proposal.ownerAt() == null) {
          pending.add(new Step("雇主", "确认换人提案。", link(detail.canManage(), "前往确认换人", anchor)));
        }
        if (proposal.candidateAt() == null) {
          pending.add(
              new Step(
                  "新照护候选人",
                  "确认新的照护约定。",
                  link(actor.accountId() == proposal.candidateAccount(), "前往确认新约定", anchor)));
        }
      }
    }
    var keys = detail.keyProgress();
    if (state == State.LEFT && keys.pending()) {
      pending.add(
          new Step(
              keys.receivedBoth() ? "尚未登记归还的一方" : "尚未登记领取的一方",
              keys.receivedBoth() ? "登记实体钥匙归还。" : "按原钥匙交接流程核对领取记录。",
              link(keys.canReturn(), "前往登记钥匙归还", "#pet-keys")));
    }
    boolean complete = detail.checklist().stream().noneMatch(item -> item.doneAt() == null);
    boolean carerNotSelected =
        actor.role() == Role.CARER && !detail.selectedCarer() && !detail.entries().isEmpty();
    return stage(
            state,
            facts.hasApplications(),
            detail.canManage() && !detail.entries().isEmpty(),
            detail.canApply(),
            actor.role() == Role.CARER && !detail.entries().isEmpty(),
            detail.selectedCarer(),
            carerNotSelected,
            complete,
            detail.canManage() && !facts.keysPending(),
            facts.keysPending(),
            time)
        .withParallel(pending);
  }

  static WorkflowProgress administrative(PetCare.ProgressFacts facts, PetRefusals.Entry refusal) {
    var time = facts.changedAt();
    var steps = new ArrayList<Step>();
    if (refusal != null) {
      time = latest(time, refusal.submittedAt(), refusal.reviewedAt());
      if (refusal.decision() == null) {
        steps.add(
            new Step(
                "本社区管理员",
                "登记拒绝派单的处理意见，原任务状态以本页为准。",
                link(true, "前往登记处理意见", "#refusal-decision-" + refusal.id())));
      }
    }
    return stage(
            facts.state(),
            facts.hasApplications(),
            false,
            false,
            false,
            false,
            false,
            false,
            false,
            facts.keysPending(),
            time)
        .withParallel(steps);
  }

  private static WorkflowProgress stage(
      State state,
      boolean hasApplications,
      boolean canReview,
      boolean canApply,
      boolean hasOwnApplication,
      boolean assignedCarer,
      boolean carerNotSelected,
      boolean checklistDone,
      boolean canVerify,
      boolean keysPending,
      OffsetDateTime time) {
    if (carerNotSelected && state != State.OPEN && state != State.TERMINATED) {
      return WorkflowProgress.ended("雇主已同意他人申请", "雇主已同意其他照护者的申请，您本次申请未中选。", time);
    }
    String carer = assignedCarer ? "您（当前照护者）" : "当前照护者";
    return switch (state) {
      case OPEN ->
          hasApplications
              ? new WorkflowProgress(
                  "有照护申请待处理",
                  new Step(
                      "雇主",
                      "查看申请，与照护者联系沟通后决定是否同意。",
                      canReview
                          ? link(true, "查看申请", "#pet-applications")
                          : link(canApply, "前往填写申请", "#pet-apply")),
                  hasOwnApplication
                      ? "您的申请已提交，正在等待雇主联系或处理。"
                      : canReview || canApply ? null : "正在等待雇主查看照护申请。",
                  time)
              : new WorkflowProgress(
                  "等待照护申请",
                  new Step(
                      "同社区具备资格的照护者", "选择可到访时段并提交照护申请。", link(canApply, "前往填写申请", "#pet-apply")),
                  canApply ? null : "照护需求已发布，正在等待申请。",
                  time);
      case SELECTED ->
          new WorkflowProgress(
              "历史照护约定待核对", new Step("雇主与原照护者", "核对历史约定及现有记录。"), "此记录来自旧流程，请以已有约定与履约时间线为准。", time);
      case CONFIRMED ->
          new WorkflowProgress(
              "照护已预约，等待到达",
              new Step(carer, "按约定到访并登记到达。", link(assignedCarer, "前往登记到达", "#pet-visit")),
              assignedCarer ? null : "预约已确认，正在等待当前照护者到访。",
              time);
      case ARRIVED ->
          new WorkflowProgress(
              "照护进行中",
              new Step(
                  carer,
                  "按约定完成清单并提交离开检查和照护回执。",
                  link(
                      assignedCarer,
                      checklistDone ? "前往填写照护回执" : "前往照护清单",
                      checklistDone ? "#pet-leave" : "#pet-visit")),
              assignedCarer ? null : "照护者已登记到达，正在等待完成照护并提交回执。",
              time);
      case LEFT ->
          new WorkflowProgress(
              keysPending ? "等待完成钥匙交接" : "等待雇主验收",
              new Step(
                  keysPending ? "雇主与照护者" : "雇主",
                  keysPending ? "按实体钥匙交接记录完成登记，再由雇主验收。" : "核对照护回执并登记验收。",
                  link(canVerify, "前往填写验收", "#pet-verify")),
              keysPending ? "照护回执已提交，实体钥匙交接记录仍待核对。" : canVerify ? null : "照护回执已提交，正在等待雇主验收。",
              time);
      case VERIFIED -> WorkflowProgress.ended("照护已验收", "照护主流程已结束，可查阅回执和历史记录。", time);
      case TERMINATED -> WorkflowProgress.ended("照护已取消或终止", "预约已结束，可查阅历史记录。", time);
    };
  }
}
