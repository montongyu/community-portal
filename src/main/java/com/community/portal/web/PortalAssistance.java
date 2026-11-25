package com.community.portal.web;

import com.community.portal.bill.BillQueries;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.meal.MealOrders;
import com.community.portal.pet.PetCare;
import com.community.portal.repair.RepairService;
import java.util.ArrayList;
import java.util.List;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

@Controller
class PortalAssistance {
  record Help(String name, String href, String instructions) {}

  record Result(String type, String label, String href) {}

  private final MealOrders meals;
  private final RepairService repairs;
  private final BillQueries bills;
  private final PetCare pets;

  PortalAssistance(MealOrders meals, RepairService repairs, BillQueries bills, PetCare pets) {
    this.meals = meals;
    this.repairs = repairs;
    this.bills = bills;
    this.pets = pets;
  }

  @GetMapping("/help")
  String help(
      @RequestParam(defaultValue = "") String module,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    var topics =
        switch (actor.role()) {
          case RESIDENT ->
              List.of(
                  new Help("助餐预约", "/resident/meals", "先选就餐人和供餐时段。预订时核对规格、份数和合计，在同一弹窗提交。"),
                  new Help("水电账单", "/resident/bills", "在原渠道缴费后，按账单当前版本提交反馈。管理员核对的是已提供的材料。"),
                  new Help("家庭日历", "/resident/calendar", "点日期看当日议程，可从议程进入详情或添加备忘录。"),
                  new Help("宠物照护", "/resident/pets", "发布需求后可处理照护申请、核对改约或验收回执。"));
          case ADMIN ->
              List.of(
                  new Help("社区服务工单", "/admin/repairs", "受理需要说明。派单前核对服务类别和合作人员资格，批量确认页会列出影响。"),
                  new Help("水电管理", "/admin/bills", "账单、提醒、户号分开管理。提醒草稿需要从对应详情核对后另行发送。"),
                  new Help("运营概览", "/admin/operations", "选择统计期间后查看口径和明细。下载的 CSV 沿用同一期间与社区。"));
          case RESTAURANT ->
              List.of(
                  new Help(
                      "餐厅订单",
                      "/staff/restaurant/meals/orders",
                      "按工作台队列查找订单。菜单维护中的供应和库存按供餐时段分别管理。"));
          case COURIER ->
              List.of(
                  new Help("我的配送", "/staff/courier/meals/orders", "按实际进展登记取餐、配送和送达。送达后由有权居民确认。"));
          case CARER ->
              List.of(
                  new Help("照护任务", "/staff/carer/pets", "用详情五个标签查看照护信息、申请、改约、拒绝派单和回执。到访后按清单登记。"));
          case PARTNER -> List.of(new Help("我的派单", "/partner/repairs", "按工单要求报价，确认后登记到访或填写处理结果。"));
        };
    var ordered = new ArrayList<>(topics);
    ordered.sort(java.util.Comparator.comparing(topic -> !module.startsWith(topic.href())));
    model.addAttribute("topics", ordered);
    return "shared/help";
  }

  @GetMapping("/find")
  String search(
      @RequestParam(defaultValue = "") String code,
      @RequestParam(defaultValue = "1") int page,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    String key = code.strip();
    if (key.startsWith("#")) key = key.substring(1).strip();
    if (key.length() > 80 || page < 1 || page > 1000) {
      throw new ResponseStatusException(
          org.springframework.http.HttpStatus.BAD_REQUEST, "请填写有效的业务编号或户号。");
    }
    var entries = new ArrayList<Result>();
    Long id = number(key);
    Role role = actor.role();
    String base = role.getPath();
    if (id != null && page == 1) {
      if ((role == Role.RESIDENT || role == Role.RESTAURANT || role == Role.COURIER)
          && meals.visible(id, actor)) {
        entries.add(new Result("助餐订单", "订单 #" + id, base + "/meals/orders/" + id));
      }
      if (role == Role.ADMIN || role == Role.RESIDENT || role == Role.PARTNER) {
        if (visible(() -> repairs.requireVisible(id, actor))) {
          entries.add(new Result("报修与便民", "工单 #" + id, base + "/repairs/" + id));
        }
      }
      if ((role == Role.RESIDENT || role == Role.CARER)
          && visible(() -> pets.requireVisible(id, actor))) {
        entries.add(new Result("宠物照护", "照护 #" + id, base + "/pets/" + id));
      }
    }
    boolean next = false;
    if (!key.isBlank() && (role == Role.ADMIN || role == Role.RESIDENT)) {
      if (page == 1) {
        bills
            .findAccounts(key, actor)
            .forEach(
                account ->
                    entries.add(
                        new Result(
                            "水电户号",
                            account.kind().label + " · " + account.accountNumber(),
                            base + "/bills?accountId=" + account.id())));
      }
      var matches = bills.findExact(key, id, page, actor);
      next = matches.size() > 10;
      matches.stream()
          .limit(10)
          .forEach(
              bill ->
                  entries.add(
                      new Result(
                          "水电账单",
                          "账单 #"
                              + bill.id()
                              + " · "
                              + bill.kind().label
                              + " · "
                              + bill.accountNumber(),
                          base + "/bills/" + bill.id())));
    }
    model.addAttribute("code", code.strip());
    var groups =
        entries.stream()
            .collect(
                java.util.stream.Collectors.groupingBy(
                    Result::type,
                    java.util.LinkedHashMap::new,
                    java.util.stream.Collectors.toList()));
    model.addAttribute("results", groups);
    model.addAttribute("resultPage", page);
    model.addAttribute("hasNext", next);
    return "shared/find";
  }

  private static Long number(String key) {
    if (!key.matches("[0-9]{1,19}")) return null;
    try {
      return Long.parseLong(key);
    } catch (NumberFormatException overflow) {
      return null;
    }
  }

  private static boolean visible(Runnable check) {
    try {
      check.run();
      return true;
    } catch (AccessDeniedException denied) {
      return false;
    } catch (ResponseStatusException missing) {
      int status = missing.getStatusCode().value();
      if (status == 403 || status == 404) return false;
      throw missing;
    }
  }
}
