package com.community.portal.repair;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.FormText;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class RepairService {
  private static final String PARTNERS =
      """
      SELECT a.id, a.display_name
      FROM repair_partner p
      JOIN portal_account a ON a.id = p.account_id
      JOIN community_role r ON r.account_id = a.id AND r.community_id = p.community_id
      WHERE p.community_id = :community AND p.service_category = :category AND p.active
        AND r.role = 'PARTNER'
      """;

  private final RepairOrderRepository orders;
  private final JdbcClient jdbc;
  private final RepairStorage storage;

  public RepairService(RepairOrderRepository orders, JdbcClient jdbc, RepairStorage storage) {
    this.orders = orders;
    this.jdbc = jdbc;
    this.storage = storage;
  }

  public record Facility(long id, String code, String location, String serviceCategory) {}

  public record Partner(long id, String displayName) {}

  public record Summary(long id, String location, RepairStatus status, OffsetDateTime updatedAt) {}

  public record Event(
      String actorName,
      Role actorRole,
      RepairStatus toStatus,
      String note,
      OffsetDateTime occurredAt) {}

  public record Photo(long id, UUID storageKey, String mediaType, String purpose) {}

  public record Attachment(Resource resource, String mediaType, String filename) {}

  public record Detail(
      RepairOrder order,
      Facility facility,
      List<Event> history,
      List<Photo> photos,
      List<Partner> partners) {}

  public List<Facility> facilities(Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return jdbc.sql(
            """
        SELECT id, code, location, service_category FROM repair_facility
        WHERE community_id = :community ORDER BY location
        """)
        .param("community", actor.communityId())
        .query(Facility.class)
        .list();
  }

  public List<Summary> list(Actor actor) {
    if (actor.role() != Role.ADMIN
        && actor.role() != Role.RESIDENT
        && actor.role() != Role.PARTNER) {
      throw new AccessDeniedException("当前身份无权查看报修。");
    }
    return jdbc.sql(
            """
        SELECT r.id, f.location, r.status, r.updated_at
        FROM repair_order r JOIN repair_facility f ON f.id = r.facility_id
        WHERE r.community_id = :community AND (
          :role = 'ADMIN' OR (:role = 'RESIDENT' AND r.reporter_account_id = :account)
          OR (:role = 'PARTNER' AND r.assignee_account_id = :account)
        )
        ORDER BY r.id DESC
        """)
        .param("community", actor.communityId())
        .param("role", actor.role().name())
        .param("account", actor.accountId())
        .query(Summary.class)
        .list();
  }

  @Transactional(
      readOnly = true,
      isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  public Detail detail(long id, Actor actor) {
    RepairOrder order = visibleOrder(id, actor, false);
    List<Event> history =
        jdbc.sql(
                """
        SELECT a.display_name AS actor_name, e.actor_role, e.to_status, e.note, e.occurred_at
        FROM repair_event e JOIN portal_account a ON a.id = e.actor_account_id
        WHERE e.order_id = :order ORDER BY e.id
        """)
            .param("order", id)
            .query(Event.class)
            .list();
    List<Photo> photos =
        jdbc.sql(
                """
        SELECT id, storage_key, media_type, purpose FROM repair_photo WHERE order_id = :order
        ORDER BY id
        """)
            .param("order", id)
            .query(Photo.class)
            .list();
    List<Partner> partners =
        actor.role() == Role.ADMIN && order.getStatus() == RepairStatus.ACCEPTED
            ? candidates(order, actor).query(Partner.class).list()
            : List.of();
    return new Detail(order, facility(order.getFacilityId(), actor), history, photos, partners);
  }

  @Transactional
  public long submit(
      long facilityId,
      String locationDetails,
      String description,
      MultipartFile photo,
      Actor actor) {
    actor.requireRole(Role.RESIDENT);
    Facility facility = facility(facilityId, actor);
    String location = FormText.optional(locationDetails, "具体位置", 160);
    String problem = FormText.required(description, "问题描述", 1200);
    RepairStorage.StoredPhoto stored = storage.save(photo);
    Instant now = Instant.now();
    RepairOrder order =
        orders.save(
            new RepairOrder(
                actor.communityId(),
                actor.accountId(),
                facility.id(),
                facility.serviceCategory(),
                location,
                problem,
                now));
    addPhoto(order.getId(), stored, "REPORT");
    event(order, null, actor, "居民提交报修。");
    return order.getId();
  }

  @Transactional
  public void accept(long id, String note, Actor actor) {
    actor.requireRole(Role.ADMIN);
    update(
        visibleOrder(id, actor, true),
        RepairStatus.ACCEPTED,
        actor,
        FormText.required(note, "受理说明", 1200));
  }

  @Transactional
  public void assign(long id, long assigneeId, Actor actor) {
    actor.requireRole(Role.ADMIN);
    RepairOrder order = visibleOrder(id, actor, true);
    RepairStatus previous = order.getStatus();
    Partner assignee =
        jdbc.sql(PARTNERS + " AND a.id = :assignee FOR SHARE OF p, r")
            .param("community", actor.communityId())
            .param("category", order.getServiceCategory())
            .param("assignee", assigneeId)
            .query(Partner.class)
            .optional()
            .orElseThrow(
                () ->
                    new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择本社区当前可承接该设施类别的合作人员。"));
    order.assignTo(assignee.id(), Instant.now());
    event(order, previous, actor, "派给 " + assignee.displayName() + "。");
  }

  @Transactional
  public void result(long id, String note, MultipartFile photo, Actor actor) {
    actor.requireRole(Role.PARTNER);
    RepairOrder order = visibleOrder(id, actor, true);
    update(order, RepairStatus.AWAITING_INSPECTION, actor, FormText.required(note, "处理结果", 1200));
    if (photo != null && !photo.isEmpty()) {
      addPhoto(id, storage.save(photo), "RESULT");
    }
  }

  @Transactional
  public void inspect(long id, String note, Actor actor) {
    actor.requireRole(Role.ADMIN);
    update(
        visibleOrder(id, actor, true),
        RepairStatus.COMPLETED,
        actor,
        FormText.required(note, "验收说明", 1200));
  }

  @Transactional(readOnly = true)
  public Attachment photo(long id, long photoId, Actor actor) {
    visibleOrder(id, actor, false);
    Photo photo =
        jdbc.sql(
                """
        SELECT id, storage_key, media_type, purpose FROM repair_photo
        WHERE order_id = :order AND id = :photo
        """)
            .param("order", id)
            .param("photo", photoId)
            .query(Photo.class)
            .optional()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到对应照片。"));
    String filename = photo.mediaType().equals("image/png") ? "repair.png" : "repair.jpg";
    return new Attachment(storage.read(photo.storageKey()), photo.mediaType(), filename);
  }

  private RepairOrder visibleOrder(long id, Actor actor, boolean lock) {
    RepairOrder order =
        (lock
                ? orders.lockInCommunity(id, actor.communityId())
                : orders.findByIdAndCommunityId(id, actor.communityId()))
            .orElseThrow(this::missingOrder);
    boolean visible =
        switch (actor.role()) {
          case ADMIN -> true;
          case RESIDENT -> order.getReporterAccountId() == actor.accountId();
          case PARTNER -> Objects.equals(order.getAssigneeAccountId(), actor.accountId());
          default -> false;
        };
    if (!visible) {
      throw missingOrder();
    }
    return order;
  }

  private Facility facility(long id, Actor actor) {
    return jdbc.sql(
            """
        SELECT id, code, location, service_category FROM repair_facility
        WHERE community_id = :community AND id = :id
        """)
        .param("community", actor.communityId())
        .param("id", id)
        .query(Facility.class)
        .optional()
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到本社区的设施。"));
  }

  private JdbcClient.StatementSpec candidates(RepairOrder order, Actor actor) {
    return jdbc.sql(PARTNERS + " ORDER BY a.display_name, a.id")
        .param("community", actor.communityId())
        .param("category", order.getServiceCategory());
  }

  private void update(RepairOrder order, RepairStatus status, Actor actor, String note) {
    RepairStatus previous = order.getStatus();
    order.moveTo(status, Instant.now());
    event(order, previous, actor, note);
  }

  private void event(RepairOrder order, RepairStatus previous, Actor actor, String note) {
    jdbc.sql(
            """
        INSERT INTO repair_event (order_id, from_status, to_status, actor_account_id, actor_role,
          note, occurred_at)
        VALUES (:order, :previous, :next, :actor, :role, :note, :time)
        """)
        .param("order", order.getId())
        .param("previous", previous == null ? null : previous.name(), Types.VARCHAR)
        .param("next", order.getStatus().name())
        .param("actor", actor.accountId())
        .param("role", actor.role().name())
        .param("note", note)
        .param("time", order.getUpdatedAt().atOffset(ZoneOffset.UTC))
        .update();
  }

  private void addPhoto(long orderId, RepairStorage.StoredPhoto stored, String purpose) {
    jdbc.sql(
            """
        INSERT INTO repair_photo (order_id, storage_key, media_type, purpose)
        VALUES (:order, :key, :mediaType, :purpose)
        """)
        .param("order", orderId)
        .param("key", stored.key())
        .param("mediaType", stored.mediaType())
        .param("purpose", purpose)
        .update();
  }

  private ResponseStatusException missingOrder() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到可查看的报修工单。");
  }
}
