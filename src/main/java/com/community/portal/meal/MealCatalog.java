package com.community.portal.meal;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.FormText;
import com.community.portal.web.ImageStorage;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.springframework.core.io.Resource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class MealCatalog {
  private static final String DISHES =
      """
      SELECT d.id, d.name, d.description, d.price, d.ingredients, d.proof_note, d.elder_note, d.child_note,
        d.elder_recommended, d.child_recommended, d.enabled,
        EXISTS (SELECT 1 FROM meal_asset a WHERE a.dish_id = d.id AND a.purpose = 'PHOTO') AS has_photo,
        EXISTS (SELECT 1 FROM meal_asset a WHERE a.dish_id = d.id AND a.purpose = 'PROOF') AS has_proof
      FROM meal_dish d WHERE d.restaurant_id = :restaurant
      """;
  private static final String OPTIONS =
      """
      SELECT v.id, d.id AS dish_id, d.name AS dish_name, d.ingredients, COALESCE(v.price,d.price) AS price, v.price AS variant_price,
        v.portion, v.texture, v.enabled, d.enabled AS dish_enabled,
        COALESCE(s.status, 'UNAVAILABLE') AS supply
      FROM meal_dish d JOIN meal_variant v ON v.dish_id = d.id
      LEFT JOIN meal_supply s ON s.variant_id = v.id AND s.slot_id = :slot
      WHERE d.restaurant_id = :restaurant
      """;

  public enum Supply {
    AVAILABLE("可订"),
    SOLD_OUT("售罄"),
    UNAVAILABLE("不可供");

    public final String label;

    Supply(String label) {
      this.label = label;
    }
  }

  public enum AssetPurpose {
    PHOTO,
    PROOF
  }

  public record Slot(
      long id, LocalDate serviceDate, LocalTime startTime, LocalTime endTime, boolean open) {
    boolean bookable(LocalDateTime now) {
      return open && serviceDate.atTime(startTime).isAfter(now);
    }

    boolean serving(LocalDateTime now) {
      return open
          && !now.isBefore(serviceDate.atTime(startTime))
          && now.isBefore(serviceDate.atTime(endTime));
    }
  }

  public record Dish(
      long id,
      String name,
      String description,
      BigDecimal price,
      String ingredients,
      String proofNote,
      String elderNote,
      String childNote,
      boolean elderRecommended,
      boolean childRecommended,
      boolean enabled,
      boolean hasPhoto,
      boolean hasProof) {}

  public record Option(
      long id,
      long dishId,
      String dishName,
      String ingredients,
      BigDecimal price,
      BigDecimal variantPrice,
      String portion,
      String texture,
      boolean enabled,
      boolean dishEnabled,
      Supply supply) {
    public Supply availability() {
      return enabled && dishEnabled ? supply : Supply.UNAVAILABLE;
    }
  }

  public record Card(Dish dish, List<Option> options, MealInventory.Stock stock) {
    public boolean stopped() {
      return stock != null && stock.stopped();
    }

    public boolean soldOut() {
      return !stopped()
          && (stock != null && stock.soldOut()
              || options.stream().anyMatch(o -> o.availability() == Supply.SOLD_OUT)
                  && options.stream().noneMatch(o -> o.availability() == Supply.AVAILABLE));
    }
  }

  public record InitialSupply(Long slotId, Integer total, String portion, String texture) {}

  public record Asset(UUID storageKey, String mediaType) {}

  public record Attachment(Resource content, String mediaType) {}

  public record DishForm(
      String name,
      String description,
      BigDecimal price,
      String ingredients,
      String proofNote,
      String elderNote,
      String childNote,
      Boolean elderRecommended,
      Boolean childRecommended) {}

  public record SlotForm(
      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate serviceDate,
      @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) LocalTime startTime,
      @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) LocalTime endTime,
      boolean open) {}

  private final JdbcClient jdbc;
  private final MealAccess access;
  private final ImageStorage storage;
  private final ZoneId zone;
  private final MealInventory inventory;

  public MealCatalog(
      JdbcClient jdbc,
      MealAccess access,
      ImageStorage storage,
      ZoneId zone,
      MealInventory inventory) {
    this.jdbc = jdbc;
    this.access = access;
    this.storage = storage;
    this.zone = zone;
    this.inventory = inventory;
  }

  List<Slot> slots(long restaurant) {
    return jdbc.sql(
            """
        SELECT id, service_date, start_time, end_time, is_open AS open FROM meal_slot
        WHERE restaurant_id = :restaurant AND service_date >= :today
        ORDER BY service_date, start_time, id
        """)
        .param("restaurant", restaurant)
        .param("today", LocalDate.now(zone))
        .query(Slot.class)
        .list();
  }

  Slot selectedSlot(long restaurant, List<Slot> slots, Long slotId) {
    return slotId == null
        ? slots.stream()
            .filter(this::bookable)
            .findFirst()
            .orElse(slots.isEmpty() ? null : slots.getFirst())
        : slot(restaurant, slotId, false, false);
  }

  Slot slot(long restaurant, long id, boolean writeLock, boolean readLock) {
    String lock = writeLock ? " FOR UPDATE" : readLock ? " FOR SHARE" : "";
    return jdbc.sql(
            """
        SELECT id, service_date, start_time, end_time, is_open AS open FROM meal_slot
        WHERE restaurant_id = :restaurant AND id = :slot
        """
                + lock)
        .param("restaurant", restaurant)
        .param("slot", id)
        .query(Slot.class)
        .optional()
        .orElseThrow(() -> invalid("请选择该餐厅的有效服务日期和时段。"));
  }

  boolean bookable(Slot slot) {
    return slot != null && slot.bookable(LocalDateTime.now(zone));
  }

  boolean serving(Slot slot) {
    return slot != null && slot.serving(LocalDateTime.now(zone));
  }

  List<Card> cards(long restaurant, Slot slot, boolean staff) {
    var stock =
        slot == null
            ? java.util.Map.<Long, MealInventory.Stock>of()
            : inventory.forMenu(restaurant, slot.id());
    var options =
        jdbc
            .sql(OPTIONS + " ORDER BY v.id")
            .param("restaurant", restaurant)
            .param("slot", slot == null ? 0L : slot.id())
            .query(Option.class)
            .list()
            .stream()
            .collect(java.util.stream.Collectors.groupingBy(Option::dishId));
    return jdbc
        .sql(DISHES + (staff ? "" : " AND d.enabled") + " ORDER BY d.id")
        .param("restaurant", restaurant)
        .query(Dish.class)
        .list()
        .stream()
        .map(d -> new Card(d, options.getOrDefault(d.id(), List.of()), stock.get(d.id())))
        .toList();
  }

  Option option(long restaurant, long slot, long variant, boolean lock) {
    return jdbc.sql(OPTIONS + " AND v.id = :variant" + (lock ? " FOR SHARE OF d, v" : ""))
        .param("restaurant", restaurant)
        .param("slot", slot)
        .param("variant", variant)
        .query(Option.class)
        .optional()
        .orElseThrow(() -> invalid("菜品规格已失效，请重新选择。"));
  }

  @Transactional
  public long saveDish(
      long restaurant,
      Long dish,
      DishForm form,
      MultipartFile photo,
      MultipartFile snapshot,
      InitialSupply initial,
      Actor actor) {
    staff(restaurant, actor);
    if (dish == null && (photo == null || photo.isEmpty())) {
      throw invalid("新增菜品必须上传菜品图片。");
    }
    String name = FormText.required(form.name(), "菜名", 120);
    BigDecimal price = validatePrice(form.price());
    lockMenu(restaurant, true);
    staff(restaurant, actor);
    if (dish == null) {
      if (initial.slotId() == null || initial.total() == null) {
        throw invalid("新增菜品时请选择服务时段并填写总供应数量。");
      }
      slot(restaurant, initial.slotId(), false, true);
    }
    if (jdbc.sql(
            """
        SELECT id FROM meal_dish WHERE restaurant_id = :restaurant AND name = :name
        """)
        .param("restaurant", restaurant)
        .param("name", name)
        .query(Long.class)
        .optional()
        .filter(existing -> !existing.equals(dish))
        .isPresent()) {
      throw invalid("同一餐厅已有这个名称的菜品。");
    }
    String sql =
        dish == null
            ? """
        INSERT INTO meal_dish (restaurant_id, name, description, price, ingredients, proof_note, elder_note,
          child_note, elder_recommended, child_recommended)
        VALUES (:restaurant, :name, :description, :price, :ingredients, :proof, :elder, :child, :recommendElder, :recommendChild)
        RETURNING id
        """
            : """
        UPDATE meal_dish SET name = :name, description = :description, price = :price, ingredients = :ingredients,
          proof_note = :proof, elder_note = :elder, child_note = :child,
          elder_recommended = :recommendElder, child_recommended = :recommendChild
        WHERE id = :dish AND restaurant_id = :restaurant
        RETURNING id
        """;
    var statement =
        jdbc.sql(sql)
            .param("restaurant", restaurant)
            .param("name", name)
            .param("description", FormText.optional(form.description(), "菜品介绍", 600))
            .param("price", price)
            .param("ingredients", FormText.required(form.ingredients(), "主要食材", 500))
            .param("proof", FormText.required(form.proofNote(), "食材证明说明", 500))
            .param("elder", FormText.required(form.elderNote(), "老人适用说明", 350))
            .param("child", FormText.required(form.childNote(), "儿童适用说明", 350))
            .param("recommendElder", Boolean.TRUE.equals(form.elderRecommended()))
            .param("recommendChild", Boolean.TRUE.equals(form.childRecommended()));
    if (dish != null) {
      statement.param("dish", dish);
    }
    long saved =
        statement.query(Long.class).optional().orElseThrow(() -> MealAccess.notFound("未找到该餐厅的菜品。"));
    if (photo != null && !photo.isEmpty())
      storeAsset(saved, AssetPurpose.PHOTO, storage.save(photo));
    if (snapshot != null && !snapshot.isEmpty())
      storeAsset(saved, AssetPurpose.PROOF, storage.save(snapshot));
    if (dish == null) {
      long variant = insertVariant(saved, initial.portion(), initial.texture(), true);
      inventory.save(restaurant, saved, initial.slotId(), initial.total(), false);
      writeSupply(initial.slotId(), variant, Supply.AVAILABLE);
    }
    return saved;
  }

  @Transactional
  public void saveVariant(
      long restaurant, long dish, String portion, String texture, boolean enabled, Actor actor) {
    staff(restaurant, actor);
    lockMenu(restaurant, true);
    staff(restaurant, actor);
    requireDish(restaurant, dish);
    insertVariant(dish, portion, texture, enabled);
  }

  private long insertVariant(long dish, String portion, String texture, boolean enabled) {
    return jdbc.sql(
            """
        INSERT INTO meal_variant (dish_id, portion, texture, enabled)
        VALUES (:dish, :portion, :texture, :enabled)
        ON CONFLICT (dish_id, portion, texture) DO NOTHING RETURNING id
        """)
        .param("dish", dish)
        .param("portion", FormText.required(portion, "规格", 80))
        .param("texture", FormText.required(texture, "软硬程度", 80))
        .param("enabled", enabled)
        .query(Long.class)
        .optional()
        .orElseThrow(() -> MealCheckout.conflict("该规格已存在，请编辑现有规格。"));
  }

  @Transactional
  public void editVariant(
      long restaurant,
      long dish,
      long variant,
      String portion,
      String texture,
      BigDecimal price,
      Actor actor) {
    staff(restaurant, actor);
    lockMenu(restaurant, true);
    staff(restaurant, actor);
    if (option(restaurant, 0, variant, false).dishId() != dish) {
      throw MealAccess.notFound("未找到该菜品的规格。");
    }
    String size = FormText.required(portion, "规格", 80);
    String consistency = FormText.required(texture, "口感", 80);
    if (jdbc.sql(
            """
        SELECT EXISTS (SELECT 1 FROM meal_variant WHERE dish_id=:dish AND id<>:id
          AND portion=:portion AND texture=:texture)
        """)
        .param("dish", dish)
        .param("id", variant)
        .param("portion", size)
        .param("texture", consistency)
        .query(Boolean.class)
        .single()) {
      throw invalid("该规格和口感组合已存在。");
    }
    jdbc.sql(
            "UPDATE meal_variant SET portion=:portion, texture=:texture, price=:price WHERE id=:id")
        .param("id", variant)
        .param("portion", size)
        .param("texture", consistency)
        .param("price", price == null ? null : validatePrice(price), java.sql.Types.NUMERIC)
        .update();
  }

  @Transactional
  public void saveInventory(
      long restaurant, long dish, long slot, Integer total, boolean stopped, Actor actor) {
    staff(restaurant, actor);
    lockMenu(restaurant, true);
    staff(restaurant, actor);
    requireDish(restaurant, dish);
    slot(restaurant, slot, false, true);
    if (total == null) inventory.setStopped(restaurant, dish, slot, stopped);
    else inventory.save(restaurant, dish, slot, total, stopped);
  }

  private static BigDecimal validatePrice(BigDecimal price) {
    if (price == null
        || price.signum() < 0
        || price.compareTo(new BigDecimal("99999999.99")) > 0
        || price.stripTrailingZeros().scale() > 2) {
      throw invalid("价格须为非负金额，最多两位小数。");
    }
    return price;
  }

  @Transactional
  public long saveSlot(long restaurant, SlotForm form, Actor actor) {
    staff(restaurant, actor);
    lockMenu(restaurant, true);
    staff(restaurant, actor);
    if (form.serviceDate() == null
        || form.startTime() == null
        || form.endTime() == null
        || !form.startTime().isBefore(form.endTime())
        || form.serviceDate().isBefore(LocalDate.now(zone))) {
      throw invalid("请选择今天或之后的服务日期，结束时间须晚于开始时间。");
    }
    return jdbc.sql(
            """
        INSERT INTO meal_slot (restaurant_id, service_date, start_time, end_time, is_open)
        VALUES (:restaurant, :day, :start, :end, :open)
        ON CONFLICT (restaurant_id, service_date, start_time, end_time)
        DO UPDATE SET is_open = EXCLUDED.is_open WHERE meal_slot.is_open = EXCLUDED.is_open RETURNING id
        """)
        .param("restaurant", restaurant)
        .param("day", form.serviceDate())
        .param("start", form.startTime())
        .param("end", form.endTime())
        .param("open", form.open())
        .query(Long.class)
        .optional()
        .orElseThrow(() -> MealCheckout.conflict("该时段已存在，请从时段管理确认开放或关闭。"));
  }

  @Transactional
  public long setSupply(long restaurant, long slot, long variant, Supply supply, Actor actor) {
    staff(restaurant, actor);
    lockMenu(restaurant, true);
    staff(restaurant, actor);
    slot(restaurant, slot, true, false);
    long dish = option(restaurant, slot, variant, false).dishId();
    writeSupply(slot, variant, supply);
    return dish;
  }

  void lockMenu(long restaurant, boolean write) {
    jdbc.sql(
            "SELECT id FROM meal_restaurant WHERE id = :id"
                + (write ? " FOR NO KEY UPDATE" : " FOR SHARE"))
        .param("id", restaurant)
        .query(Long.class)
        .single();
  }

  void writeSupply(long slot, long variant, Supply supply) {
    jdbc.sql(
            """
        INSERT INTO meal_supply (slot_id, variant_id, status) VALUES (:slot, :variant, :status)
        ON CONFLICT (variant_id, slot_id) DO UPDATE SET status = EXCLUDED.status
        """)
        .param("slot", slot)
        .param("variant", variant)
        .param("status", supply.name())
        .update();
  }

  @Transactional
  public void upload(
      long restaurant, long dish, AssetPurpose purpose, MultipartFile file, Actor actor) {
    staff(restaurant, actor);
    lockMenu(restaurant, true);
    staff(restaurant, actor);
    requireDish(restaurant, dish);
    storeAsset(dish, purpose, storage.save(file));
  }

  void storeAsset(long dish, AssetPurpose purpose, ImageStorage.StoredPhoto photo) {
    var prior =
        jdbc.sql("SELECT storage_key FROM meal_asset WHERE dish_id = :dish AND purpose = :purpose")
            .param("dish", dish)
            .param("purpose", purpose.name())
            .query(UUID.class)
            .optional();
    jdbc.sql(
            """
        INSERT INTO meal_asset (dish_id, purpose, storage_key, media_type)
        VALUES (:dish, :purpose, :key, :type)
        ON CONFLICT (dish_id, purpose) DO UPDATE SET storage_key = EXCLUDED.storage_key,
          media_type = EXCLUDED.media_type
        """)
        .param("dish", dish)
        .param("purpose", purpose.name())
        .param("key", photo.key())
        .param("type", photo.mediaType())
        .update();
    prior.ifPresent(storage::removeAfterCommit);
  }

  Attachment attachment(long restaurant, long dish, AssetPurpose purpose, Actor actor) {
    access.restaurant(restaurant, actor);
    requireDish(restaurant, dish);
    Asset asset =
        jdbc.sql(
                """
        SELECT storage_key, media_type FROM meal_asset WHERE dish_id = :dish AND purpose = :purpose
        """)
            .param("dish", dish)
            .param("purpose", purpose.name())
            .query(Asset.class)
            .optional()
            .orElseThrow(() -> MealAccess.notFound("这项菜单材料尚未上传。"));
    return new Attachment(storage.read(asset.storageKey()), asset.mediaType());
  }

  void requireDish(long restaurant, long dish) {
    jdbc.sql("SELECT 1 FROM meal_dish WHERE restaurant_id = :restaurant AND id = :dish")
        .param("restaurant", restaurant)
        .param("dish", dish)
        .query(Integer.class)
        .optional()
        .orElseThrow(() -> MealAccess.notFound("未找到该餐厅的菜品。"));
  }

  void staff(long restaurant, Actor actor) {
    actor.requireRole(Role.RESTAURANT);
    access.restaurant(restaurant, actor);
  }

  static ResponseStatusException invalid(String reason) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
  }
}
