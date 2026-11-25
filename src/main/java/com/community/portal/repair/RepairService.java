package com.community.portal.repair;

import com.community.portal.calendar.CalendarEntry;
import com.community.portal.calendar.CalendarMonth;
import com.community.portal.calendar.CalendarSource;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.BusinessList;
import com.community.portal.web.FormText;
import com.community.portal.web.ImageStorage;
import com.community.portal.web.WorkflowProgress;
import java.math.BigDecimal;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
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
public class RepairService implements CalendarSource {
  private final RepairOrderRepository orders;
  private final JdbcClient jdbc;
  private final ImageStorage storage;
  private final PartnerDirectory directory;
  private final RepairBookings bookings;
  private final RepairFees fees;
  private final RepairFeedback feedback;
  private final PublicRepairTracking publicTracking;
  private final RepairHandoffs handoffs;
  private final ZoneId portalZone;

  public RepairService(
      RepairOrderRepository orders,
      JdbcClient jdbc,
      ImageStorage storage,
      PartnerDirectory directory,
      RepairBookings bookings,
      RepairFees fees,
      RepairFeedback feedback,
      PublicRepairTracking publicTracking,
      RepairHandoffs handoffs,
      ZoneId portalZone) {
    this.orders = orders;
    this.jdbc = jdbc;
    this.storage = storage;
    this.directory = directory;
    this.bookings = bookings;
    this.fees = fees;
    this.feedback = feedback;
    this.publicTracking = publicTracking;
    this.handoffs = handoffs;
    this.portalZone = portalZone;
  }

  public record Facility(
      long id, String code, String name, String location, RepairCategory category) {}

  public record Summary(
      long id,
      String location,
      RepairCategory category,
      RepairStatus status,
      OffsetDateTime updatedAt,
      Long mergedInto,
      long version,
      OffsetDateTime stageSince) {
    public WorkflowProgress rowProgress(Role role) {
      return RepairProgress.list(this, role);
    }
  }

  public record Event(
      String actorName,
      Role actorRole,
      RepairStatus toStatus,
      String actionLabel,
      String note,
      OffsetDateTime occurredAt) {}

  public record Photo(long id, UUID storageKey, String mediaType, String purpose, int roundNo) {}

  public record Attachment(Resource resource, String mediaType, String filename) {}

  public record Detail(
      RepairOrder order,
      Facility facility,
      List<Event> history,
      List<Photo> photos,
      List<PartnerDirectory.Partner> partners,
      String coordinator,
      RepairBookings.Booking booking,
      List<RepairFees.Quote> quotes,
      RepairFees.Kind nextQuote,
      boolean canConfirm,
      boolean canStart,
      boolean canSubmitResult,
      boolean canReview,
      boolean canReport,
      boolean canRequestReopen,
      List<RepairFeedback.Entry> feedback) {}

  public enum Work {
    ADMIN,
    RESIDENT_CONFIRM,
    RESIDENT_REVIEW,
    QUOTE,
    VISIT,
    RESULT
  }

  private record PartnerWork(long id, RepairCategory category, int roundNo) {}

  private List<Long> partnerWork(Actor actor, Work kind) {
    actor.requireRole(Role.PARTNER);
    return jdbc
        .sql(
            """
        SELECT r.id,r.service_category AS category,r.round_no FROM repair_order r
        WHERE r.community_id=:community AND r.assignee_account_id=:account AND r.status='ASSIGNED'
          AND NOT EXISTS (SELECT 1 FROM repair_public_merge m WHERE m.original_id=r.id)
        """)
        .param("community", actor.communityId())
        .param("account", actor.accountId())
        .query(PartnerWork.class)
        .list()
        .stream()
        .filter(
            order -> {
              var quotes = fees.history(order.id());
              if (quotes.stream()
                  .anyMatch(q -> q.roundNo() == order.roundNo() && q.decision() == null))
                return false;
              boolean ready = RepairFees.ready(order.category(), quotes);
              if (kind == Work.QUOTE)
                return !ready && RepairFees.nextQuote(order.category(), quotes) != null;
              if (!ready) return false;
              var booking = bookings.find(order.id());
              boolean visit =
                  order.category().privateService
                      && (booking == null || booking.startedRound() != order.roundNo());
              return kind == Work.VISIT ? visit : !visit;
            })
        .map(PartnerWork::id)
        .toList();
  }

  @Transactional(
      readOnly = true,
      isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  public BusinessList.Page<Summary> list(BusinessList.Request request, Actor actor, Work work) {
    if (actor.role() != Role.ADMIN
        && actor.role() != Role.RESIDENT
        && actor.role() != Role.PARTNER) {
      throw new AccessDeniedException("当前身份无权查看报修。");
    }
    var sql =
        """
        SELECT r.id, CASE WHEN r.service_category IN ('LIGHTING','DRAINAGE')
          THEN coalesce(r.facility_location_snapshot, r.location_details) END AS location,
          r.service_category AS category, r.status, r.updated_at, r.version, m.primary_id AS merged_into,
          (SELECT e.occurred_at FROM repair_event e WHERE e.order_id=r.id
             AND e.to_status=r.status AND e.from_status IS DISTINCT FROM e.to_status
             ORDER BY e.occurred_at DESC,e.id DESC LIMIT 1) AS stage_since,
          timezone(:browseZone,r.created_at)::date AS submitted_date
        FROM repair_order r
        LEFT JOIN repair_public_merge m ON m.original_id = r.id
        LEFT JOIN repair_booking b ON b.order_id = r.id
        LEFT JOIN household h ON h.id = b.household_id
        WHERE r.community_id = :community AND (
          :role = 'ADMIN' OR (:role = 'RESIDENT' AND %s)
          OR (:role = 'PARTNER' AND r.assignee_account_id = :account)
        )
        """
            .formatted(RepairBookings.RESIDENT_VIEW);
    if (work == Work.ADMIN) actor.requireRole(Role.ADMIN);
    if (work == Work.RESIDENT_CONFIRM) {
      actor.requireRole(Role.RESIDENT);
      sql += " AND b.order_id IS NOT NULL AND (" + RepairBookings.RESIDENT_CONFIRM + ")";
    }
    if (work == Work.RESIDENT_REVIEW) {
      actor.requireRole(Role.RESIDENT);
      sql +=
          """
          AND r.reporter_account_id = :account AND NOT EXISTS (
            SELECT 1 FROM repair_feedback f WHERE f.order_id = r.id
              AND f.round_no = r.round_no AND f.author_account_id = :account
              AND f.kind = 'REVIEW' AND f.superseded_at IS NULL)
          """;
    }
    boolean partnerFilter = work == Work.QUOTE || work == Work.VISIT || work == Work.RESULT;
    var ids = partnerFilter ? partnerWork(actor, work) : List.<Long>of();
    String filter =
        switch (work) {
          case null -> null;
          case ADMIN ->
              "merged_into IS NULL AND (status <> 'AWAITING_INSPECTION' OR category IN ('LIGHTING','DRAINAGE'))";
          case RESIDENT_CONFIRM ->
              "merged_into IS NULL AND category IN ('WATER_DELIVERY','PRIVATE_DRAINAGE') AND status='AWAITING_INSPECTION'";
          case RESIDENT_REVIEW -> "merged_into IS NULL AND status='COMPLETED'";
          default -> ids.isEmpty() ? "false" : "id IN (:workIds)";
        };
    return BusinessList.read(
        statement -> {
          var query =
              jdbc.sql(statement)
                  .param("community", actor.communityId())
                  .param("role", actor.role().name())
                  .param("account", actor.accountId())
                  .param("browseZone", portalZone.getId());
          if (!ids.isEmpty()) query.param("workIds", ids);
          return query;
        },
        sql,
        filter,
        new BusinessList.Fields(
            "concat(id,' ',location)",
            "submitted_date",
            "提交日期",
            "status",
            java.util.Arrays.stream(RepairStatus.values())
                .map(s -> new BusinessList.Option(s.name(), s.label))
                .toList(),
            "status<>'COMPLETED' AND merged_into IS NULL",
            "id DESC",
            "搜索工单编号或报修地点"),
        request,
        Summary.class);
  }

  private record CalendarBooking(
      long id,
      Long itemId,
      String itemName,
      Long facilityId,
      String facilityName,
      RepairCategory category,
      RepairStatus status,
      OffsetDateTime startsAt,
      OffsetDateTime endsAt,
      boolean pendingQuote) {
    CalendarEntry entry(ZoneId zone) {
      var subject =
          !category.privateService
              ? new CalendarEntry.Subject(
                  facilityId == null ? "public-repair-" + id : "facility-" + facilityId,
                  facilityName)
              : itemId == null
                  ? new CalendarEntry.Subject("self", "我本人")
                  : new CalendarEntry.Subject("member-" + itemId, itemName);
      String next =
          switch (status) {
            case SUBMITTED -> "等待社区受理";
            case ASSIGNED -> pendingQuote ? (category.privateService ? "待居民确认费用" : "待社区确认费用") : "";
            case AWAITING_INSPECTION -> category.privateService ? "待居民验收" : "待社区验收";
            default -> "";
          };
      return new CalendarEntry(
          CalendarEntry.Category.REPAIR,
          id,
          category.label,
          subject,
          status.label,
          com.community.portal.web.PortalView.classify("repair", status.name()),
          next,
          startsAt.atZoneSameInstant(zone).toLocalDateTime(),
          endsAt.atZoneSameInstant(zone).toLocalDateTime());
    }
  }

  @Override
  public List<CalendarEntry> calendarEntries(CalendarMonth month, Actor resident) {
    resident.requireRole(Role.RESIDENT);
    return jdbc
        .sql(
            """
            SELECT r.id, b.item_id, i.name AS item_name, f.id AS facility_id,
                   coalesce(r.facility_location_snapshot,r.location_details) AS facility_name,
                   r.service_category AS category, r.status, b.starts_at, b.ends_at,
                   EXISTS (SELECT 1 FROM repair_quote q WHERE q.order_id = r.id
                     AND q.round_no = r.round_no AND q.decision IS NULL) AS pending_quote
            FROM repair_order r JOIN repair_booking b ON b.order_id = r.id
            LEFT JOIN repair_facility f ON f.id = r.facility_id AND f.community_id = r.community_id
            LEFT JOIN household h ON h.id = b.household_id AND h.community_id = r.community_id
            LEFT JOIN household_item i ON i.household_id = h.id AND i.id = b.item_id
            WHERE r.community_id = :community AND b.starts_at < :end AND b.ends_at > :start AND
            """
                + RepairBookings.RESIDENT_VIEW)
        .param("community", resident.communityId())
        .param("account", resident.accountId())
        .param("start", month.startsAt())
        .param("end", month.endsAt())
        .query(CalendarBooking.class)
        .list()
        .stream()
        .map(row -> row.entry(month.zone()))
        .toList();
  }

  @Transactional(
      readOnly = true,
      isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  public Detail detail(long id, Actor actor) {
    RepairOrder order = visibleOrder(id, actor, false);
    List<Event> history =
        jdbc.sql(
                """
        SELECT a.display_name AS actor_name, e.actor_role, e.to_status, e.action_label, e.note, e.occurred_at
        FROM repair_event e JOIN portal_account a ON a.id = e.actor_account_id
        WHERE e.order_id = :order ORDER BY e.id
        """)
            .param("order", id)
            .query(Event.class)
            .list();
    List<Photo> photos =
        jdbc.sql(
                """
        SELECT id, storage_key, media_type, purpose, round_no FROM repair_photo WHERE order_id = :order
        ORDER BY id
        """)
            .param("order", id)
            .query(Photo.class)
            .list();
    List<PartnerDirectory.Partner> partners =
        actor.role() == Role.ADMIN && order.getStatus() == RepairStatus.ACCEPTED
            ? directory.candidates(order, actor)
            : List.of();
    boolean privateService = order.getCategory().privateService;
    var booking = bookings.find(id);
    var quotes = fees.history(id);
    boolean assignedWorker =
        actor.role() == Role.PARTNER && order.getStatus() == RepairStatus.ASSIGNED;
    boolean ready = RepairFees.ready(order.getCategory(), quotes);
    boolean started = booking != null && booking.startedRound() == order.getRoundNo();
    boolean reporter =
        actor.role() == Role.RESIDENT && order.getReporterAccountId() == actor.accountId();
    boolean canReport =
        actor.role() == Role.RESIDENT
            && (!privateService || reporter || bookings.allowed(order, actor, true));
    boolean completed = order.getStatus() == RepairStatus.COMPLETED;
    var entries =
        switch (actor.role()) {
          case ADMIN -> feedback.history(id);
          case RESIDENT -> feedback.history(id, actor.accountId());
          default -> List.<RepairFeedback.Entry>of();
        };
    return new Detail(
        order,
        order.facilitySnapshot(),
        history,
        photos,
        partners,
        history.stream()
            .filter(e -> e.actorRole() == Role.ADMIN && e.toStatus() == RepairStatus.ACCEPTED)
            .reduce((first, second) -> second)
            .map(Event::actorName)
            .orElse(null),
        booking,
        quotes,
        assignedWorker ? RepairFees.nextQuote(order.getCategory(), quotes) : null,
        canConfirm(order, actor),
        assignedWorker && ready && privateService && !started,
        assignedWorker && ready && (!privateService || started),
        reporter && completed,
        canReport,
        canReport
            && completed
            && entries.stream()
                .noneMatch(e -> e.kind() == RepairFeedback.Kind.REOPEN && e.respondedAt() == null),
        entries);
  }

  @Transactional
  public long submit(
      RepairCategory category,
      Long facilityId,
      String locationDetails,
      String description,
      String impactScope,
      MultipartFile photo,
      Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (category.privateService) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请使用对应的便民预约入口。");
    }
    Facility selected = facilityId == null ? null : facility(facilityId, category, actor);
    String location =
        selected == null
            ? FormText.required(FormText.trimWhitespace(locationDetails), "具体位置", 160)
            : FormText.optional(FormText.trimWhitespace(locationDetails), "具体位置", 160);
    if (location.isEmpty() && selected != null) location = selected.location();
    String problem = FormText.required(description, "问题描述", 1200);
    String impact =
        category == RepairCategory.DRAINAGE
            ? FormText.required(FormText.trimWhitespace(impactScope), "公共区域影响范围", 250)
            : "";
    ImageStorage.StoredPhoto stored = storage.save(photo);
    Instant now = Instant.now();
    RepairOrder order =
        new RepairOrder(
            actor.communityId(),
            actor.accountId(),
            facilityId,
            category.name(),
            location,
            problem,
            now);
    if (selected != null) order.snapshotFacility(selected);
    if (category == RepairCategory.DRAINAGE) {
      order.recordImpact(impact);
    }
    orders.save(order);
    addPhoto(order, stored, "REPORT");
    event(order, null, actor, "居民提交报修。");
    return order.getId();
  }

  public List<RepairBookings.Subject> bookingSubjects(Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return bookings.subjects(actor);
  }

  public BigDecimal checkFee(Actor actor) {
    if (actor.role() != Role.ADMIN && actor.role() != Role.RESIDENT) {
      throw new AccessDeniedException("当前身份无权查看便民服务设置。");
    }
    return fees.checkFee(actor.communityId());
  }

  @Transactional
  public void saveCheckFee(BigDecimal amount, Actor actor) {
    fees.saveCheckFee(amount, actor);
  }

  @Transactional
  public long book(
      RepairCategory category, RepairBookings.Form form, BigDecimal reviewedFee, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (!category.privateService) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到对应的便民预约。");
    }
    BigDecimal checkFee =
        category == RepairCategory.PRIVATE_DRAINAGE
            ? fees.verifyCheckFee(actor.communityId(), reviewedFee)
            : null;
    String description = bookings.description(form, category);
    String location =
        category == RepairCategory.PRIVATE_DRAINAGE
            ? FormText.required(form.obstruction(), "住户堵塞位置", 160)
            : "";
    RepairOrder order =
        orders.save(
            new RepairOrder(
                actor.communityId(),
                actor.accountId(),
                null,
                category.name(),
                location,
                description,
                Instant.now()));
    bookings.save(order.getId(), category, form, actor);
    if (category == RepairCategory.PRIVATE_DRAINAGE) {
      fees.addCheckFee(order, checkFee);
    }
    event(order, null, actor, "居民提交" + category.label + "预约。");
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
    assign(visibleOrder(id, actor, true), assigneeId, actor);
  }

  private void assign(RepairOrder order, long assigneeId, Actor actor) {
    RepairStatus previous = order.getStatus();
    order.requireStatus(RepairStatus.ACCEPTED);
    var assignee = directory.lockCandidate(order, assigneeId, actor);
    order.assignTo(assignee.id(), Instant.now());
    handoffs.record(order, assignee.id(), null, "社区派单。", actor);
    event(order, previous, actor, "派给 " + assignee.displayName() + "。");
  }

  record BatchCandidate(
      long id, String label, long version, List<PartnerDirectory.Partner> partners) {}

  @Transactional(readOnly = true)
  BatchCandidate batchCandidate(long id, RepairStatus expected, Actor actor) {
    actor.requireRole(Role.ADMIN);
    var order = visibleOrder(id, actor, false);
    order.requireStatus(expected);
    if (publicTracking.canonical(id) != id) throw PublicRepairTracking.conflict("工单已合并。");
    String location =
        order.getCategory().privateService ? order.getCategory().label : order.getLocationDetails();
    return new BatchCandidate(
        id,
        location,
        order.version(),
        expected == RepairStatus.ACCEPTED ? directory.candidates(order, actor) : List.of());
  }

  @Transactional
  public void applyBatch(
      long id, long version, RepairStatus expected, String note, Long assignee, Actor actor) {
    actor.requireRole(Role.ADMIN);
    var order = visibleOrder(id, actor, true);
    order.requireStatus(expected);
    if (version != order.version()) throw PublicRepairTracking.conflict("确认后工单内容已有更新。");
    if (expected == RepairStatus.SUBMITTED) {
      update(order, RepairStatus.ACCEPTED, actor, FormText.required(note, "受理说明", 1200));
    } else if (expected == RepairStatus.ACCEPTED && assignee != null) {
      assign(order, assignee, actor);
    } else {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "不支持此批量操作。");
    }
  }

  @Transactional
  public void handoff(long id, long previous, long assignee, String note, Actor actor) {
    actor.requireRole(Role.ADMIN);
    RepairOrder order = visibleOrder(id, actor, true);
    if (!Objects.equals(order.getAssigneeAccountId(), previous) || previous == assignee) {
      throw PublicRepairTracking.conflict("原处理人已变化，请重新打开工单确认交接。");
    }
    String reason = FormText.required(note, "交接原因及当前进度", 500);
    var next = directory.lockCandidate(order, assignee, actor);
    var priorStatus = order.getStatus();
    order.handoff(assignee, Instant.now());
    if (order.getCategory().privateService) {
      jdbc.sql("UPDATE repair_booking SET started_round = 0 WHERE order_id = :id")
          .param("id", id)
          .update();
    }
    handoffs.record(order, next.id(), previous, reason, actor, priorStatus);
    event(order, priorStatus, actor, "原人员已交接，新处理人：" + next.displayName() + "。", "任务交接");
  }

  @Transactional
  public void publicReport(
      long id, RepairFeedback.Kind kind, Integer rating, String note, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    var order = orders.lockInCommunity(id, actor.communityId()).orElseThrow(this::missingOrder);
    if (order.getCategory().privateService
        || publicTracking.canonical(id) != id
        || !publicTracking.participant(id, actor)) {
      throw missingOrder();
    }
    registerFeedback(order, kind, rating, note, actor);
  }

  @Transactional
  public void result(long id, String note, MultipartFile photo, Actor actor) {
    actor.requireRole(Role.PARTNER);
    RepairOrder order = visibleOrder(id, actor, true);
    order.requireStatus(RepairStatus.ASSIGNED);
    requireFees(order);
    if (order.getCategory().privateService
        && bookings.find(id).startedRound() != order.getRoundNo()) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "请先确认费用并登记开始履约。");
    }
    update(order, RepairStatus.AWAITING_INSPECTION, actor, FormText.required(note, "处理结果", 1200));
    if (photo != null && !photo.isEmpty()) {
      addPhoto(order, storage.save(photo), "RESULT");
    }
  }

  @Transactional
  public void inspect(long id, String note, Actor actor) {
    RepairOrder order = visibleOrder(id, actor, true);
    requireConfirmation(order, actor);
    update(order, RepairStatus.COMPLETED, actor, FormText.required(note, "验收说明", 1200));
  }

  @Transactional
  public void propose(long id, RepairFees.Kind kind, BigDecimal amount, String note, Actor actor) {
    actor.requireRole(Role.PARTNER);
    RepairOrder order = visibleOrder(id, actor, true);
    order.requireStatus(RepairStatus.ASSIGNED);
    fees.propose(order, kind, amount, note, actor);
    activity(order, actor, "提交" + kind.label, "报价已登记，等待有权人员确认。");
  }

  @Transactional
  public void decideQuote(long id, long quote, RepairFees.Decision decision, Actor actor) {
    RepairOrder order = visibleOrder(id, actor, true);
    requireConfirmation(order, actor);
    order.requireStatus(RepairStatus.ASSIGNED);
    fees.decide(order, quote, decision, actor);
    activity(
        order,
        actor,
        decision == RepairFees.Decision.APPROVED ? "确认费用" : "拒绝报价",
        "报价 #" + quote + " · " + decision.label + "。");
  }

  @Transactional
  public void begin(long id, Actor actor) {
    actor.requireRole(Role.PARTNER);
    RepairOrder order = visibleOrder(id, actor, true);
    order.requireStatus(RepairStatus.ASSIGNED);
    if (!order.getCategory().privateService) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "仅便民预约需要登记开始履约。");
    }
    requireFees(order);
    bookings.begin(order);
    activity(order, actor, "开始履约", "合作人员登记上门服务。");
  }

  @Transactional
  public void report(long id, RepairFeedback.Kind kind, Integer rating, String note, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    RepairOrder order = visibleOrder(id, actor, true);
    boolean reporter = order.getReporterAccountId() == actor.accountId();
    if (!reporter
        && (kind == RepairFeedback.Kind.REVIEW || !bookings.allowed(order, actor, true))) {
      throw new AccessDeniedException("当前账号无权提交此类反馈。");
    }
    registerFeedback(order, kind, rating, note, actor);
  }

  private void registerFeedback(
      RepairOrder order, RepairFeedback.Kind kind, Integer rating, String note, Actor actor) {
    if (kind != RepairFeedback.Kind.COMPLAINT) {
      order.requireStatus(RepairStatus.COMPLETED);
    }
    feedback.add(order, kind, rating, note, actor);
    activity(order, actor, kind.label, "居民提交" + kind.label + "，详情见反馈记录。");
  }

  @Transactional
  public void respond(
      long orderId,
      long entryId,
      String note,
      boolean reopen,
      RepairFeedback.Conclusion conclusion,
      Actor actor) {
    actor.requireRole(Role.ADMIN);
    RepairOrder order = visibleOrder(orderId, actor, true);
    if (reopen && !bookings.activeHousehold(orderId, true)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "原家庭已归档，请保留原记录并按实际需要创建新工单。");
    }
    var kind =
        feedback.respond(
            order, entryId, note, reopen ? RepairFeedback.Conclusion.CONFIRMED : conclusion, actor);
    if (reopen) {
      if (kind != RepairFeedback.Kind.REOPEN) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择待复核的重新处理申请。");
      }
      RepairStatus previous = order.getStatus();
      order.reopen(Instant.now());
      event(order, previous, actor, "社区核查后重新打开工单，等待再次派单。", "重新处理");
    } else {
      activity(order, actor, "社区核查", "已记录" + kind.label + "的核查答复。");
    }
  }

  boolean canReopen(long orderId) {
    return bookings.activeHousehold(orderId, false);
  }

  private void requireFees(RepairOrder order) {
    if (!RepairFees.ready(order.getCategory(), fees.history(order.getId()))) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "请等待有权人员确认本工单的必要费用。");
    }
  }

  private boolean canConfirm(RepairOrder order, Actor actor) {
    return order.getCategory().privateService
        ? actor.role() == Role.RESIDENT && bookings.allowed(order, actor, true)
        : actor.role() == Role.ADMIN;
  }

  private void requireConfirmation(RepairOrder order, Actor actor) {
    if (!canConfirm(order, actor)) {
      throw new AccessDeniedException("当前账号无权确认本工单的费用或验收。");
    }
  }

  @Transactional(readOnly = true)
  public Attachment photo(long id, long photoId, Actor actor) {
    visibleOrder(id, actor, false);
    Photo photo =
        jdbc.sql(
                """
        SELECT id, storage_key, media_type, purpose, round_no FROM repair_photo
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
          case RESIDENT ->
              order.getCategory().privateService
                  ? bookings.allowed(order, actor, false)
                  : order.getReporterAccountId() == actor.accountId();
          case PARTNER -> Objects.equals(order.getAssigneeAccountId(), actor.accountId());
          default -> false;
        };
    if (!visible) {
      throw missingOrder();
    }
    if (lock && publicTracking.canonical(id) != id) {
      throw PublicRepairTracking.conflict("此工单已合并，请从主工单继续处理。");
    }
    return order;
  }

  public record QuoteNotice(String label, String disposition) {}

  @Transactional(
      readOnly = true,
      isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  public QuoteNotice quoteNotice(long id, long quoteId, Actor actor) {
    var order = visibleOrder(id, actor, false);
    var quote =
        fees.history(id).stream()
            .filter(row -> row.id() == quoteId)
            .findFirst()
            .orElseThrow(this::missingOrder);
    String disposition =
        quote.roundNo() != order.getRoundNo()
            ? "已过轮次"
            : quote.decision() != null
                ? quote.decision().label
                : !canConfirm(order, actor) || order.getStatus() != RepairStatus.ASSIGNED
                    ? "已失效"
                    : null;
    return new QuoteNotice(quote.kind().label, disposition);
  }

  RepairCategory visibleCategory(long id, Actor actor) {
    return visibleOrder(id, actor, false).getCategory();
  }

  public void requireVisible(long id, Actor actor) {
    visibleOrder(id, actor, false);
  }

  public void requirePublicProgress(long id, Actor actor) {
    publicTracking.detail(id, actor);
  }

  public List<Facility> selectableFacilities(RepairCategory category, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return facilities(category, actor, " ORDER BY code,id").query(Facility.class).list();
  }

  private Facility facility(long id, RepairCategory category, Actor actor) {
    return facilities(category, actor, " AND id=:id FOR SHARE")
        .param("id", id)
        .query(Facility.class)
        .optional()
        .orElseThrow(
            () ->
                new ResponseStatusException(
                    HttpStatus.CONFLICT, "所选设施不在本社区、已停用或类别已变更，请重新选择或手填具体位置。"));
  }

  private JdbcClient.StatementSpec facilities(RepairCategory category, Actor actor, String suffix) {
    return jdbc.sql(
            """
        SELECT id, code, display_name AS name, location, service_category AS category FROM repair_facility
        WHERE community_id = :community AND service_category=:category AND enabled
        """
                + suffix)
        .param("community", actor.communityId())
        .param("category", category.name());
  }

  private void update(RepairOrder order, RepairStatus status, Actor actor, String note) {
    RepairStatus previous = order.getStatus();
    order.moveTo(status, Instant.now());
    event(order, previous, actor, note);
  }

  private void event(RepairOrder order, RepairStatus previous, Actor actor, String note) {
    event(order, previous, actor, note, null);
  }

  private void activity(RepairOrder order, Actor actor, String label, String note) {
    order.touch(Instant.now());
    event(order, order.getStatus(), actor, note, label);
  }

  private void event(
      RepairOrder order, RepairStatus previous, Actor actor, String note, String label) {
    jdbc.sql(
            """
        INSERT INTO repair_event (order_id, from_status, to_status, actor_account_id, actor_role,
          note, occurred_at, action_label)
        VALUES (:order, :previous, :next, :actor, :role, :note, :time, :label)
        """)
        .param("order", order.getId())
        .param("previous", previous == null ? null : previous.name(), Types.VARCHAR)
        .param("next", order.getStatus().name())
        .param("actor", actor.accountId())
        .param("role", actor.role().name())
        .param("note", note)
        .param("label", label, Types.VARCHAR)
        .param("time", order.getUpdatedAt().atOffset(ZoneOffset.UTC))
        .update();
  }

  private void addPhoto(RepairOrder order, ImageStorage.StoredPhoto stored, String purpose) {
    jdbc.sql(
            """
        INSERT INTO repair_photo (order_id, storage_key, media_type, purpose, round_no)
        VALUES (:order, :key, :mediaType, :purpose, :round)
        """)
        .param("order", order.getId())
        .param("round", order.getRoundNo())
        .param("key", stored.key())
        .param("mediaType", stored.mediaType())
        .param("purpose", purpose)
        .update();
  }

  private ResponseStatusException missingOrder() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到可查看的报修工单。");
  }
}
