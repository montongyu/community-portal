package com.community.portal.meal;

import com.community.portal.household.FamilyPermission.Action;
import com.community.portal.identity.AccountProfiles;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import com.community.portal.web.BusinessList;
import com.community.portal.web.ImageThumbnails;
import jakarta.servlet.http.HttpSession;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.WebRequest;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/meals")
public class MobileMealController {
  private final MealAccess access;
  private final MealCatalog catalog;
  private final MealCheckout checkout;
  private final MealOrders orders;
  private final AccountProfiles profiles;
  private final ImageThumbnails thumbnails;
  private final ZoneId zone;

  MobileMealController(
      MealAccess access,
      MealCatalog catalog,
      MealCheckout checkout,
      MealOrders orders,
      AccountProfiles profiles,
      ImageThumbnails thumbnails,
      ZoneId zone) {
    this.access = access;
    this.catalog = catalog;
    this.checkout = checkout;
    this.orders = orders;
    this.profiles = profiles;
    this.thumbnails = thumbnails;
    this.zone = zone;
  }

  record Choices(
      List<MealAccess.Restaurant> restaurants,
      List<MealAccess.DinerOption> diners,
      String accountName,
      String accountPhone) {}

  record Diner(
      long id,
      String name,
      String preferences,
      String restrictions,
      String address,
      String contact) {}

  record Slot(long id, String time, String timing) {}

  record Option(
      long id,
      String portion,
      String texture,
      BigDecimal price,
      String supply,
      boolean available) {}

  record Dish(
      long id,
      String name,
      String description,
      BigDecimal price,
      String ingredients,
      boolean elderRecommended,
      String elderNote,
      boolean childRecommended,
      String childNote,
      boolean hasPhoto,
      boolean hasProof,
      String proofNote,
      boolean soldOut,
      String unavailable,
      Long remaining,
      List<Option> options) {}

  record Menu(
      MealAccess.Restaurant restaurant,
      List<Slot> slots,
      Long selectedSlot,
      boolean similarBooking,
      List<Dish> dishes) {}

  record ReviewInput(
      Long itemId,
      Long slotId,
      MealMode mode,
      MealBooking bookingKind,
      String contactName,
      String contactPhone,
      String deliveryAddress,
      Map<Long, Integer> quantities) {}

  record Line(
      String dishName,
      String ingredients,
      String portion,
      String texture,
      BigDecimal unitPrice,
      int quantity,
      BigDecimal total) {
    static Line from(MealCheckout.Line row) {
      return new Line(
          row.dishName(),
          row.ingredients(),
          row.portion(),
          row.texture(),
          row.unitPrice(),
          row.quantity(),
          row.total());
    }
  }

  record Quote(
      UUID token,
      String diner,
      String restaurant,
      String time,
      String modeLabel,
      String timingLabel,
      String address,
      String contact,
      String phone,
      String preferences,
      String restrictions,
      List<Line> lines,
      BigDecimal total,
      boolean similarBooking) {}

  record ReserveInput(UUID token) {}

  record Reservation(long id, boolean canView) {}

  record Summary(
      long id,
      String name,
      String modeLabel,
      String statusLabel,
      String time,
      String dishes,
      boolean canConfirm) {}

  record Page(List<Summary> entries, int page, int lastPage) {}

  record Event(String statusLabel, String operator, String note, OffsetDateTime occurredAt) {}

  record Detail(
      long id,
      String restaurant,
      String time,
      String modeLabel,
      String timingLabel,
      String statusLabel,
      String diner,
      String preferences,
      String restrictions,
      String address,
      String contact,
      String phone,
      List<Line> lines,
      BigDecimal total,
      List<Event> events,
      boolean canConfirm) {}

  @GetMapping
  Choices choices(@ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return new Choices(
        access.restaurants(actor),
        access.bookingDiners(actor),
        actor.displayName(),
        profiles.profile(actor).phone());
  }

  @GetMapping("/diners/{id}")
  Diner diner(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    var record = access.requireDiner(id, Action.CREATE_SERVICE, actor, false);
    return new Diner(
        id,
        record.name(),
        record.preferences(),
        record.restrictions(),
        record.address(),
        record.contact());
  }

  @GetMapping("/restaurants/{id}/menu")
  Menu menu(
      @PathVariable long id,
      @RequestParam(required = false) Long slotId,
      @RequestParam(required = false) Long dinerId,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    var restaurant = access.available(id, actor);
    if (dinerId != null) access.requireDiner(dinerId, Action.CREATE_SERVICE, actor, false);
    var slots = catalog.slots(id).stream().filter(slot -> timing(slot) != null).toList();
    var selected =
        slotId == null
            ? slots.stream().findFirst().orElse(null)
            : catalog.slot(id, slotId, false, false);
    var dishes =
        selected == null
            ? List.<Dish>of()
            : catalog.cards(id, selected, false).stream()
                .map(
                    card ->
                        new Dish(
                            card.dish().id(),
                            card.dish().name(),
                            card.dish().description(),
                            card.dish().price(),
                            card.dish().ingredients(),
                            card.dish().elderRecommended(),
                            card.dish().elderNote(),
                            card.dish().childRecommended(),
                            card.dish().childNote(),
                            card.dish().hasPhoto(),
                            card.dish().hasProof(),
                            card.dish().proofNote(),
                            timing(selected) != null && card.soldOut(),
                            timing(selected) == null
                                ? "所选时段已不可订。"
                                : card.stopped()
                                    ? "所选时段已停止供应。"
                                    : card.soldOut() ? "所选时段已售罄。" : null,
                            card.stock() == null ? null : card.stock().remaining(),
                            card.options().stream()
                                .map(
                                    option ->
                                        new Option(
                                            option.id(),
                                            option.portion(),
                                            option.texture(),
                                            option.price(),
                                            option.availability().label,
                                            option.availability() == MealCatalog.Supply.AVAILABLE))
                                .toList()))
                .toList();
    return new Menu(
        restaurant,
        slots.stream().map(slot -> new Slot(slot.id(), time(slot), timing(slot))).toList(),
        selected == null ? null : selected.id(),
        selected != null && dinerId != null && orders.hasSimilar(id, selected.id(), dinerId, actor),
        dishes);
  }

  @GetMapping("/restaurants/{restaurant}/dishes/{dish}/photo")
  ResponseEntity<Resource> photo(
      @PathVariable long restaurant,
      @PathVariable long dish,
      @ModelAttribute("currentActor") Actor actor,
      WebRequest request) {
    actor.requireRole(Role.RESIDENT);
    var image = catalog.attachment(restaurant, dish, MealCatalog.AssetPurpose.PHOTO, actor);
    return thumbnails.response(image.content(), image.mediaType(), request);
  }

  @GetMapping("/restaurants/{restaurant}/dishes/{dish}/proof")
  ResponseEntity<Resource> proof(
      @PathVariable long restaurant,
      @PathVariable long dish,
      @ModelAttribute("currentActor") Actor actor,
      WebRequest request) {
    actor.requireRole(Role.RESIDENT);
    var image = catalog.attachment(restaurant, dish, MealCatalog.AssetPurpose.PROOF, actor);
    return thumbnails.response(image.content(), image.mediaType(), request);
  }

  @PostMapping("/restaurants/{id}/review")
  Quote review(
      @PathVariable long id,
      @RequestBody ReviewInput input,
      @ModelAttribute("currentActor") Actor actor,
      HttpSession session) {
    if (input.itemId() == null
        || input.slotId() == null
        || input.mode() == null
        || input.quantities() == null
        || input.quantities().values().stream().anyMatch(Objects::isNull)) {
      throw MealCatalog.invalid("请选择就餐人、时段、就餐方式及菜品数量。");
    }
    var form =
        new MealCheckout.Form(
            input.itemId(),
            input.slotId(),
            input.mode(),
            input.contactName(),
            input.contactPhone(),
            input.deliveryAddress(),
            input.bookingKind());
    var review = checkout.review(id, new MealCheckout.Request(form, input.quantities()), actor);
    MealController.reviews(session).put(review);
    var view = review.preview();
    return new Quote(
        review.token(),
        view.dinerName(),
        view.restaurant().name(),
        time(view.slot()),
        view.bookingKind() == null ? view.mode().label : view.bookingKind().fulfillmentLabel(),
        view.bookingKind() == null ? "" : view.bookingKind().label,
        view.deliveryAddress() == null ? view.restaurant().address() : view.deliveryAddress(),
        view.contactName(),
        view.contactPhone(),
        view.preferences(),
        view.restrictions(),
        view.lines().stream().map(Line::from).toList(),
        view.total(),
        orders.hasSimilar(id, view.slot().id(), view.dinerId(), actor));
  }

  @PostMapping("/reserve")
  @ResponseStatus(HttpStatus.CREATED)
  Reservation reserve(
      @RequestBody ReserveInput input,
      @ModelAttribute("currentActor") Actor actor,
      HttpSession session) {
    actor.requireRole(Role.RESIDENT);
    long id = checkout.reserve(MealController.reviews(session).get(input.token()), actor);
    return new Reservation(id, orders.visible(id, actor));
  }

  @GetMapping("/orders")
  Page list(
      @RequestParam(defaultValue = "1") int page, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    var data =
        orders.list(
            new BusinessList.Request(null, null, null, null, BusinessList.Sort.NEWEST, page, 20),
            actor);
    return new Page(
        data.entries().stream()
            .map(
                row ->
                    new Summary(
                        row.id(),
                        row.restaurantName(),
                        row.fulfillmentLabel(),
                        row.status().labelFor(row.mode()),
                        row.serviceDate() + " " + row.startTime() + "–" + row.endTime(),
                        row.dishNames(),
                        row.canConfirm()))
            .toList(),
        data.page(),
        data.lastPage());
  }

  @GetMapping("/orders/{id}")
  Detail detail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    var detail = orders.detail(id, actor);
    var order = detail.order();
    return new Detail(
        id,
        order.restaurantName(),
        order.serviceDate() + " " + order.startTime() + "–" + order.endTime(),
        order.fulfillmentLabel(),
        order.bookingKind() == null ? "" : order.bookingKind().label,
        order.status().labelFor(order.mode()),
        order.dinerName(),
        order.preferences(),
        order.restrictions(),
        order.deliveryAddress() == null ? order.restaurantAddress() : order.deliveryAddress(),
        order.contactName(),
        order.contactPhone(),
        detail.lines().stream().map(Line::from).toList(),
        detail.total(),
        detail.events().stream()
            .map(
                event ->
                    new Event(
                        event.status().labelFor(order.mode()),
                        event.actorName(),
                        event.note(),
                        event.occurredAt().atZoneSameInstant(zone).toOffsetDateTime()))
            .toList(),
        detail.next() == MealStatus.CONFIRMED);
  }

  @PostMapping("/orders/{id}/confirm")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void confirm(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    orders.advance(id, MealStatus.CONFIRMED, actor);
  }

  private String timing(MealCatalog.Slot slot) {
    return catalog.serving(slot) ? "IMMEDIATE" : catalog.bookable(slot) ? "SCHEDULED" : null;
  }

  private static String time(MealCatalog.Slot slot) {
    return slot.serviceDate() + " " + slot.startTime() + "–" + slot.endTime();
  }
}
