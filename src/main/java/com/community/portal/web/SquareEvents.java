package com.community.portal.web;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import java.sql.Types;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class SquareEvents {
  private static final String EVENTS =
      """
      SELECT e.id, e.name, e.description, e.location, e.starts_at, e.ends_at,
        e.capacity, e.cancelled_at,
        (SELECT count(*) FROM square_event_signup s
         WHERE s.event_id=e.id AND s.withdrawn_at IS NULL) AS signed_count,
        EXISTS (SELECT 1 FROM square_event_signup s
         WHERE s.event_id=e.id AND s.resident_id=:actor AND s.withdrawn_at IS NULL) AS joined
      FROM square_event e WHERE e.community_id=:community
      """;

  private final JdbcClient jdbc;
  private final ZoneId zone;

  SquareEvents(JdbcClient jdbc, ZoneId zone) {
    this.jdbc = jdbc;
    this.zone = zone;
  }

  enum CapacityMode {
    UNLIMITED,
    LIMITED
  }

  public record Form(
      String name,
      String description,
      String location,
      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startsAt,
      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime endsAt,
      CapacityMode capacityMode,
      Integer capacity) {}

  public record Event(
      long id,
      String name,
      String description,
      String location,
      OffsetDateTime startsAt,
      OffsetDateTime endsAt,
      Integer capacity,
      OffsetDateTime cancelledAt,
      long signedCount,
      boolean joined) {
    public boolean open(OffsetDateTime now) {
      return cancelledAt == null && startsAt.isAfter(now);
    }

    public boolean full() {
      return capacity != null && signedCount >= capacity;
    }

    public String status(OffsetDateTime now) {
      if (cancelledAt != null) return "活动已取消";
      if (!endsAt.isAfter(now)) return "活动已结束";
      if (!startsAt.isAfter(now)) return "活动已开始";
      return full() ? "名额已满" : "报名中";
    }
  }

  public record Entry(String displayName, OffsetDateTime signedAt, OffsetDateTime withdrawnAt) {}

  public record SignupHistory(String displayName, String action, OffsetDateTime occurredAt) {}

  public record AdminDetail(Event event, List<Entry> entries, List<SignupHistory> history) {}

  private record LockedEvent(
      OffsetDateTime startsAt, Integer capacity, OffsetDateTime cancelledAt) {}

  OffsetDateTime now() {
    return OffsetDateTime.now(zone);
  }

  List<Event> residentList(boolean mine, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    String membership =
        mine
            ? """
      AND EXISTS (SELECT 1 FROM square_event_signup s
        WHERE s.event_id=e.id AND s.resident_id=:actor AND s.withdrawn_at IS NULL)
      """
            : "";
    return list(membership, actor);
  }

  Event residentDetail(long id, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return detail(id, actor);
  }

  List<Event> adminList(Actor actor) {
    actor.requireRole(Role.ADMIN);
    return list("", actor);
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public AdminDetail adminDetail(long id, Actor actor) {
    actor.requireRole(Role.ADMIN);
    Event event = detail(id, actor);
    var entries =
        jdbc.sql(
                """
        SELECT a.display_name, s.signed_at, s.withdrawn_at FROM square_event_signup s
        JOIN portal_account a ON a.id=s.resident_id WHERE s.event_id=:id
        ORDER BY s.withdrawn_at NULLS FIRST, s.signed_at, s.resident_id
        """)
            .param("id", id)
            .query(Entry.class)
            .list();
    var history =
        jdbc.sql(
                """
        SELECT a.display_name, h.action, h.occurred_at FROM square_event_signup_history h
        JOIN portal_account a ON a.id=h.resident_id WHERE h.event_id=:id
        ORDER BY h.occurred_at DESC, h.id DESC
        """)
            .param("id", id)
            .query(SignupHistory.class)
            .list();
    return new AdminDetail(event, entries, history);
  }

  long create(Form form, Actor actor) {
    actor.requireRole(Role.ADMIN);
    return withForm(
            scoped(
                    """
        INSERT INTO square_event (community_id, name, description, location, starts_at, ends_at, capacity, created_by)
        VALUES (:community, :name, :description, :location, :start, :end, :capacity, :creator)
        RETURNING id
        """,
                    actor)
                .param("creator", actor.accountId()),
            form)
        .query(Long.class)
        .single();
  }

  @Transactional
  public void edit(long id, Form form, Actor actor) {
    actor.requireRole(Role.ADMIN);
    LockedEvent event = lock(id, actor);
    if (event.cancelledAt() != null) throw conflict("活动已取消，无法修改。");
    var params =
        withForm(
            scoped(
                    """
        UPDATE square_event SET name=:name, description=:description, location=:location,
          starts_at=:start, ends_at=:end, capacity=:capacity WHERE id=:id AND community_id=:community
        """,
                    actor)
                .param("id", id),
            form);
    OffsetDateTime now = now();
    if (!event.startsAt().isAfter(now) && toTime(form.startsAt()).isAfter(now)) {
      throw conflict("活动已开始，不能修改为未来时段重新开放报名。");
    }
    if (form.capacityMode() == CapacityMode.LIMITED) {
      long count = signedCount(id);
      if (count > form.capacity()) {
        throw conflict("目前已有 " + count + " 人报名，人数上限不能低于已报名人数。");
      }
    }
    params.update();
  }

  @Transactional
  public void cancel(long id, Actor actor) {
    actor.requireRole(Role.ADMIN);
    if (lock(id, actor).cancelledAt() == null) {
      scoped(
              "UPDATE square_event SET cancelled_at=:now WHERE id=:id AND community_id=:community",
              actor)
          .param("id", id)
          .param("now", now())
          .update();
    }
  }

  @Transactional
  public void signup(long id, boolean join, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    // Signup, capacity changes and cancellation all lock this event before inspecting signup rows.
    LockedEvent event = lock(id, actor);
    boolean joined =
        jdbc.sql(
                """
        SELECT EXISTS(SELECT 1 FROM square_event_signup
          WHERE event_id=:id AND resident_id=:actor AND withdrawn_at IS NULL)
        """)
            .param("id", id)
            .param("actor", actor.accountId())
            .query(Boolean.class)
            .single();
    if (joined == join) return;
    if (event.cancelledAt() != null) throw conflict("活动已取消，报名历史会保留。");
    OffsetDateTime now = now();
    if (!event.startsAt().isAfter(now)) throw conflict("活动已开始，报名及取消报名已截止。");
    if (join) {
      if (event.capacity() != null && signedCount(id) >= event.capacity()) {
        throw conflict("名额已满，可稍后查看是否有空位。");
      }
      jdbc.sql(
              """
          INSERT INTO square_event_signup (event_id, resident_id, signed_at) VALUES (:id,:actor,:now)
          ON CONFLICT (event_id,resident_id) DO UPDATE SET signed_at=EXCLUDED.signed_at, withdrawn_at=NULL
          """)
          .param("id", id)
          .param("actor", actor.accountId())
          .param("now", now)
          .update();
    } else {
      jdbc.sql(
              """
          UPDATE square_event_signup SET withdrawn_at=:now
          WHERE event_id=:id AND resident_id=:actor AND withdrawn_at IS NULL
          """)
          .param("id", id)
          .param("actor", actor.accountId())
          .param("now", now)
          .update();
    }
    jdbc.sql(
            """
        INSERT INTO square_event_signup_history (event_id, resident_id, action, occurred_at)
        VALUES (:id, :actor, :action, :now)
        """)
        .param("id", id)
        .param("actor", actor.accountId())
        .param("action", join ? "JOINED" : "WITHDRAWN")
        .param("now", now)
        .update();
  }

  private List<Event> list(String filter, Actor actor) {
    return scoped(EVENTS + filter + " ORDER BY e.created_at DESC, e.id DESC", actor)
        .param("actor", actor.accountId())
        .query(Event.class)
        .list();
  }

  private Event detail(long id, Actor actor) {
    return scoped(EVENTS + " AND e.id=:id", actor)
        .param("actor", actor.accountId())
        .param("id", id)
        .query(Event.class)
        .optional()
        .orElseThrow(SquareEvents::notFound);
  }

  private LockedEvent lock(long id, Actor actor) {
    return scoped(
            """
        SELECT starts_at, capacity, cancelled_at FROM square_event
        WHERE id=:id AND community_id=:community FOR UPDATE
        """,
            actor)
        .param("id", id)
        .query(LockedEvent.class)
        .optional()
        .orElseThrow(SquareEvents::notFound);
  }

  private long signedCount(long id) {
    return jdbc.sql(
            "SELECT count(*) FROM square_event_signup WHERE event_id=:id AND withdrawn_at IS NULL")
        .param("id", id)
        .query(Long.class)
        .single();
  }

  private JdbcClient.StatementSpec scoped(String sql, Actor actor) {
    return jdbc.sql(sql).param("community", actor.communityId());
  }

  private JdbcClient.StatementSpec withForm(JdbcClient.StatementSpec query, Form form) {
    if (form.startsAt() == null
        || form.endsAt() == null
        || !form.endsAt().isAfter(form.startsAt())) {
      throw bad("请让活动结束时间晚于开始时间。");
    }
    if (form.capacityMode() == null) throw bad("请选择活动人数方式。");
    Integer capacity = form.capacityMode() == CapacityMode.LIMITED ? form.capacity() : null;
    if (form.capacityMode() == CapacityMode.LIMITED && (capacity == null || capacity < 1)) {
      throw bad("人数上限须为正整数。");
    }
    return query
        .param("name", required(form.name(), "活动名称", 100))
        .param("description", required(form.description(), "活动说明", 1500))
        .param("location", required(form.location(), "活动地点", 160))
        .param("start", toTime(form.startsAt()))
        .param("end", toTime(form.endsAt()))
        .param("capacity", capacity, Types.INTEGER);
  }

  private OffsetDateTime toTime(LocalDateTime time) {
    return time.atZone(zone).toOffsetDateTime();
  }

  private static String required(String value, String label, int length) {
    return FormText.required(FormText.trimWhitespace(value), label, length);
  }

  private static ResponseStatusException notFound() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到可查看的活动。");
  }

  private static ResponseStatusException bad(String message) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
  }

  private static ResponseStatusException conflict(String message) {
    return new ResponseStatusException(HttpStatus.CONFLICT, message);
  }
}
