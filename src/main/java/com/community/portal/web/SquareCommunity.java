package com.community.portal.web;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class SquareCommunity {
  private static final String GROUPS =
      """
      SELECT g.id, g.name, g.description,
        (SELECT count(*) FROM square_group_member m WHERE m.group_id = g.id) AS members,
        EXISTS (SELECT 1 FROM square_group_member m WHERE m.group_id = g.id AND m.resident_id = :actor) AS joined
      FROM square_group g WHERE g.community_id = :community
      """;
  private static final String WISHES =
      """
      SELECT w.id, w.title, w.description, w.status, w.revision, w.created_at, a.display_name AS author,
        (SELECT count(*) FROM square_wish_support s WHERE s.wish_id = w.id) AS supporters,
        EXISTS (SELECT 1 FROM square_wish_support s WHERE s.wish_id = w.id AND s.resident_id = :actor) AS supported
      FROM square_wish w JOIN portal_account a ON a.id = w.author_id WHERE w.community_id = :community
      """;
  private final JdbcClient jdbc;

  SquareCommunity(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public record Group(long id, String name, String description, long members, boolean joined) {}

  public record Wish(
      long id,
      String title,
      String description,
      WishStatus status,
      int revision,
      OffsetDateTime createdAt,
      String author,
      long supporters,
      boolean supported) {}

  public record WishEvent(
      int revision, WishStatus status, String note, String editor, OffsetDateTime createdAt) {}

  public enum WishStatus {
    SUBMITTED("已登记"),
    REVIEWING("处理中"),
    DONE("已完成"),
    DECLINED("暂不办理");
    private final String label;

    WishStatus(String label) {
      this.label = label;
    }

    public String label() {
      return label;
    }

    public boolean finished() {
      return this == DONE || this == DECLINED;
    }
  }

  List<Group> groups(boolean mine, Actor actor) {
    allowReader(actor);
    String membership =
        mine
            ? """
        AND EXISTS (SELECT 1 FROM square_group_member m WHERE m.group_id = g.id AND m.resident_id = :actor)
        """
            : "";
    return asReader(GROUPS + membership + " ORDER BY g.id", actor).query(Group.class).list();
  }

  Group group(long id, Actor actor) {
    allowReader(actor);
    return asReader(GROUPS + " AND g.id = :id", actor)
        .param("id", id)
        .query(Group.class)
        .optional()
        .orElseThrow(() -> missing("群组"));
  }

  void saveGroup(Long id, String name, String description, Actor actor) {
    actor.requireRole(Role.ADMIN);
    String cleanName = FormText.required(name, "群组名称", 80);
    String cleanDescription = FormText.required(description, "群组说明", 1000);
    try {
      if (id == null) {
        scoped(
                """
            INSERT INTO square_group (community_id, name, description) VALUES (:community, :name, :description)
            """,
                actor)
            .param("name", cleanName)
            .param("description", cleanDescription)
            .update();
      } else {
        int updated =
            scoped(
                    """
            UPDATE square_group SET name = :name, description = :description
            WHERE id = :id AND community_id = :community
            """,
                    actor)
                .param("id", id)
                .param("name", cleanName)
                .param("description", cleanDescription)
                .update();
        if (updated != 1) throw missing("群组");
      }
    } catch (DuplicateKeyException duplicate) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "本社区已有同名群组。");
    }
  }

  void join(long id, boolean join, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    group(id, actor);
    if (join) {
      jdbc.sql(
              """
          INSERT INTO square_group_member (group_id, resident_id) VALUES (:id, :actor)
          ON CONFLICT DO NOTHING
          """)
          .param("id", id)
          .param("actor", actor.accountId())
          .update();
    } else {
      jdbc.sql("DELETE FROM square_group_member WHERE group_id = :id AND resident_id = :actor")
          .param("id", id)
          .param("actor", actor.accountId())
          .update();
    }
  }

  List<Wish> wishes(Actor actor) {
    allowReader(actor);
    return asReader(WISHES + " ORDER BY w.created_at DESC, w.id DESC", actor)
        .query(Wish.class)
        .list();
  }

  Wish wish(long id, Actor actor) {
    allowReader(actor);
    return asReader(WISHES + " AND w.id = :id", actor)
        .param("id", id)
        .query(Wish.class)
        .optional()
        .orElseThrow(() -> missing("建议"));
  }

  List<WishEvent> wishHistory(long id, Actor actor) {
    wish(id, actor);
    return jdbc.sql(
            """
        SELECT e.revision, e.status, e.note, a.display_name AS editor, e.created_at
        FROM square_wish_event e JOIN portal_account a ON a.id = e.editor_id
        WHERE e.wish_id = :id ORDER BY e.revision DESC
        """)
        .param("id", id)
        .query(WishEvent.class)
        .list();
  }

  long submitWish(String title, String description, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return scoped(
            """
        INSERT INTO square_wish (community_id, author_id, title, description)
        VALUES (:community, :actor, :title, :description) RETURNING id
        """,
            actor)
        .param("actor", actor.accountId())
        .param("title", FormText.required(title, "建议标题", 100))
        .param("description", FormText.required(description, "建议内容", 1200))
        .query(Long.class)
        .single();
  }

  void support(long id, boolean support, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    wish(id, actor);
    if (support) {
      jdbc.sql(
              """
          INSERT INTO square_wish_support (wish_id, resident_id) VALUES (:id, :actor) ON CONFLICT DO NOTHING
          """)
          .param("id", id)
          .param("actor", actor.accountId())
          .update();
    } else {
      jdbc.sql("DELETE FROM square_wish_support WHERE wish_id = :id AND resident_id = :actor")
          .param("id", id)
          .param("actor", actor.accountId())
          .update();
    }
  }

  @Transactional
  public void progress(long id, int revision, WishStatus status, String note, Actor actor) {
    actor.requireRole(Role.ADMIN);
    wish(id, actor);
    if (status == WishStatus.SUBMITTED)
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择处理状态。");
    String explanation = FormText.required(note, "处理说明或结果", 1000);
    int updated =
        scoped(
                """
        UPDATE square_wish SET status = :status, revision = revision + 1
        WHERE id = :id AND community_id = :community AND revision = :revision
          AND status NOT IN ('DONE', 'DECLINED')
        """,
                actor)
            .param("id", id)
            .param("revision", revision)
            .param("status", status.name())
            .update();
    if (updated != 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "建议已更新或办结，请查看当前处理记录。");
    jdbc.sql(
            """
        INSERT INTO square_wish_event (wish_id, revision, editor_id, status, note)
        VALUES (:id, :revision, :actor, :status, :note)
        """)
        .param("id", id)
        .param("revision", revision + 1)
        .param("actor", actor.accountId())
        .param("status", status.name())
        .param("note", explanation)
        .update();
  }

  private JdbcClient.StatementSpec asReader(String sql, Actor actor) {
    return scoped(sql, actor).param("actor", actor.accountId());
  }

  private JdbcClient.StatementSpec scoped(String sql, Actor actor) {
    return jdbc.sql(sql).param("community", actor.communityId());
  }

  private static void allowReader(Actor actor) {
    if (actor.role() != Role.ADMIN) actor.requireRole(Role.RESIDENT);
  }

  private static ResponseStatusException missing(String type) {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "没有找到本社区可访问的" + type + "。");
  }
}
