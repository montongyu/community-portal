package com.community.portal.web;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class SquarePosts {
  static final List<String> CATEGORIES = List.of("社区活动", "邻里交流", "邻里互助");
  private static final String SELECT =
      """
      SELECT p.id, p.title, p.body, p.category, p.tags, p.status, p.created_at,
             a.display_name AS author, reviewer.display_name AS reviewer,
             r.reviewed_at, r.reason
      FROM square_post p JOIN portal_account a ON a.id = p.author_id
      LEFT JOIN square_post_review r ON r.post_id = p.id
      LEFT JOIN portal_account reviewer ON reviewer.id = r.reviewer_id
      WHERE p.community_id = :community
      """;
  private static final String ORDER = " ORDER BY p.created_at DESC, p.id DESC";
  private final JdbcClient jdbc;

  SquarePosts(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public record Post(
      long id,
      String title,
      String body,
      String category,
      String tags,
      Status status,
      OffsetDateTime createdAt,
      String author,
      String reviewer,
      OffsetDateTime reviewedAt,
      String reason) {
    public String slug() {
      return "post-" + id;
    }

    public List<String> tagList() {
      return tags.isEmpty() ? List.of() : List.of(tags.split("、"));
    }
  }

  public enum Status {
    PENDING("待审核"),
    APPROVED("已通过"),
    REJECTED("已驳回");

    private final String label;

    Status(String label) {
      this.label = label;
    }

    public String label() {
      return label;
    }
  }

  List<Post> published(Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return scoped(SELECT + " AND p.status = 'APPROVED'" + ORDER, actor).query(Post.class).list();
  }

  List<Post> mine(Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return scoped(SELECT + " AND p.author_id = :author" + ORDER, actor)
        .param("author", actor.accountId())
        .query(Post.class)
        .list();
  }

  Post residentPost(long id, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return scoped(
            SELECT + " AND p.id = :id AND (p.status = 'APPROVED' OR p.author_id = :author)", actor)
        .param("id", id)
        .param("author", actor.accountId())
        .query(Post.class)
        .optional()
        .orElseThrow(SquarePosts::notFound);
  }

  List<Post> reviewQueue(Actor actor) {
    actor.requireRole(Role.ADMIN);
    return scoped(
            SELECT + " ORDER BY (p.status = 'PENDING') DESC, p.created_at DESC, p.id DESC", actor)
        .query(Post.class)
        .list();
  }

  Post reviewPost(long id, Actor actor) {
    actor.requireRole(Role.ADMIN);
    return scoped(SELECT + " AND p.id = :id", actor)
        .param("id", id)
        .query(Post.class)
        .optional()
        .orElseThrow(SquarePosts::notFound);
  }

  long publish(String title, String body, String category, String tags, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (!CATEGORIES.contains(category)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择有效分类。");
    }
    String tagInput = FormText.optional(tags, "标签", 80);
    String tagList =
        String.join(
            "、",
            Arrays.stream(tagInput.split("[、,，]"))
                .map(String::strip)
                .filter(tag -> !tag.isEmpty())
                .distinct()
                .toList());
    return jdbc.sql(
            """
        INSERT INTO square_post (community_id, author_id, title, body, category, tags)
        VALUES (:community, :author, :title, :body, :category, :tags) RETURNING id
        """)
        .param("community", actor.communityId())
        .param("author", actor.accountId())
        .param("title", FormText.required(title, "标题", 100))
        .param("body", FormText.required(body, "正文", 1500))
        .param("category", category)
        .param("tags", tagList)
        .query(Long.class)
        .single();
  }

  @Transactional
  public void review(long id, Status decision, String reason, Actor actor) {
    Post post = reviewPost(id, actor);
    if (post.status() != Status.PENDING) {
      throw alreadyReviewed();
    }
    if (decision != Status.APPROVED && decision != Status.REJECTED) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择通过或驳回。");
    }
    String explanation =
        decision == Status.REJECTED
            ? FormText.required(reason, "驳回原因", 500)
            : FormText.optional(reason, "审核说明", 500);
    int updated =
        scoped(
                """
        UPDATE square_post SET status = :decision
        WHERE community_id = :community AND id = :id AND status = 'PENDING'
        """,
                actor)
            .param("id", id)
            .param("decision", decision.name())
            .update();
    if (updated != 1) {
      throw alreadyReviewed();
    }
    jdbc.sql(
            """
        INSERT INTO square_post_review (post_id, reviewer_id, decision, reason)
        VALUES (:id, :reviewer, :decision, :reason)
        """)
        .param("id", id)
        .param("reviewer", actor.accountId())
        .param("decision", decision.name())
        .param("reason", explanation)
        .update();
  }

  private JdbcClient.StatementSpec scoped(String sql, Actor actor) {
    return jdbc.sql(sql).param("community", actor.communityId());
  }

  private static ResponseStatusException notFound() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "没有找到可查看的帖子。");
  }

  private static ResponseStatusException alreadyReviewed() {
    return new ResponseStatusException(HttpStatus.CONFLICT, "帖子已完成审核，请返回审核详情查看当前结果。");
  }
}
