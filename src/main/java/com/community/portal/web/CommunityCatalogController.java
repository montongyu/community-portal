package com.community.portal.web;

import com.community.portal.identity.Actor;
import com.community.portal.repair.RepairCategory;
import com.community.portal.repair.RepairService;
import java.math.BigDecimal;
import java.util.Arrays;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin/community-catalog")
class CommunityCatalogController {
  private final CommunityCatalog catalog;
  private final RepairService repairs;

  CommunityCatalogController(CommunityCatalog catalog, RepairService repairs) {
    this.catalog = catalog;
    this.repairs = repairs;
  }

  @GetMapping
  String index(@ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("restaurants", catalog.restaurants(actor));
    model.addAttribute("people", catalog.people(actor));
    model.addAttribute("assignments", catalog.assignments(actor));
    model.addAttribute("facilities", catalog.facilities(actor));
    model.addAttribute("checkFee", repairs.checkFee(actor));
    model.addAttribute(
        "categories",
        Arrays.stream(RepairCategory.values())
            .filter(category -> !category.privateService)
            .toList());
    return "community-catalog";
  }

  @PostMapping("/repair-check-fee")
  String checkFee(
      @RequestParam BigDecimal amount,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    repairs.saveCheckFee(amount, actor);
    redirect.addFlashAttribute("catalogResult", "住户下水疏通上门检查费已保存。");
    return "redirect:/admin/community-catalog#convenience-settings";
  }

  @PostMapping("/restaurants")
  String restaurant(
      @RequestParam String name,
      @RequestParam String address,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    return result(
        redirect, catalog.createRestaurant(name, address, actor) ? "餐厅已登记。" : "本社区已有同名餐厅。");
  }

  @PostMapping("/assignments")
  String assign(
      @RequestParam long restaurant,
      @RequestParam long staff,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    catalog.assign(restaurant, staff, actor);
    return result(redirect, "餐厅人员分配已保存。");
  }

  @PostMapping("/facilities")
  String facility(
      @RequestParam String code,
      @RequestParam String location,
      @RequestParam RepairCategory category,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    return result(
        redirect,
        catalog.createFacility(code, location, category, actor) ? "公共设施已登记。" : "本社区已有该设施编号。");
  }

  private String result(RedirectAttributes redirect, String message) {
    redirect.addFlashAttribute("catalogResult", message);
    return "redirect:/admin/community-catalog";
  }
}
