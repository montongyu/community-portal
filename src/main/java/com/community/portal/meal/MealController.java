package com.community.portal.meal;

import com.community.portal.bill.IncidentCases;
import com.community.portal.bill.IncidentTypes.Category;
import com.community.portal.bill.WorkflowNotices;
import com.community.portal.household.FamilyPermission.Action;
import com.community.portal.identity.AccountProfiles;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.BusinessList;
import jakarta.servlet.http.HttpSession;
import java.math.BigDecimal;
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
import org.springframework.web.bind.annotation.ResponseBody;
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
  private final MealWorkQueue queue;
  private final AccountProfiles profiles;
  private final com.community.portal.web.ImageThumbnails thumbnails;

  public MealController(
      MealAccess access,
      MealCatalog catalog,
      MealCheckout checkout,
      MealOrders orders,
      MealSubstitutions substitutions,
      IncidentCases incidents,
      MealWorkQueue queue,
      AccountProfiles profiles,
      com.community.portal.web.ImageThumbnails thumbnails) {
    this.access = access;
    this.catalog = catalog;
    this.checkout = checkout;
    this.orders = orders;
    this.substitutions = substitutions;
    this.incidents = incidents;
    this.queue = queue;
    this.profiles = profiles;
    this.thumbnails = thumbnails;
  }

  @GetMapping("/staff/restaurant/meals")
  String restaurants(@ModelAttribute("currentActor") Actor actor, Model model) {
    var restaurants = access.restaurants(actor);
    if (restaurants.size() == 1) {
      return "redirect:/staff/restaurant/meals/menu/" + restaurants.getFirst().id();
    }
    model.addAttribute("restaurants", restaurants);
    model.addAttribute("mealBase", base(actor));
    return "meal/restaurants";
  }

  @GetMapping("/resident/meals")
  String residentMenu(
      @RequestParam(required = false) Long restaurantId,
      @RequestParam(required = false) Long slotId,
      @RequestParam(required = false) Long itemId,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    actor.requireRole(Role.RESIDENT);
    var restaurants = access.restaurants(actor);
    if (restaurantId == null && restaurants.isEmpty()) {
      return "meal/menu";
    }
    long selected = restaurantId == null ? restaurants.getFirst().id() : restaurantId;
    return menu(selected, slotId, itemId, actor, model);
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
    var active = slots.stream().filter(catalog::serving).toList();
    var slot =
        actor.role() == Role.RESIDENT && slotId == null && !active.isEmpty()
            ? active.getFirst()
            : catalog.selectedSlot(id, slots, slotId);
    model.addAttribute("restaurant", restaurant);
    model.addAttribute("slots", slots);
    model.addAttribute("slot", slot);
    model.addAttribute("mealBase", base(actor));
    if (actor.role() == Role.RESTAURANT) {
      return "meal/manage";
    }
    model.addAttribute("restaurants", access.restaurants(actor));
    model.addAttribute("activeSlots", active);
    model.addAttribute("futureSlots", slots.stream().filter(catalog::bookable).toList());
    model.addAttribute(
        "bookable", restaurant.enabled() && (catalog.serving(slot) || catalog.bookable(slot)));
    model.addAttribute("cards", catalog.cards(id, slot, false));
    var diners = access.bookingDiners(actor);
    Long selected =
        itemId == null && !diners.isEmpty() ? Long.valueOf(diners.getFirst().id()) : itemId;
    model.addAttribute("diners", diners);
    model.addAttribute(
        "diner",
        selected == null
            ? null
            : access.requireDiner(selected, Action.CREATE_SERVICE, actor, false));
    model.addAttribute("profilePhone", profiles.profile(actor).phone());
    return "meal/menu";
  }

  record BookingOption(long id, String label, BigDecimal price, boolean available) {}

  record BookingOptions(
      List<BookingOption> options,
      int maximum,
      Long remaining,
      String unavailable,
      String time,
      String timing,
      String pickupAddress,
      boolean similarBooking) {}

  private static String bookingTime(MealCatalog.Slot slot) {
    return slot.serviceDate() + " " + slot.startTime() + "–" + slot.endTime();
  }

  @GetMapping("/resident/meals/menu/{id}/booking-options")
  @ResponseBody
  BookingOptions bookingOptions(
      @PathVariable long id,
      @RequestParam long slotId,
      @RequestParam long dishId,
      @RequestParam(required = false) Long dinerId,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    var restaurant = access.available(id, actor);
    var slot = catalog.slot(id, slotId, false, false);
    if (dinerId != null)
      access.requireDiner(
          dinerId,
          com.community.portal.household.FamilyPermission.Action.CREATE_SERVICE,
          actor,
          false);
    var card =
        catalog.cards(id, slot, false).stream()
            .filter(entry -> entry.dish().id() == dishId)
            .findFirst()
            .orElseThrow(() -> MealAccess.notFound("找不到该餐厅的菜品。"));
    String timing =
        catalog.serving(slot) ? "IMMEDIATE" : catalog.bookable(slot) ? "SCHEDULED" : null;
    String unavailable =
        timing == null
            ? "所选时段已不可订。"
            : card.stopped() ? "所选时段已停止供应。" : card.soldOut() ? "所选时段已售罄。" : null;
    Long remaining = card.stock() == null ? null : card.stock().remaining();
    int maximum = remaining == null ? 99 : (int) Math.clamp(remaining, 0L, 99L);
    return new BookingOptions(
        card.options().stream()
            .map(
                option ->
                    new BookingOption(
                        option.id(),
                        option.portion() + " · " + option.texture(),
                        option.price(),
                        option.availability() == MealCatalog.Supply.AVAILABLE))
            .toList(),
        maximum,
        remaining,
        unavailable,
        bookingTime(slot),
        timing,
        restaurant.address(),
        dinerId != null && orders.hasSimilar(id, slotId, dinerId, actor));
  }

  record BookingQuote(
      UUID token,
      MealCheckout.Line line,
      String diner,
      String time,
      String address,
      String contact,
      String phone,
      String preferences,
      String restrictions) {}

  @PostMapping("/resident/meals/menu/{id}/booking-review")
  @ResponseBody
  BookingQuote bookingReview(
      @PathVariable long id,
      MealCheckout.Form form,
      @RequestParam long variantId,
      @RequestParam int quantity,
      @ModelAttribute("currentActor") Actor actor,
      HttpSession session) {
    if (form.bookingKind() == null) throw MealCatalog.invalid("请选择预约方式和时间。");
    var review =
        checkout.review(id, new MealCheckout.Request(form, Map.of(variantId, quantity)), actor);
    reviews(session).put(review);
    var preview = review.preview();
    var slot = preview.slot();
    return new BookingQuote(
        review.token(),
        preview.lines().getFirst(),
        preview.dinerName(),
        bookingTime(slot),
        preview.deliveryAddress() == null
            ? preview.restaurant().address()
            : preview.deliveryAddress(),
        preview.contactName(),
        preview.contactPhone(),
        preview.preferences(),
        preview.restrictions());
  }

  record BookingResult(long id, String orderPath) {}

  @PostMapping("/resident/meals/booking-reserve")
  @ResponseBody
  BookingResult bookingReserve(
      @RequestParam UUID token, @ModelAttribute("currentActor") Actor actor, HttpSession session) {
    var review = reviews(session).get(token);
    if (review == null || review.preview().bookingKind() == null) {
      throw MealCheckout.conflict("核对已失效，请重新核对预约信息。");
    }
    long id = checkout.reserve(review, actor);
    String path = "/resident/meals/orders";
    return new BookingResult(id, orders.visible(id, actor) ? path + "/" + id : path);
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
  String orderList(
      @ModelAttribute("orderFilter") MealWorkQueue.Filter filter,
      @ModelAttribute BusinessList.Request browse,
      @RequestParam(defaultValue = "false") boolean confirmOnly,
      @RequestParam(defaultValue = "false") boolean substitutionOnly,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    if (actor.role() == Role.RESTAURANT) {
      var page = queue.list(filter, browse, actor);
      model.addAttribute("businessPage", page);
      model.addAttribute("work", page.entries());
      model.addAttribute("restaurants", access.restaurants(actor));
      model.addAttribute("stages", MealWorkQueue.Stage.values());
      model.addAttribute("modes", MealMode.values());
      model.addAttribute("profilePhone", profiles.profile(actor).phone());
      return "meal/work-queue";
    }
    var page = orders.list(browse, actor, confirmOnly, substitutionOnly);
    model.addAttribute("substitutionOnly", substitutionOnly);
    model.addAttribute("confirmOnly", confirmOnly);
    model.addAttribute("businessPage", page);
    model.addAttribute("orders", page.entries());
    model.addAttribute("mealBase", base(actor));
    return "meal/orders";
  }

  @GetMapping({
    "/resident/meals/orders/{id}",
    "/staff/restaurant/meals/orders/{id}",
    "/staff/courier/meals/orders/{id}"
  })
  String order(
      @PathVariable long id,
      @ModelAttribute("orderFilter") MealWorkQueue.Filter filter,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    model.addAttribute("mealBase", base(actor));
    if (actor.role() == Role.COURIER) {
      var courier = orders.courier(id, actor);
      model.addAttribute("order", courier);
      model.addAttribute("progress", courier.progress());
      model.addAttribute(
          "workflowTone",
          com.community.portal.web.PortalView.classify("meal", courier.status().name()).css());
      markMealNotice(id, courier.status(), model);
      followUps(id, actor, model);
      return "meal/courier";
    }
    var detail = orders.detail(id, actor);
    model.addAttribute("detail", detail);
    var history = substitutions.history(id);
    model.addAttribute("substitutions", history);
    model.addAttribute("progress", MealProgress.order(detail, history, actor.role()));
    model.addAttribute(
        "workflowTone",
        com.community.portal.web.PortalView.classify("meal", detail.order().status().name()).css());
    markMealNotice(id, detail.order().status(), model);
    if (model.getAttribute("workflowSource") instanceof WorkflowNotices.Source source) {
      Long proposalId = source.item("meal:substitution-result:");
      history.stream()
          .filter(entry -> proposalId != null && entry.id() == proposalId)
          .findFirst()
          .ifPresent(
              entry -> {
                model.addAttribute(
                    "workflowProcessed", entry.decision() != MealSubstitutions.Decision.PENDING);
                model.addAttribute("workflowReference", "#meal-substitution-" + entry.id());
              });
    }
    if (actor.role() == Role.RESTAURANT) {
      model.addAttribute("candidates", substitutions.candidates(detail.order()));
      followUps(id, actor, model);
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
      @RequestParam(required = false) String listAfter,
      @ModelAttribute("orderFilter") MealWorkQueue.Filter filter,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    orders.advance(id, status, actor);
    if (listAfter != null && actor.role() == Role.RESTAURANT) {
      redirect.addFlashAttribute("notice", "已接单。");
      return "redirect:"
          + com.community.portal.web.ListContext.restaurantListBack(listAfter)
          + "#meal-order-"
          + id;
    }
    queueContext(filter, actor, redirect);
    return redirectOrder(actor, id);
  }

  @GetMapping({
    "/resident/meals/orders/{id}/substitutions/{proposal}",
    "/staff/restaurant/meals/orders/{id}/substitutions/{proposal}"
  })
  String substitution(
      @PathVariable long id,
      @PathVariable long proposal,
      @ModelAttribute("orderFilter") MealWorkQueue.Filter filter,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    var order = orders.authorized(id, actor, Action.VIEW_RECORD, false);
    var detail = substitutions.detail(id, proposal);
    model.addAttribute("order", order);
    model.addAttribute("proposal", detail);
    model.addAttribute("mealBase", base(actor));
    boolean pending = detail.history().decision() == MealSubstitutions.Decision.PENDING;
    boolean canDecide = actor.role() == Role.RESIDENT && pending && orders.canConfirm(order, actor);
    model.addAttribute("canDecide", canDecide);
    model.addAttribute(
        "acceptanceBlock", canDecide ? substitutions.acceptanceBlock(order, detail) : null);
    model.addAttribute(
        "canWithdraw", actor.role() == Role.RESTAURANT && substitutions.canWithdraw(order, detail));
    model.addAttribute("workflowProcessed", !pending);
    model.addAttribute(
        "progress", MealProgress.substitution(order, detail.history(), actor.role(), canDecide));
    return "meal/substitution";
  }

  private static void markMealNotice(long id, MealStatus status, Model model) {
    if (!(model.getAttribute("workflowSource") instanceof WorkflowNotices.Source source)
        || !source.matches("meal:" + id + ":")) return;
    var parts = source.key().split(":");
    boolean pickedUp =
        switch (status) {
          case PICKED_UP, IN_TRANSIT, DELIVERED, CONFIRMED, CANCELLED -> true;
          default -> false;
        };
    if (parts.length > 3
        && !parts[3].equals(status.name())
        && (!source.key().endsWith(":new") || pickedUp)) {
      model.addAttribute("workflowProcessed", true);
    }
  }

  @PostMapping("/staff/restaurant/meals/orders/{id}/substitutions")
  String propose(
      @PathVariable long id,
      @RequestParam String choice,
      @ModelAttribute("orderFilter") MealWorkQueue.Filter filter,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    if (!choice.matches("[0-9]{1,18}:[0-9]{1,18}")) {
      throw MealCatalog.invalid("请选择原菜和替代规格。");
    }
    String[] selected = choice.split(":");
    long proposal =
        substitutions.propose(id, Long.parseLong(selected[0]), Long.parseLong(selected[1]), actor);
    queueContext(filter, actor, redirect);
    return redirectOrder(actor, id) + "/substitutions/" + proposal;
  }

  @PostMapping("/staff/restaurant/meals/orders/{id}/substitutions/{proposal}/incident")
  String reportSubstitution(
      @PathVariable long id,
      @PathVariable long proposal,
      @RequestParam String description,
      @ModelAttribute("orderFilter") MealWorkQueue.Filter filter,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    orders.authorized(id, actor, Action.VIEW_RECORD, false);
    if (substitutions.detail(id, proposal).history().decision()
        == MealSubstitutions.Decision.ACCEPTED) {
      throw MealCheckout.conflict("已同意的提案无需按售罄待跟进上报。");
    }
    long incident = incidents.reportMealSubstitution(id, description, actor);
    queueContext(filter, actor, redirect);
    redirect.addFlashAttribute("notice", "已关联异常 " + incident + "，由社区跟进。");
    return redirectOrder(actor, id) + "/substitutions/" + proposal;
  }

  @PostMapping("/staff/restaurant/meals/orders/{id}/substitutions/{proposal}/withdraw")
  String withdraw(
      @PathVariable long id,
      @PathVariable long proposal,
      @RequestParam String reason,
      @ModelAttribute("orderFilter") MealWorkQueue.Filter filter,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    substitutions.withdraw(id, proposal, reason, actor);
    queueContext(filter, actor, redirect);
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
      @RequestParam(required = false) Long expectedCourier,
      @RequestParam(required = false) String reason,
      @ModelAttribute("orderFilter") MealWorkQueue.Filter filter,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    orders.assign(id, courierId, expectedCourier, reason, actor);
    queueContext(filter, actor, redirect);
    return redirectOrder(actor, id);
  }

  @PostMapping({
    "/staff/restaurant/meals/orders/{id}/follow-ups",
    "/staff/courier/meals/orders/{id}/follow-ups"
  })
  String report(
      @PathVariable long id,
      @RequestParam Category category,
      @RequestParam String description,
      @ModelAttribute("orderFilter") MealWorkQueue.Filter filter,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    long incident = incidents.reportMeal(id, category, description, actor);
    queueContext(filter, actor, redirect);
    redirect.addFlashAttribute("notice", "已关联异常 " + incident + "，由社区跟进。");
    return redirectOrder(actor, id) + "/follow-ups/" + incident;
  }

  @GetMapping({
    "/staff/restaurant/meals/orders/{id}/follow-ups/{incident}",
    "/staff/courier/meals/orders/{id}/follow-ups/{incident}"
  })
  String followUp(
      @PathVariable long id,
      @PathVariable long incident,
      @ModelAttribute("orderFilter") MealWorkQueue.Filter filter,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    var match =
        incidents.staffMealReferences(id, actor).stream()
            .filter(entry -> entry.id() == incident)
            .findFirst()
            .orElseThrow(() -> MealAccess.notFound("找不到该订单的异常记录。"));
    model.addAttribute("orderId", id);
    model.addAttribute("orderPath", base(actor) + "/orders/" + id);
    model.addAttribute("entry", match);
    return "meal/follow-up";
  }

  private void followUps(long id, Actor actor, Model model) {
    model.addAttribute("reportKinds", orders.reportKinds(id, actor, false));
    model.addAttribute("mealFollowUps", incidents.staffMealReferences(id, actor));
  }

  private void queueContext(MealWorkQueue.Filter filter, Actor actor, RedirectAttributes redirect) {
    if (actor.role() != Role.RESTAURANT) return;
    if (filter.stage() != null) redirect.addAttribute("stage", filter.stage());
    if (filter.date() != null) redirect.addAttribute("date", filter.date().toString());
    if (filter.restaurantId() != null) redirect.addAttribute("restaurantId", filter.restaurantId());
    if (filter.mode() != null) redirect.addAttribute("mode", filter.mode());
    if (filter.focus() != null) redirect.addAttribute("focus", filter.focus());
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
    return MealDishController.editUrl(restaurant, dish, slotId) + "#dish-variants";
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
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    long dish = catalog.setSupply(restaurant, slotId, variantId, supply, actor);
    redirect.addFlashAttribute("notice", "规格供应状态已保存。");
    return MealDishController.editUrl(restaurant, dish, slotId) + "#dish-supply";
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
      @RequestParam(defaultValue = "false") boolean thumb,
      @ModelAttribute("currentActor") Actor actor,
      org.springframework.web.context.request.WebRequest request) {
    var image = catalog.attachment(restaurant, dish, purpose, actor);
    if (thumb && purpose == MealCatalog.AssetPurpose.PHOTO) {
      return thumbnails.response(image.content(), image.mediaType(), request);
    }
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

  static Reviews reviews(HttpSession session) {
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

  static class Reviews {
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
