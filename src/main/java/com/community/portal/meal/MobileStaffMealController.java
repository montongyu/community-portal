package com.community.portal.meal;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import com.community.portal.web.BusinessList;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/staff/meals")
public class MobileStaffMealController {
  private static final DateTimeFormatter DATE_TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

  private final MealOrders orders;
  private final MealAccess access;
  private final MealCatalog catalog;
  private final ZoneId zone;

  MobileStaffMealController(
      MealOrders orders, MealAccess access, MealCatalog catalog, ZoneId zone) {
    this.orders = orders;
    this.access = access;
    this.catalog = catalog;
    this.zone = zone;
  }

  record Summary(
      long id,
      String restaurantName,
      String time,
      String modeLabel,
      String status,
      String statusLabel,
      String dishes) {}

  record Page(List<Summary> entries, int page, int lastPage) {}

  record Line(String dishName, String portion, String texture, int quantity, BigDecimal total) {}

  record Event(String statusLabel, String actorName, String occurredAt, String note) {}

  record CourierOption(long id, String name) {}

  record OrderDetail(
      long id,
      String restaurantName,
      String restaurantAddress,
      String time,
      String modeLabel,
      String status,
      String statusLabel,
      String nextStatus,
      String nextLabel,
      String dinerName,
      String preferences,
      String restrictions,
      String deliveryAddress,
      String contactName,
      String contactPhone,
      BigDecimal total,
      String preparationBlock,
      List<CourierOption> couriers,
      List<Line> lines,
      List<Event> events) {}

  record AdvanceInput(MealStatus status) {}

  record AssignInput(Long courierId) {}

  @GetMapping("/orders")
  Page list(
      @RequestParam(defaultValue = "1") int page, @ModelAttribute("currentActor") Actor actor) {
    requireMealStaff(actor);
    var result =
        orders.list(
            new BusinessList.Request(null, null, null, null, BusinessList.Sort.DEFAULT, page, 20),
            actor);
    var rows =
        result.entries().stream()
            .map(
                s ->
                    new Summary(
                        s.id(),
                        s.restaurantName(),
                        s.serviceDate()
                            + " "
                            + shortTime(s.startTime())
                            + "–"
                            + shortTime(s.endTime()),
                        s.fulfillmentLabel(),
                        s.status().name(),
                        s.status().label,
                        s.dishNames() == null ? "" : s.dishNames()))
            .toList();
    return new Page(rows, result.page(), result.lastPage());
  }

  @GetMapping("/orders/{id}")
  OrderDetail detail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    requireMealStaff(actor);
    return loadDetail(id, actor);
  }

  @PostMapping("/orders/{id}/advance")
  OrderDetail advance(
      @PathVariable long id,
      @RequestBody AdvanceInput input,
      @ModelAttribute("currentActor") Actor actor) {
    requireMealStaff(actor);
    if (input == null || input.status() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请提供目标状态。");
    }
    orders.advance(id, input.status(), actor);
    return loadDetail(id, actor);
  }

  @PostMapping("/orders/{id}/assign")
  OrderDetail assign(
      @PathVariable long id,
      @RequestBody AssignInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESTAURANT);
    if (input == null || input.courierId() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择配送员。");
    }
    orders.assign(id, input.courierId(), null, null, actor);
    return loadDetail(id, actor);
  }

  private OrderDetail loadDetail(long id, Actor actor) {
    if (actor.role() == Role.COURIER) {
      var c = orders.courier(id, actor);
      return new OrderDetail(
          c.id(),
          c.restaurantName(),
          c.restaurantAddress(),
          c.serviceDate() + " " + shortTime(c.startTime()) + "–" + shortTime(c.endTime()),
          "配送",
          c.status().name(),
          c.status().label,
          c.next() == null ? null : c.next().name(),
          c.next() == null ? null : c.next().label,
          null,
          null,
          null,
          c.deliveryAddress(),
          c.contactName(),
          c.contactPhone(),
          null,
          null,
          List.of(),
          List.of(),
          List.of());
    }
    var d = orders.detail(id, actor);
    var o = d.order();
    return new OrderDetail(
        o.id(),
        o.restaurantName(),
        o.restaurantAddress(),
        o.serviceDate() + " " + shortTime(o.startTime()) + "–" + shortTime(o.endTime()),
        o.fulfillmentLabel(),
        o.status().name(),
        o.status().label,
        d.next() == null ? null : d.next().name(),
        d.next() == null ? null : d.next().label,
        o.dinerName(),
        o.preferences(),
        o.restrictions(),
        o.deliveryAddress(),
        o.contactName(),
        o.contactPhone(),
        d.total(),
        d.preparationBlock(),
        d.couriers().stream().map(c -> new CourierOption(c.id(), c.displayName())).toList(),
        d.lines().stream()
            .map(l -> new Line(l.dishName(), l.portion(), l.texture(), l.quantity(), l.total()))
            .toList(),
        d.events().stream()
            .map(e -> new Event(e.status().label, e.actorName(), format(e.occurredAt()), e.note()))
            .toList());
  }

  record MenuDish(
      long id,
      String name,
      BigDecimal price,
      boolean enabled,
      boolean elderRecommended,
      boolean childRecommended,
      String ingredients) {}

  record MenuSlot(long id, String date, String window, boolean open) {}

  record RestaurantMenu(
      long restaurantId,
      String name,
      String address,
      List<MenuSlot> slots,
      List<MenuDish> dishes) {}

  record MenuOverview(List<RestaurantMenu> restaurants) {}

  @GetMapping("/menu")
  MenuOverview menu(@ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESTAURANT);
    var list =
        access.restaurants(actor).stream()
            .map(
                r -> {
                  var slots = catalog.slots(r.id());
                  var selected = catalog.selectedSlot(r.id(), slots, null);
                  var cards = catalog.cards(r.id(), selected, true);
                  return new RestaurantMenu(
                      r.id(),
                      r.name(),
                      r.address(),
                      slots.stream()
                          .map(
                              s ->
                                  new MenuSlot(
                                      s.id(),
                                      s.serviceDate().toString(),
                                      shortTime(s.startTime()) + "–" + shortTime(s.endTime()),
                                      s.open()))
                          .toList(),
                      cards.stream()
                          .map(
                              c ->
                                  new MenuDish(
                                      c.dish().id(),
                                      c.dish().name(),
                                      c.dish().price(),
                                      c.dish().enabled(),
                                      c.dish().elderRecommended(),
                                      c.dish().childRecommended(),
                                      c.dish().ingredients() == null ? "" : c.dish().ingredients()))
                          .toList());
                })
            .toList();
    return new MenuOverview(list);
  }

  private static void requireMealStaff(Actor actor) {
    if (actor.role() != Role.RESTAURANT && actor.role() != Role.COURIER) {
      throw new AccessDeniedException("当前角色无权办理助餐履约。");
    }
  }

  private static String shortTime(java.time.LocalTime time) {
    return time == null ? "" : time.toString().substring(0, Math.min(5, time.toString().length()));
  }

  private String format(OffsetDateTime value) {
    return value == null ? null : DATE_TIME.format(value.atZoneSameInstant(zone));
  }
}
