package com.community.portal.meal;

import com.community.portal.identity.Actor;
import com.community.portal.meal.MealMenuOperations.Kind;
import com.community.portal.meal.MealMenuOperations.Operation;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/staff/restaurant/meals/menu/{restaurant}")
class MealMenuController {
  private final MealCatalog catalog;
  private final MealMenuOperations operations;
  private final ZoneId zone;

  MealMenuController(MealCatalog catalog, MealMenuOperations operations, ZoneId zone) {
    this.catalog = catalog;
    this.operations = operations;
    this.zone = zone;
  }

  @GetMapping("/dishes/{dish}/availability")
  String availability(
      @PathVariable long restaurant,
      @PathVariable long dish,
      @RequestParam(required = false) Long variantId,
      @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
      @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate to,
      @RequestParam(required = false) Long slotId,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    catalog.staff(restaurant, actor);
    var card =
        catalog.cards(restaurant, null, true).stream()
            .filter(c -> c.dish().id() == dish)
            .findFirst()
            .orElseThrow(() -> MealAccess.notFound("未找到该餐厅的菜品。"));
    var option =
        variantId == null
            ? card.options().stream().findFirst().orElse(null)
            : card.options().stream()
                .filter(o -> o.id() == variantId)
                .findFirst()
                .orElseThrow(() -> MealAccess.notFound("未找到该菜品的规格。"));
    LocalDate first = from == null ? LocalDate.now(zone) : from;
    LocalDate last = to == null ? first.plusDays(30) : to;
    model.addAttribute("menuPath", menu(restaurant, slotId));
    model.addAttribute("path", menu(restaurant, null) + "/dishes/" + dish + "/availability");
    model.addAttribute("card", card);
    model.addAttribute("option", option);
    model.addAttribute("from", first);
    model.addAttribute("to", last);
    model.addAttribute("slotId", slotId);
    model.addAttribute(
        "entries",
        option == null ? List.of() : operations.availability(restaurant, option.id(), first, last));
    model.addAttribute("supplies", MealCatalog.Supply.values());
    return "meal/availability";
  }

  @PostMapping("/dishes/{dish}/availability")
  String supply(
      @PathVariable long restaurant,
      @PathVariable long dish,
      @RequestParam long variantId,
      @RequestParam(required = false) List<Long> slots,
      @RequestParam MealCatalog.Supply supply,
      @RequestParam @DateTimeFormat(iso = ISO.DATE) LocalDate from,
      @RequestParam @DateTimeFormat(iso = ISO.DATE) LocalDate to,
      @RequestParam(required = false) Long slotId,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    operations.supply(restaurant, dish, variantId, slots, supply, actor);
    redirect.addFlashAttribute("notice", "所选时段的规格供应已保存。");
    redirect
        .addAttribute("variantId", variantId)
        .addAttribute("from", from.toString())
        .addAttribute("to", to.toString());
    if (slotId != null) redirect.addAttribute("slotId", slotId);
    return "redirect:" + menu(restaurant, null) + "/dishes/" + dish + "/availability";
  }

  @GetMapping("/manage/{kind}/{id}")
  String confirm(
      @PathVariable long restaurant,
      @PathVariable Kind kind,
      @PathVariable long id,
      @RequestParam(required = false) Long slotId,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    var entry = operations.entry(restaurant, kind, id, actor);
    model.addAttribute("entry", entry);
    model.addAttribute("kind", kind.name());
    model.addAttribute("impact", operations.impact(restaurant, kind, id));
    model.addAttribute("relatedOrders", operations.relatedOrders(restaurant, kind, id));
    model.addAttribute("path", menu(restaurant, null) + "/manage/" + kind + "/" + id);
    model.addAttribute(
        "back",
        switch (kind) {
          case SLOT -> menu(restaurant, slotId) + "#meal-slots";
          case DISH ->
              menu(restaurant, null) + "/dishes" + MealDishController.query(slotId) + "#dish-" + id;
          case VARIANT ->
              menu(restaurant, null)
                  + "/dishes/"
                  + entry.dishId()
                  + "/edit"
                  + MealDishController.query(slotId);
        });
    model.addAttribute("slotId", slotId);
    return "meal/manage-confirm";
  }

  @PostMapping("/manage/{kind}/{id}")
  String change(
      @PathVariable long restaurant,
      @PathVariable Kind kind,
      @PathVariable long id,
      @RequestParam Operation operation,
      @RequestParam(required = false) Long slotId,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    var entry = operations.change(restaurant, kind, id, operation, actor);
    redirect.addFlashAttribute("notice", "已保存：" + entry.label());
    Long selected = kind == Kind.SLOT && operation == Operation.DELETE ? null : slotId;
    return switch (kind) {
      case SLOT -> "redirect:" + menu(restaurant, selected) + "#meal-slots";
      case DISH ->
          "redirect:"
              + menu(restaurant, null)
              + "/dishes"
              + MealDishController.query(selected)
              + (operation == Operation.DELETE ? "" : "#dish-" + id);
      case VARIANT -> MealDishController.editUrl(restaurant, entry.dishId(), selected);
    };
  }

  private String menu(long restaurant, Long slot) {
    return "/staff/restaurant/meals/menu/" + restaurant + (slot == null ? "" : "?slotId=" + slot);
  }
}
