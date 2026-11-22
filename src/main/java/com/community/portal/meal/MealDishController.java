package com.community.portal.meal;

import com.community.portal.identity.Actor;
import com.community.portal.meal.MealCatalog.DishForm;
import com.community.portal.meal.MealCatalog.InitialSupply;
import jakarta.servlet.http.HttpServletResponse;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/staff/restaurant/meals/menu/{restaurant}")
class MealDishController {
  private final MealCatalog catalog;
  private final MealAccess access;
  private final MealMenuOperations operations;
  private final ZoneId zone;

  MealDishController(
      MealCatalog catalog, MealAccess access, MealMenuOperations operations, ZoneId zone) {
    this.catalog = catalog;
    this.access = access;
    this.operations = operations;
    this.zone = zone;
  }

  record BatchFilter(
      Boolean batch,
      Long variantId,
      @DateTimeFormat(iso = ISO.DATE) LocalDate from,
      @DateTimeFormat(iso = ISO.DATE) LocalDate to) {}

  @GetMapping("/dishes")
  String dishes(
      @PathVariable long restaurant,
      @RequestParam(required = false) Long slotId,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    var slot = scope(restaurant, slotId, actor, model);
    model.addAttribute("cards", catalog.cards(restaurant, slot, true));
    return "meal/dishes";
  }

  @GetMapping("/dishes/new")
  String newDish(
      @PathVariable long restaurant,
      @RequestParam(required = false) Long slotId,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    scope(restaurant, slotId, actor, model);
    model.addAttribute(
        "dishForm", new DishForm(null, null, null, null, null, null, null, false, false));
    return "meal/dish-edit";
  }

  @GetMapping("/dishes/{dish}/edit")
  String edit(
      @PathVariable long restaurant,
      @PathVariable long dish,
      @RequestParam(required = false) Long slotId,
      @ModelAttribute("currentActor") Actor actor,
      @ModelAttribute BatchFilter batch,
      Model model) {
    var slot = scope(restaurant, slotId, actor, model);
    var card = card(restaurant, dish, slot, model);
    var d = card.dish();
    if (batch != null && Boolean.TRUE.equals(batch.batch()) && !card.options().isEmpty()) {
      supplyBatch(restaurant, card, batch, model);
    }
    model.addAttribute(
        "dishForm",
        new DishForm(
            d.name(),
            d.description(),
            d.price(),
            d.ingredients(),
            d.proofNote(),
            d.elderNote(),
            d.childNote(),
            d.elderRecommended(),
            d.childRecommended()));
    return "meal/dish-edit";
  }

  @PostMapping("/dish")
  String save(
      @PathVariable long restaurant,
      @RequestParam(required = false) Long dishId,
      @RequestParam(required = false) Long slotId,
      @ModelAttribute("dishForm") DishForm form,
      BindingResult binding,
      @RequestParam(required = false) String total,
      @RequestParam(required = false) String portion,
      @RequestParam(required = false) String texture,
      @RequestParam(required = false) MultipartFile photo,
      @RequestParam(required = false) MultipartFile snapshot,
      @ModelAttribute("currentActor") Actor actor,
      Model model,
      RedirectAttributes redirect,
      HttpServletResponse response) {
    try {
      if (binding.hasErrors()) throw MealCatalog.invalid("请检查价格和其他录入内容。");
      Integer quantity =
          dishId == null && total != null && !total.isBlank() ? quantity(total) : null;
      long saved =
          catalog.saveDish(
              restaurant,
              dishId,
              form,
              photo,
              snapshot,
              new InitialSupply(slotId, quantity, portion, texture),
              actor);
      redirect.addFlashAttribute("notice", "菜品已保存。");
      return dishId == null
          ? "redirect:" + path(restaurant) + "/dishes" + query(slotId) + "#dish-" + saved
          : editUrl(restaurant, saved, slotId);
    } catch (ResponseStatusException error) {
      if (error.getStatusCode().value() != 400 && error.getStatusCode().value() != 409) throw error;
      response.setStatus(error.getStatusCode().value());
      var slot = scope(restaurant, slotId, actor, model);
      if (dishId != null) card(restaurant, dishId, slot, model);
      model.addAttribute("formError", error.getReason());
      model.addAttribute("totalInput", total);
      model.addAttribute("portionInput", portion);
      model.addAttribute("textureInput", texture);
      return "meal/dish-edit";
    }
  }

  @PostMapping("/dishes/{dish}/stock")
  String stock(
      @PathVariable long restaurant,
      @PathVariable long dish,
      @RequestParam long slotId,
      @RequestParam(required = false) String total,
      @RequestParam(defaultValue = "false") boolean stopped,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect,
      Model model,
      HttpServletResponse response) {
    try {
      catalog.saveInventory(
          restaurant, dish, slotId, total == null ? null : quantity(total), stopped, actor);
      redirect.addFlashAttribute(
          "notice", total == null ? (stopped ? "该时段已停止供应。" : "该时段已恢复供应设置。") : "总供应数量已保存。");
    } catch (ResponseStatusException error) {
      if (error.getStatusCode().value() != 400 && error.getStatusCode().value() != 409) throw error;
      response.setStatus(error.getStatusCode().value());
      model.addAttribute("stockError", error.getReason());
      model.addAttribute("stockInput", total);
      return edit(restaurant, dish, slotId, actor, null, model);
    }
    return editUrl(restaurant, dish, slotId) + "#dish-stock";
  }

  @PostMapping("/dishes/{dish}/variants/{variant}/price")
  String variant(
      @PathVariable long restaurant,
      @PathVariable long dish,
      @PathVariable long variant,
      @RequestParam String portion,
      @RequestParam String texture,
      @RequestParam(required = false) BigDecimal price,
      @RequestParam(required = false) Long slotId,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    catalog.editVariant(restaurant, dish, variant, portion, texture, price, actor);
    redirect.addFlashAttribute("notice", "规格已保存。");
    return editUrl(restaurant, dish, slotId) + "#variant-" + variant;
  }

  private MealCatalog.Slot scope(long restaurant, Long slotId, Actor actor, Model model) {
    catalog.staff(restaurant, actor);
    var slots = catalog.slots(restaurant);
    var slot = catalog.selectedSlot(restaurant, slots, slotId);
    model.addAttribute("restaurant", access.restaurant(restaurant, actor));
    model.addAttribute("slots", slots);
    model.addAttribute("slot", slot);
    model.addAttribute("menuPath", path(restaurant));
    return slot;
  }

  private MealCatalog.Card card(long restaurant, long dish, MealCatalog.Slot slot, Model model) {
    var card =
        catalog.cards(restaurant, slot, true).stream()
            .filter(c -> c.dish().id() == dish)
            .findFirst()
            .orElseThrow(() -> MealAccess.notFound("未找到该餐厅的菜品。"));
    model.addAttribute("card", card);
    model.addAttribute("supplyStatuses", MealCatalog.Supply.values());
    model.addAttribute("batchOpen", false);
    return card;
  }

  private void supplyBatch(
      long restaurant, MealCatalog.Card card, BatchFilter filter, Model model) {
    var option =
        filter.variantId() == null
            ? card.options().getFirst()
            : card.options().stream()
                .filter(o -> o.id() == filter.variantId())
                .findFirst()
                .orElseThrow(() -> MealAccess.notFound("未找到该菜品的规格。"));
    LocalDate from = filter.from() == null ? LocalDate.now(zone) : filter.from();
    LocalDate to = filter.to() == null ? from.plusDays(30) : filter.to();
    model.addAttribute("batchOpen", true);
    model.addAttribute("option", option);
    model.addAttribute("from", from);
    model.addAttribute("to", to);
    model.addAttribute("entries", operations.availability(restaurant, option.id(), from, to));
  }

  private static int quantity(String total) {
    try {
      int value = Integer.parseInt(total);
      if (value >= 0) return value;
    } catch (NumberFormatException ignored) {
      // Report the same field validation for text and out-of-range values.
    }
    throw MealCatalog.invalid("总供应数量须为非负整数，且不能超过 2147483647。");
  }

  static String path(long restaurant) {
    return "/staff/restaurant/meals/menu/" + restaurant;
  }

  static String query(Long slot) {
    return slot == null ? "" : "?slotId=" + slot;
  }

  static String editUrl(long restaurant, long dish, Long slot) {
    return "redirect:" + path(restaurant) + "/dishes/" + dish + "/edit" + query(slot);
  }
}
