package com.community.portal.web;

import com.community.portal.identity.Actor;
import com.community.portal.meal.MealOrders;
import com.community.portal.repair.RepairCategory;
import com.community.portal.repair.RepairService;
import java.math.BigDecimal;
import java.util.Arrays;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin/community-catalog")
class CommunityCatalogController {
  private final CommunityCatalog catalog;
  private final RepairService repairs;
  private final MealOrders meals;

  CommunityCatalogController(CommunityCatalog catalog, RepairService repairs, MealOrders meals) {
    this.catalog = catalog;
    this.repairs = repairs;
    this.meals = meals;
  }

  @ModelAttribute("categories")
  java.util.List<RepairCategory> categories() {
    return Arrays.stream(RepairCategory.values()).filter(c -> !c.privateService).toList();
  }

  @GetMapping
  String index(
      @RequestParam(defaultValue = "restaurants") String tab,
      @ModelAttribute BusinessList.Request browse,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    var page = catalog.page(tab, browse, actor);
    model.addAttribute("tab", tab);
    model.addAttribute("businessPage", page);
    model.addAttribute(tab, page.entries());
    model.addAttribute(
        "activeRestaurants",
        catalog.restaurants(actor).stream().filter(CommunityCatalog.Restaurant::enabled).toList());
    model.addAttribute("people", catalog.people(actor));
    model.addAttribute("assignments", catalog.assignments(actor));
    model.addAttribute("checkFee", repairs.checkFee(actor));
    return "community-catalog";
  }

  @PostMapping("/repair-check-fee")
  String checkFee(
      @RequestParam BigDecimal amount,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    repairs.saveCheckFee(amount, actor);
    return result(redirect, "住户下水疏通上门检查费已保存。", "#convenience-settings");
  }

  @PostMapping("/restaurants")
  String restaurant(
      @RequestParam String name,
      @RequestParam String address,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    if (!catalog.createRestaurant(name, address, actor)) throw conflict("本社区已有同名餐厅。");
    return result(redirect, "餐厅已登记。", "");
  }

  @PostMapping("/assignments")
  String assign(
      @RequestParam long restaurant,
      @RequestParam long staff,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    catalog.assign(restaurant, staff, actor);
    return result(redirect, "餐厅人员分配已保存。", "");
  }

  @PostMapping("/facilities")
  String facility(
      @RequestParam String code,
      @RequestParam(defaultValue = "") String name,
      @RequestParam String location,
      @RequestParam RepairCategory category,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    if (!catalog.createFacility(code, name, location, category, actor))
      throw conflict("本社区已有该设施编号。");
    return result(redirect, "公共设施已登记。", "?tab=facilities");
  }

  @GetMapping("/restaurants/{id}")
  String restaurantDetail(
      @PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("entry", catalog.restaurant(id, actor, false));
    model.addAttribute("inProgress", catalog.mealWork(id, actor, false));
    model.addAttribute("plans", catalog.plans(id, actor));
    model.addAttribute("people", catalog.people(actor));
    model.addAttribute(
        "assignments",
        catalog.assignments(actor).stream().filter(a -> a.restaurantId() == id).toList());
    model.addAttribute("handovers", catalog.staffHistory(id, actor));
    return "catalog/restaurant";
  }

  @PostMapping("/restaurants/{id}")
  String editRestaurant(
      @PathVariable long id,
      @RequestParam int revision,
      @RequestParam String name,
      @RequestParam String address,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    catalog.editRestaurant(id, revision, name, address, actor);
    return result(redirect, "餐厅资料已保存。", "/restaurants/" + id);
  }

  @PostMapping("/restaurants/{id}/state")
  String restaurantState(
      @PathVariable long id,
      @RequestParam int revision,
      @RequestParam boolean enabled,
      @RequestParam(required = false) Long staff,
      @RequestParam(defaultValue = "false") boolean confirmed,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    confirm(confirmed);
    catalog.restaurantState(id, revision, enabled, staff, actor);
    return result(redirect, enabled ? "餐厅已恢复接收新预约。" : "餐厅已停用，既有订单可继续办理。", "/restaurants/" + id);
  }

  @PostMapping("/restaurants/{id}/delete")
  String deleteRestaurant(
      @PathVariable long id,
      @RequestParam int revision,
      @RequestParam(defaultValue = "false") boolean confirmed,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    confirm(confirmed);
    catalog.deleteRestaurant(id, revision, actor);
    return result(redirect, "无引用餐厅已删除。", "");
  }

  @PostMapping("/restaurants/{id}/staff-handoff")
  String staffHandoff(
      @PathVariable long id,
      @RequestParam long previous,
      @RequestParam(required = false) Long successor,
      @RequestParam String reason,
      @RequestParam(defaultValue = "false") boolean confirmed,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    confirm(confirmed);
    catalog.handoffStaff(id, previous, successor, reason, actor);
    return result(redirect, "人员分配已更新，交接记录已保存。", "/restaurants/" + id);
  }

  @GetMapping("/facilities/{id}")
  String facilityDetail(
      @PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("entry", catalog.facility(id, actor, false));
    model.addAttribute("inProgress", catalog.repairWork(id, actor));
    return "catalog/facility";
  }

  @PostMapping("/facilities/{id}")
  String editFacility(
      @PathVariable long id,
      @RequestParam int revision,
      @RequestParam String code,
      @RequestParam String name,
      @RequestParam String location,
      @RequestParam RepairCategory category,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    catalog.editFacility(id, revision, code, name, location, category, actor);
    return result(redirect, "设施资料已保存。", "/facilities/" + id);
  }

  @PostMapping("/facilities/{id}/state")
  String facilityState(
      @PathVariable long id,
      @RequestParam int revision,
      @RequestParam boolean enabled,
      @RequestParam(defaultValue = "false") boolean confirmed,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    confirm(confirmed);
    catalog.facilityState(id, revision, enabled, actor);
    return result(redirect, enabled ? "设施已恢复启用。" : "设施已停用，历史和在办工单保留。", "/facilities/" + id);
  }

  @PostMapping("/facilities/{id}/delete")
  String deleteFacility(
      @PathVariable long id,
      @RequestParam int revision,
      @RequestParam(defaultValue = "false") boolean confirmed,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    confirm(confirmed);
    catalog.deleteFacility(id, revision, actor);
    return result(redirect, "无引用设施已删除。", "?tab=facilities");
  }

  @GetMapping("/couriers/{id}")
  String courierDetail(
      @PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("entry", catalog.courier(id, actor, false));
    model.addAttribute("inProgress", catalog.mealWork(id, actor, true));
    return "catalog/courier";
  }

  @PostMapping("/couriers/{id}/state")
  String courierState(
      @PathVariable long id,
      @RequestParam boolean expected,
      @RequestParam boolean enabled,
      @RequestParam(defaultValue = "false") boolean confirmed,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    confirm(confirmed);
    catalog.courierState(id, expected, enabled, actor);
    return result(redirect, enabled ? "配送员已恢复接收新分配。" : "配送员已暂停接收新分配。", "/couriers/" + id);
  }

  @GetMapping("/delivery/{id}")
  String delivery(@PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("entry", meals.deliveryHandoff(id, actor));
    return "catalog/delivery";
  }

  @PostMapping("/delivery/{id}")
  String delivery(
      @PathVariable long id,
      @RequestParam long expectedCourier,
      @RequestParam long successor,
      @RequestParam String reason,
      @RequestParam(defaultValue = "false") boolean confirmed,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    confirm(confirmed);
    meals.assign(id, successor, expectedCourier, reason, actor);
    return result(redirect, "配送任务已交接，原派单记录已保留。", "/delivery/" + id);
  }

  private static void confirm(boolean confirmed) {
    if (!confirmed) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请核对影响后勾选确认。");
  }

  private static ResponseStatusException conflict(String message) {
    return new ResponseStatusException(HttpStatus.CONFLICT, message);
  }

  private String result(RedirectAttributes redirect, String message, String suffix) {
    redirect.addFlashAttribute("notice", message);
    return "redirect:/admin/community-catalog" + suffix;
  }
}
