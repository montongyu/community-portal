package com.community.portal.meal;

import static com.community.portal.web.WorkflowProgress.latest;
import static com.community.portal.web.WorkflowProgress.link;

import com.community.portal.identity.Role;
import com.community.portal.web.WorkflowProgress;
import com.community.portal.web.WorkflowProgress.Step;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

final class MealProgress {
  private MealProgress() {}

  static WorkflowProgress substitution(
      MealOrders.Order order, MealSubstitutions.History proposal, Role role, boolean canDecide) {
    var progress =
        stage(
            order.status(),
            order.mode(),
            order.bookingKind(),
            order.courierAccountId() == null,
            role,
            null,
            "",
            false,
            latest(order.updatedAt(), proposal.proposedAt(), proposal.decidedAt()));
    if (proposal.decision() != MealSubstitutions.Decision.PENDING) return progress;
    return progress.withParallel(
        List.of(
            new Step(
                "有确认权限的居民", "核对原菜和替代规格后处理本提案。", link(canDecide, "前往处理替换提案", "#meal-proposal"))));
  }

  static WorkflowProgress order(
      MealOrders.Detail detail, List<MealSubstitutions.History> proposals, Role role) {
    var order = detail.order();
    var changed = order.updatedAt();
    var parallel = new ArrayList<Step>();
    for (var proposal : proposals) {
      changed = latest(changed, proposal.proposedAt(), proposal.decidedAt());
      if (proposal.decision() == MealSubstitutions.Decision.PENDING
          && order.status().next(order.mode()) != null) {
        parallel.add(
            new Step(
                "有确认权限的居民",
                "核对替换提案 #" + proposal.id() + " 并答复。",
                link(true, "查看替换提案", "#meal-substitution-" + proposal.id())));
      }
    }
    boolean unassigned = order.mode() == MealMode.DELIVERY && order.courierAccountId() == null;
    if (unassigned
        && (order.status() == MealStatus.ACCEPTED || order.status() == MealStatus.COOKING)) {
      parallel.add(
          new Step(
              "所属餐厅", "安排本社区配送员。", link(!detail.couriers().isEmpty(), "前往分配配送员", "#meal-assign")));
    }
    return stage(
            order.status(),
            order.mode(),
            order.bookingKind(),
            unassigned,
            role,
            detail.next(),
            detail.preparationBlock(),
            !detail.couriers().isEmpty(),
            changed)
        .withParallel(parallel);
  }

  static WorkflowProgress stage(
      MealStatus status,
      MealMode mode,
      MealBooking bookingKind,
      boolean unassigned,
      Role role,
      MealStatus next,
      String preparationBlock,
      boolean canAssign,
      OffsetDateTime changedAt) {
    boolean kitchen = role == Role.RESTAURANT;
    String restaurant = kitchen ? "本餐厅" : "所属餐厅";
    String courier = role == Role.COURIER ? "您（当前配送员）" : "已分派的配送员";
    boolean canAdvance = next != null && preparationBlock.isEmpty();
    String anchor = "#meal-advance";
    return switch (status) {
      case RESERVED ->
          new WorkflowProgress(
              "等待餐厅接单",
              new Step(restaurant, "餐厅确认接单。", link(canAdvance, "接单", anchor)),
              kitchen ? null : "订单已提交，餐厅接单后将通知您。",
              changedAt);
      case ACCEPTED ->
          new WorkflowProgress(
              "等待开始备餐",
              new Step(restaurant, "开始制作并登记。", link(canAdvance, "前往开始制作", anchor)),
              kitchen ? null : "餐厅已接单，正在安排备餐。",
              changedAt);
      case COOKING ->
          new WorkflowProgress(
              "餐厅备餐中",
              new Step(
                  restaurant,
                  preparationBlock.isEmpty() ? "备餐完成后登记制作完成。" : "处理未完成的替换或供餐问题。",
                  link(canAdvance, "前往登记制作完成", anchor)),
              kitchen
                  ? (preparationBlock.isEmpty() ? null : preparationBlock)
                  : "餐厅正在备餐，进度更新后将通知您。",
              changedAt);
      case READY -> {
        if (mode == MealMode.DINE_IN) {
          yield new WorkflowProgress(
              "等待就餐人到店",
              new Step("就餐人、" + restaurant, "就餐人到店后，由餐厅登记到店。", link(canAdvance, "前往登记到店", anchor)),
              kitchen ? null : "餐食已准备好，请按预约时段到店。",
              changedAt);
        }
        if (unassigned) {
          yield new WorkflowProgress(
              "等待分配配送员",
              new Step(restaurant, "安排配送员取餐。", link(canAssign, "前往分配配送员", "#meal-assign")),
              kitchen ? (canAssign ? null : "当前没有可选的配送员。") : "餐食已准备好，正在等待餐厅安排配送员。",
              changedAt);
        }
        yield new WorkflowProgress(
            "等待配送员取餐",
            new Step(courier, "从餐厅取餐并登记。", link(canAdvance, "前往登记取餐", anchor)),
            kitchen ? "配送员已分派，正在等待取餐。" : role == Role.COURIER ? "请前往餐厅取餐。" : "餐食已准备好，正在等待配送员取餐。",
            changedAt);
      }
      case PICKED_UP ->
          new WorkflowProgress(
              "已取餐，等待开始配送",
              new Step(courier, "开始配送并登记。", link(canAdvance, "前往登记配送", anchor)),
              canAdvance ? null : "配送员已取餐。",
              changedAt);
      case IN_TRANSIT ->
          new WorkflowProgress(
              "配送中",
              new Step(courier, "将餐食送达并登记。", link(canAdvance, "前往登记送达", anchor)),
              canAdvance ? null : "餐食正在配送，送达登记后可查看结果。",
              changedAt);
      case DELIVERED ->
          new WorkflowProgress(
              "等待居民确认",
              new Step("就餐人或有确认权限的家庭成员", "核对送达结果并确认收餐。", link(canAdvance, "前往确认收餐", anchor)),
              canAdvance ? null : "配送员已登记送达，正在等待有确认权限的居民。",
              changedAt);
      case ARRIVED, DINED ->
          WorkflowProgress.ended(
              "订单已完成",
              bookingKind == null ? "到店就餐流程已结束，可查阅订单历史。" : "到店取餐流程已结束，可查阅订单历史。",
              changedAt);
      case CONFIRMED -> WorkflowProgress.ended("订单已完成", "居民已确认收餐，可查阅订单历史。", changedAt);
      case CANCELLED -> WorkflowProgress.ended("订单已取消", "预约已结束，可查阅订单历史。", changedAt);
    };
  }
}
