package com.community.portal.meal;

import com.community.portal.bill.IncidentCases;
import com.community.portal.household.FamilyPermission.Action;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import jakarta.servlet.http.HttpSession;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class MealController {
  private final MealAccess access;
  private final MealCatalog catalog;
  private final MealCheckout checkout;
  private final MealOrders orders;
  private final MealSubstitutions substitutions;
  private final IncidentCases incidents;

  public MealController(
      MealAccess access,
      MealCatalog catalog,
      MealCheckout checkout,
      MealOrders orders,
      MealSubstitutions substitutions,
      IncidentCases incidents) {
    this.access = access;
    this.catalog = catalog;
    this.checkout = checkout;
    this.orders = orders;
    this.substitutions = substitutions;
    this.incidents = incidents;
  }

  @GetMapping({"/resident/meals", "/staff/restaurant/meals"})
  String restaurants(@ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("restaurants", access.restaurants(actor));
    model.addAttribute("mealBase", base(actor));
    return "meal/restaurants";
  }

  @GetMapping({"/resident/meals/menu/{id}", "/staff/restaurant/meals/menu/{id}"})
  String menu(
      @PathVariable long id,
      @RequestParam(required = false) Long slotId,
      @RequestParam(required = false) Long itemId,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    var restaurant = access.restaurant(id, actor);
    List<MealCatalog.Slot> slots = catalog.slots(id);
    MealCatalog.Slot slot =
        slotId == null
            ? slots.stream()
                .filter(catalog::bookable)
                .findFirst()
                .orElse(slots.isEmpty() ? null : slots.getFirst())
            : catalog.slot(id, slotId, false, false);
    model.addAttribute("restaurant", restaurant);
    model.addAttribute("slots", slots);
    model.addAttribute("slot", slot);
    model.addAttribute("bookable", catalog.bookable(slot));
    model.addAttribute("cards", catalog.cards(id, slot));
    model.addAttribute("mealBase", base(actor));
    if (actor.role() == Role.RESTAURANT) {
      model.addAttribute("supplyStatuses", MealCatalog.Supply.values());
      return "meal/manage";
    }
    var diners = access.bookingDiners(actor);
    Long selected =
        itemId == null && !diners.isEmpty() ? Long.valueOf(diners.getFirst().id()) : itemId;
    model.addAttribute("diners", diners);
    model.addAttribute(
        "diner",
        selected == null
            ? null
            : access.requireDiner(selected, Action.CREATE_SERVICE, actor, false));
    model.addAttribute("modes", MealMode.values());
    return "meal/menu";
  }

  @PostMapping("/resident/meals/menu/{id}/review")
  String review(
      @PathVariable long id,
      MealCheckout.Form form,
      @RequestParam Map<String, String> values,
      @ModelAttribute("currentActor") Actor actor,
      HttpSession session,
      Model model) {
    Map<Long, Integer> quantities = new LinkedHashMap<>();
    values.forEach(
        (name, value) -> {
          if (name.startsWith("qty_") && !value.isBlank() && !value.equals("0")) {
            try {
              quantities.put(Long.parseLong(name.substring(4)), Integer.parseInt(value));
            } catch (NumberFormatException badQuantity) {
              throw MealCatalog.invalid("菜品数量必须是整数，请重新选择。");
            }
          }
        });
    var review = checkout.review(id, new MealCheckout.Request(form, quantities), actor);
    reviews(session).put(review);
    model.addAttribute("review", review);
    return "meal/review";
  }

  @PostMapping("/resident/meals/reserve")
  String reserve(
      @RequestParam UUID token,
      @ModelAttribute("currentActor") Actor actor,
      HttpSession session,
      RedirectAttributes redirect) {
    long id = checkout.reserve(reviews(session).get(token), actor);
    if (orders.visible(id, actor)) {
      return redirectOrder(actor, id);
    }
    redirect.addFlashAttribute("reservationNumber", id);
    return "redirect:/resident/meals/orders";
  }

  @GetMapping({
    "/resident/meals/orders",
    "/staff/restaurant/meals/orders",
    "/staff/courier/meals/orders"
  })
  String orderList(@ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("orders", orders.list(actor));
    model.addAttribute("mealBase", base(actor));
    return "meal/orders";
  }

  @GetMapping({
    "/resident/meals/orders/{id}",
    "/staff/restaurant/meals/orders/{id}",
    "/staff/courier/meals/orders/{id}"
  })
  String order(@PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("mealBase", base(actor));
    if (actor.role() == Role.COURIER) {
      model.addAttribute("order", orders.courier(id, actor));
      return "meal/courier";
    }
    var detail = orders.detail(id, actor);
    model.addAttribute("detail", detail);
    model.addAttribute("substitutions", substitutions.history(id));
    if (actor.role() == Role.RESTAURANT) {
      model.addAttribute("candidates", substitutions.candidates(detail.order()));
    }
    return "meal/order";
  }

  @PostMapping({
    "/resident/meals/orders/{id}/advance",
    "/staff/restaurant/meals/orders/{id}/advance",
    "/staff/courier/meals/orders/{id}/advance"
  })
  String advance(
      @PathVariable long id,
      @RequestParam MealStatus status,
      @ModelAttribute("currentActor") Actor actor) {
    orders.advance(id, status, actor);
    return redirectOrder(actor, id);
  }

  @GetMapping({
    "/resident/meals/orders/{id}/substitutions/{proposal}",
    "/staff/restaurant/meals/orders/{id}/substitutions/{proposal}"
  })
  String substitution(
      @PathVariable long id,
      @PathVariable long proposal,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    var order = orders.authorized(id, actor, Action.VIEW_RECORD, false);
    var detail = substitutions.detail(id, proposal);
    model.addAttribute("order", order);
    model.addAttribute("proposal", detail);
    model.addAttribute("mealBase", base(actor));
    model.addAttribute(
        "canDecide",
        actor.role() == Role.RESIDENT
            && detail.history().decision() == MealSubstitutions.Decision.PENDING
            && orders.canConfirm(order, actor));
    return "meal/substitution";
  }

  @PostMapping("/staff/restaurant/meals/orders/{id}/substitutions")
  String propose(
      @PathVariable long id,
      @RequestParam String choice,
      @ModelAttribute("currentActor") Actor actor) {
    if (!choice.matches("[0-9]{1,18}:[0-9]{1,18}")) {
      throw MealCatalog.invalid("请选择原菜和替代规格。");
    }
    String[] selected = choice.split(":");
    long proposal =
        substitutions.propose(id, Long.parseLong(selected[0]), Long.parseLong(selected[1]), actor);
    return redirectOrder(actor, id) + "/substitutions/" + proposal;
  }

  @PostMapping("/staff/restaurant/meals/orders/{id}/substitutions/{proposal}/incident")
  String reportSubstitution(
      @PathVariable long id,
      @PathVariable long proposal,
      @RequestParam String description,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    orders.authorized(id, actor, Action.VIEW_RECORD, false);
    if (substitutions.detail(id, proposal).history().decision()
        == MealSubstitutions.Decision.ACCEPTED) {
      throw MealCheckout.conflict("已同意的提案无需按售罄待跟进上报。");
    }
    long incident = incidents.reportMealSubstitution(id, description, actor);
    redirect.addFlashAttribute("notice", "已关联异常 #" + incident + "，由社区跟进。");
    return redirectOrder(actor, id) + "/substitutions/" + proposal;
  }

  @PostMapping("/resident/meals/orders/{id}/substitutions/{proposal}")
  String decide(
      @PathVariable long id,
      @PathVariable long proposal,
      @RequestParam boolean accepted,
      @ModelAttribute("currentActor") Actor actor) {
    substitutions.decide(id, proposal, accepted, actor);
    return redirectOrder(actor, id) + "/substitutions/" + proposal;
  }

  @PostMapping("/staff/restaurant/meals/orders/{id}/assign")
  String assign(
      @PathVariable long id,
      @RequestParam long courierId,
      @ModelAttribute("currentActor") Actor actor) {
    orders.assign(id, courierId, actor);
    return redirectOrder(actor, id);
  }

  @PostMapping("/staff/restaurant/meals/menu/{restaurant}/dish")
  String dish(
      @PathVariable long restaurant,
      @RequestParam(required = false) Long dishId,
      @RequestParam(required = false) Long slotId,
      MealCatalog.DishForm form,
      @ModelAttribute("currentActor") Actor actor) {
    catalog.saveDish(restaurant, dishId, form, actor);
    return redirectMenu(restaurant, slotId);
  }

  @PostMapping("/staff/restaurant/meals/menu/{restaurant}/dishes/{dish}/variant")
  String variant(
      @PathVariable long restaurant,
      @PathVariable long dish,
      @RequestParam String portion,
      @RequestParam String texture,
      @RequestParam boolean enabled,
      @RequestParam(required = false) Long slotId,
      @ModelAttribute("currentActor") Actor actor) {
    catalog.saveVariant(restaurant, dish, portion, texture, enabled, actor);
    return redirectMenu(restaurant, slotId);
  }

  @PostMapping("/staff/restaurant/meals/menu/{restaurant}/slot")
  String slot(
      @PathVariable long restaurant,
      MealCatalog.SlotForm form,
      @ModelAttribute("currentActor") Actor actor) {
    return redirectMenu(restaurant, catalog.saveSlot(restaurant, form, actor));
  }

  @PostMapping("/staff/restaurant/meals/menu/{restaurant}/supply")
  String supply(
      @PathVariable long restaurant,
      @RequestParam long slotId,
      @RequestParam long variantId,
      @RequestParam MealCatalog.Supply supply,
      @ModelAttribute("currentActor") Actor actor) {
    catalog.setSupply(restaurant, slotId, variantId, supply, actor);
    return redirectMenu(restaurant, slotId);
  }

  @PostMapping("/staff/restaurant/meals/menu/{restaurant}/dishes/{dish}/asset")
  String upload(
      @PathVariable long restaurant,
      @PathVariable long dish,
      @RequestParam MealCatalog.AssetPurpose purpose,
      @RequestParam MultipartFile photo,
      @RequestParam(required = false) Long slotId,
      @ModelAttribute("currentActor") Actor actor) {
    catalog.upload(restaurant, dish, purpose, photo, actor);
    return redirectMenu(restaurant, slotId);
  }

  @GetMapping({
    "/resident/meals/menu/{restaurant}/dishes/{dish}/{purpose}",
    "/staff/restaurant/meals/menu/{restaurant}/dishes/{dish}/{purpose}"
  })
  ResponseEntity<Resource> asset(
      @PathVariable long restaurant,
      @PathVariable long dish,
      @PathVariable MealCatalog.AssetPurpose purpose,
      @ModelAttribute("currentActor") Actor actor) {
    var image = catalog.attachment(restaurant, dish, purpose, actor);
    String suffix = image.mediaType().equals("image/png") ? ".png" : ".jpg";
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(image.mediaType()))
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.inline()
                .filename("meal-" + purpose.name().toLowerCase(java.util.Locale.ROOT) + suffix)
                .build()
                .toString())
        .body(image.content());
  }

  private String base(Actor actor) {
    return actor.role().getPath() + "/meals";
  }

  private String redirectOrder(Actor actor, long id) {
    return "redirect:" + base(actor) + "/orders/" + id;
  }

  private String redirectMenu(long restaurant, Long slot) {
    return "redirect:/staff/restaurant/meals/menu/"
        + restaurant
        + (slot == null ? "" : "?slotId=" + slot);
  }

  private Reviews reviews(HttpSession session) {
    synchronized (session) {
      String key = Reviews.class.getName();
      if (session.getAttribute(key) instanceof Reviews current) {
        return current;
      }
      var created = new Reviews();
      session.setAttribute(key, created);
      return created;
    }
  }

  private static class Reviews {
    private final LinkedHashMap<UUID, MealCheckout.Review> values = new LinkedHashMap<>();

    synchronized void put(MealCheckout.Review review) {
      if (values.size() >= 12) {
        values.pollFirstEntry();
      }
      values.put(review.token(), review);
    }

    synchronized MealCheckout.Review get(UUID token) {
      return values.get(token);
    }
  }
}
