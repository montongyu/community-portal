package com.community.portal.meal;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import com.community.portal.web.BusinessList;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.core.io.Resource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/staff/meals")
public class MobileStaffMealController {
  private static final DateTimeFormatter DATE_TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

  private final MealOrders orders;
  private final MealAccess access;
  private final MealCatalog catalog;
  private final MealMenuOperations operations;
  private final ZoneId zone;

  MobileStaffMealController(
      MealOrders orders,
      MealAccess access,
      MealCatalog catalog,
      MealMenuOperations operations,
      ZoneId zone) {
    this.orders = orders;
    this.access = access;
    this.catalog = catalog;
    this.operations = operations;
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

  record MenuVariant(
      long id,
      String portion,
      String texture,
      BigDecimal price,
      BigDecimal variantPrice,
      boolean enabled,
      String supply,
      String supplyLabel) {}

  record MenuDish(
      long id,
      String name,
      String description,
      BigDecimal price,
      boolean enabled,
      boolean elderRecommended,
      boolean childRecommended,
      String ingredients,
      String proofNote,
      String elderNote,
      String childNote,
      boolean hasPhoto,
      boolean hasProof,
      boolean soldOut,
      Integer stockTotal,
      long stockBooked,
      Long stockRemaining,
      boolean stockStopped,
      List<MenuVariant> variants) {}

  record MenuSlot(long id, String date, String window, boolean open) {}

  record RestaurantMenu(
      long restaurantId,
      String name,
      String address,
      boolean enabled,
      Long activeSlotId,
      String activeSlotLabel,
      List<MenuSlot> slots,
      List<MenuDish> dishes) {}

  record MenuOverview(List<RestaurantMenu> restaurants) {}

  record CreateSlotInput(String serviceDate, String startTime, String endTime, Boolean open) {}

  record ToggleInput(boolean enable) {}

  record SupplyInput(long slotId, long variantId, MealCatalog.Supply supply) {}

  record StockInput(long slotId, Integer total, boolean stopped) {}

  record VariantInput(String portion, String texture, BigDecimal price) {}

  @GetMapping("/menu")
  MenuOverview menu(
      @RequestParam(required = false) Long slotId, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESTAURANT);
    var list =
        access.restaurants(actor).stream()
            .map(
                r -> {
                  var slots = catalog.slots(r.id());
                  Long targetSlot =
                      slotId != null && slots.stream().anyMatch(s -> s.id() == slotId)
                          ? slotId
                          : null;
                  var selected = catalog.selectedSlot(r.id(), slots, targetSlot);
                  var cards = catalog.cards(r.id(), selected, true);
                  return new RestaurantMenu(
                      r.id(),
                      r.name(),
                      r.address(),
                      r.enabled(),
                      selected == null ? null : selected.id(),
                      selected == null
                          ? ""
                          : selected.serviceDate()
                              + " "
                              + shortTime(selected.startTime())
                              + "–"
                              + shortTime(selected.endTime()),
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
                              c -> {
                                var d = c.dish();
                                var st = c.stock();
                                return new MenuDish(
                                    d.id(),
                                    d.name(),
                                    d.description() == null ? "" : d.description(),
                                    d.price(),
                                    d.enabled(),
                                    d.elderRecommended(),
                                    d.childRecommended(),
                                    d.ingredients() == null ? "" : d.ingredients(),
                                    d.proofNote() == null ? "" : d.proofNote(),
                                    d.elderNote() == null ? "" : d.elderNote(),
                                    d.childNote() == null ? "" : d.childNote(),
                                    d.hasPhoto(),
                                    d.hasProof(),
                                    c.soldOut(),
                                    st == null ? null : st.total(),
                                    st == null ? 0L : st.booked(),
                                    st == null ? null : st.remaining(),
                                    st != null && st.stopped(),
                                    c.options().stream()
                                        .map(
                                            o ->
                                                new MenuVariant(
                                                    o.id(),
                                                    o.portion(),
                                                    o.texture(),
                                                    o.price(),
                                                    o.variantPrice(),
                                                    o.enabled(),
                                                    o.supply().name(),
                                                    o.supply().label))
                                        .toList());
                              })
                          .toList());
                })
            .toList();
    return new MenuOverview(list);
  }

  @GetMapping("/menu/{restaurant}/dishes/{dish}/photo")
  ResponseEntity<Resource> dishPhoto(
      @PathVariable long restaurant,
      @PathVariable long dish,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESTAURANT);
    catalog.staff(restaurant, actor);
    return image(restaurant, dish, MealCatalog.AssetPurpose.PHOTO, actor);
  }

  @GetMapping("/menu/{restaurant}/dishes/{dish}/proof")
  ResponseEntity<Resource> dishProof(
      @PathVariable long restaurant,
      @PathVariable long dish,
      @ModelAttribute("currentActor") Actor actor) {
    catalog.staff(restaurant, actor);
    return image(restaurant, dish, MealCatalog.AssetPurpose.PROOF, actor);
  }

  private ResponseEntity<Resource> image(
      long restaurant, long dish, MealCatalog.AssetPurpose purpose, Actor actor) {
    var asset = catalog.attachment(restaurant, dish, purpose, actor);
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .contentType(MediaType.parseMediaType(asset.mediaType()))
        .body(asset.content());
  }

  @PostMapping(path = "/menu/{restaurant}/dishes", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  MenuOverview saveDish(
      @PathVariable long restaurant,
      @RequestParam(required = false) Long dishId,
      @RequestParam String name,
      @RequestParam(defaultValue = "") String description,
      @RequestParam BigDecimal price,
      @RequestParam String ingredients,
      @RequestParam String proofNote,
      @RequestParam String elderNote,
      @RequestParam String childNote,
      @RequestParam(defaultValue = "false") boolean elderRecommended,
      @RequestParam(defaultValue = "false") boolean childRecommended,
      @RequestParam(required = false) Long slotId,
      @RequestParam(required = false) Integer total,
      @RequestParam(defaultValue = "标准份") String portion,
      @RequestParam(defaultValue = "适中") String texture,
      @RequestParam(required = false) MultipartFile photo,
      @RequestParam(required = false) MultipartFile snapshot,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESTAURANT);
    var form =
        new MealCatalog.DishForm(
            name,
            description,
            price,
            ingredients,
            proofNote,
            elderNote,
            childNote,
            elderRecommended,
            childRecommended);
    var initial =
        dishId == null ? new MealCatalog.InitialSupply(slotId, total, portion, texture) : null;
    catalog.saveDish(restaurant, dishId, form, photo, snapshot, initial, actor);
    return menu(slotId, actor);
  }

  @PostMapping(
      path = "/menu/{restaurant}/dishes/{dish}/photo",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  MenuOverview uploadDishPhoto(
      @PathVariable long restaurant,
      @PathVariable long dish,
      @RequestParam(required = false) Long slotId,
      @RequestParam("photo") MultipartFile photo,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESTAURANT);
    catalog.upload(restaurant, dish, MealCatalog.AssetPurpose.PHOTO, photo, actor);
    return menu(slotId, actor);
  }

  @PostMapping("/menu/{restaurant}/dishes/{dish}/stock")
  MenuOverview saveStock(
      @PathVariable long restaurant,
      @PathVariable long dish,
      @RequestBody StockInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESTAURANT);
    if (input == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写库存设置。");
    }
    catalog.saveInventory(restaurant, dish, input.slotId(), input.total(), input.stopped(), actor);
    return menu(input.slotId(), actor);
  }

  @PostMapping("/menu/{restaurant}/dishes/{dish}/variants")
  MenuOverview addVariant(
      @PathVariable long restaurant,
      @PathVariable long dish,
      @RequestParam(required = false) Long slotId,
      @RequestBody VariantInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESTAURANT);
    if (input == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写规格信息。");
    }
    catalog.saveVariant(restaurant, dish, input.portion(), input.texture(), true, actor);
    return menu(slotId, actor);
  }

  @PostMapping("/menu/{restaurant}/dishes/{dish}/variants/{variant}")
  MenuOverview editVariant(
      @PathVariable long restaurant,
      @PathVariable long dish,
      @PathVariable long variant,
      @RequestParam(required = false) Long slotId,
      @RequestBody VariantInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESTAURANT);
    if (input == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写规格信息。");
    }
    catalog.editVariant(
        restaurant, dish, variant, input.portion(), input.texture(), input.price(), actor);
    return menu(slotId, actor);
  }

  @PostMapping("/menu/{restaurant}/slots")
  MenuOverview createSlot(
      @PathVariable long restaurant,
      @RequestBody CreateSlotInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESTAURANT);
    if (input == null
        || input.serviceDate() == null
        || input.startTime() == null
        || input.endTime() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写完整的供餐日期与起止时间。");
    }
    long created;
    try {
      var date = java.time.LocalDate.parse(input.serviceDate().trim());
      var start = java.time.LocalTime.parse(input.startTime().trim());
      var end = java.time.LocalTime.parse(input.endTime().trim());
      created =
          catalog.saveSlot(
              restaurant,
              new MealCatalog.SlotForm(date, start, end, input.open() == null || input.open()),
              actor);
    } catch (java.time.format.DateTimeParseException ex) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "日期或时间格式不正确，请使用 yyyy-MM-dd 与 HH:mm。");
    }
    return menu(created, actor);
  }

  @PostMapping("/menu/{restaurant}/slots/{slotId}/toggle")
  MenuOverview toggleSlot(
      @PathVariable long restaurant,
      @PathVariable long slotId,
      @RequestBody ToggleInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESTAURANT);
    var op =
        input != null && input.enable()
            ? MealMenuOperations.Operation.ENABLE
            : MealMenuOperations.Operation.DISABLE;
    operations.change(restaurant, MealMenuOperations.Kind.SLOT, slotId, op, actor);
    return menu(slotId, actor);
  }

  @PostMapping("/menu/{restaurant}/dishes/{dishId}/toggle")
  MenuOverview toggleDish(
      @PathVariable long restaurant,
      @PathVariable long dishId,
      @RequestParam(required = false) Long slotId,
      @RequestBody ToggleInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESTAURANT);
    var op =
        input != null && input.enable()
            ? MealMenuOperations.Operation.ENABLE
            : MealMenuOperations.Operation.DISABLE;
    operations.change(restaurant, MealMenuOperations.Kind.DISH, dishId, op, actor);
    return menu(slotId, actor);
  }

  @PostMapping("/menu/{restaurant}/supply")
  MenuOverview setSupply(
      @PathVariable long restaurant,
      @RequestBody SupplyInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESTAURANT);
    if (input == null || input.supply() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择供应状态。");
    }
    catalog.setSupply(restaurant, input.slotId(), input.variantId(), input.supply(), actor);
    return menu(input.slotId(), actor);
  }

  record OperationInput(MealMenuOperations.Operation operation) {}

  record MenuImpact(
      MealMenuOperations.Entry entry,
      int orders,
      int plans,
      int proposals,
      boolean referenced,
      List<MenuRelatedOrder> relatedOrders) {}

  record MenuRelatedOrder(long id, LocalDate date, String status) {}

  @GetMapping("/menu/{restaurant}/manage/{kind}/{id}")
  MenuImpact manage(
      @PathVariable long restaurant,
      @PathVariable MealMenuOperations.Kind kind,
      @PathVariable long id,
      @ModelAttribute("currentActor") Actor actor) {
    var entry = operations.entry(restaurant, kind, id, actor);
    var impact = operations.impact(restaurant, kind, id);
    return new MenuImpact(
        entry,
        impact.orders(),
        impact.plans(),
        impact.proposals(),
        impact.referenced(),
        operations.relatedOrders(restaurant, kind, id).stream()
            .map(
                order ->
                    new MenuRelatedOrder(
                        order.id(), order.serviceDate(), order.status().labelFor(order.mode())))
            .toList());
  }

  @PostMapping("/menu/{restaurant}/manage/{kind}/{id}")
  MenuOverview manageOperation(
      @PathVariable long restaurant,
      @PathVariable MealMenuOperations.Kind kind,
      @PathVariable long id,
      @RequestParam(required = false) Long slotId,
      @RequestBody OperationInput input,
      @ModelAttribute("currentActor") Actor actor) {
    if (input == null || input.operation() == null) {
      throw MealCatalog.invalid("请选择要执行的操作。");
    }
    operations.change(restaurant, kind, id, input.operation(), actor);
    return menu(
        kind == MealMenuOperations.Kind.SLOT
                && input.operation() == MealMenuOperations.Operation.DELETE
            ? null
            : slotId,
        actor);
  }

  record BatchSupplyInput(long variantId, List<Long> slots, MealCatalog.Supply supply) {}

  record BatchSlot(long id, String date, String window, boolean open, String supplyLabel) {}

  record BatchAvailability(List<BatchSlot> slots) {}

  @GetMapping("/menu/{restaurant}/dishes/{dish}/availability")
  BatchAvailability availability(
      @PathVariable long restaurant,
      @PathVariable long dish,
      @RequestParam long variantId,
      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
      @ModelAttribute("currentActor") Actor actor) {
    catalog.staff(restaurant, actor);
    catalog.requireDish(restaurant, dish);
    if (catalog.option(restaurant, 0, variantId, false).dishId() != dish) {
      throw MealCatalog.invalid("所选规格不属于这道菜。");
    }
    return new BatchAvailability(
        operations.availability(restaurant, variantId, from, to).stream()
            .map(
                slot ->
                    new BatchSlot(
                        slot.id(),
                        slot.serviceDate().toString(),
                        shortTime(slot.startTime()) + "–" + shortTime(slot.endTime()),
                        slot.open(),
                        slot.supply().label))
            .toList());
  }

  @PostMapping("/menu/{restaurant}/dishes/{dish}/availability")
  MenuOverview setBatchSupply(
      @PathVariable long restaurant,
      @PathVariable long dish,
      @RequestParam(required = false) Long slotId,
      @RequestBody BatchSupplyInput input,
      @ModelAttribute("currentActor") Actor actor) {
    if (input == null || input.supply() == null) {
      throw MealCatalog.invalid("请选择供应状态。");
    }
    if (input.slots() != null && input.slots().stream().anyMatch(java.util.Objects::isNull)) {
      throw MealCatalog.invalid("请选择有效的供餐时段。");
    }
    operations.supply(restaurant, dish, input.variantId(), input.slots(), input.supply(), actor);
    return menu(slotId, actor);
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
