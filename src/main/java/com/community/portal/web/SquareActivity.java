package com.community.portal.web;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class SquareActivity {
  static final int COURSE_RANKING_DAYS = 30;
  private static final String REPORTS =
      """
      SELECT g.id, g.post_id, g.version, g.reply_id, v.title, reply.body AS reply_body,
             reporter.display_name AS reporter, g.evidence, g.created_at, g.resolution, g.resolved_at,
             reviewer.display_name AS reviewer
      FROM square_report g JOIN square_post p ON p.id = g.post_id
      JOIN square_post_version v ON v.post_id = g.post_id AND v.version = g.version
      LEFT JOIN square_reply reply ON reply.id = g.reply_id
      JOIN portal_account reporter ON reporter.id = g.reporter_id
      LEFT JOIN portal_account reviewer ON reviewer.id = g.reviewer_id
      WHERE p.community_id = :community
      """;
  private final JdbcClient jdbc;

  SquareActivity(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public record Comment(
      long id,
      long postId,
      long authorId,
      Long parentId,
      int depth,
      String author,
      String avatar,
      String body,
      OffsetDateTime createdAt,
      long likes,
      boolean liked,
      OffsetDateTime pinnedAt) {}

  record Vote(long postId, int amount, boolean liked) {}

  record Score(long accountId, String name, String avatar, int points) {}

  List<Score> ranking(Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return scoped(
            """
        WITH events AS (
          SELECT p.author_id AS account, 2 AS points
          FROM square_vote v JOIN square_post p ON p.id = v.post_id
          WHERE p.community_id = :community AND p.deleted_at IS NULL AND p.published_version IS NOT NULL
            AND v.voter_id <> p.author_id AND v.created_at >= now() - :days * interval '1 day'
          UNION ALL
          SELECT r.author_id AS account, 1 AS points
          FROM square_reply r JOIN square_post p ON p.id = r.post_id
          WHERE p.community_id = :community AND p.deleted_at IS NULL AND p.published_version IS NOT NULL
            AND r.created_at >= now() - :days * interval '1 day'
        )
        SELECT a.id AS account_id, a.display_name AS name,
          COALESCE('upload-' || av.storage_key, a.avatar_id) AS avatar, sum(e.points)::integer AS points
        FROM events e JOIN portal_account a ON a.id = e.account
        LEFT JOIN account_avatar_image av ON av.account_id = a.id AND a.account_status = 'ENABLED'
        GROUP BY a.id, a.display_name, a.avatar_id, av.storage_key ORDER BY points DESC, a.id LIMIT 10
        """,
            actor)
        .param("days", COURSE_RANKING_DAYS)
        .query(Score.class)
        .list();
  }

  record Snapshot(List<Comment> comments, List<Vote> votes) {}

  record Engagement(boolean liked, long count) {}

  public record Report(
      long id,
      long postId,
      int version,
      Long replyId,
      String title,
      String replyBody,
      String reporter,
      String evidence,
      OffsetDateTime createdAt,
      String resolution,
      OffsetDateTime resolvedAt,
      String reviewer) {}

  Snapshot snapshot(Actor actor) {
    actor.requireRole(Role.RESIDENT);
    List<Comment> comments =
        scoped(
                """
        SELECT r.id, r.post_id, r.author_id, r.parent_id, r.depth, a.display_name AS author,
               COALESCE('upload-' || av.storage_key, a.avatar_id) AS avatar,
               r.body, r.created_at, votes.likes, votes.liked, pin.pinned_at
        FROM square_reply r JOIN square_post p ON p.id = r.post_id
        JOIN portal_account a ON a.id = r.author_id
        LEFT JOIN account_avatar_image av ON av.account_id = a.id AND a.account_status = 'ENABLED'
        LEFT JOIN square_reply_pin pin ON pin.post_id = r.post_id AND pin.reply_id = r.id
        CROSS JOIN LATERAL (
          SELECT count(*) AS likes, COALESCE(bool_or(voter_id = :actor), false) AS liked
          FROM square_reply_like WHERE reply_id = r.id
        ) votes
        WHERE p.community_id = :community AND p.deleted_at IS NULL AND p.published_version IS NOT NULL
        ORDER BY r.created_at, r.id
        """,
                actor)
            .param("actor", actor.accountId())
            .query(Comment.class)
            .list();
    List<Vote> votes =
        scoped(
                """
        SELECT v.post_id, count(*)::integer AS amount, bool_or(v.voter_id = :actor) AS liked
        FROM square_vote v JOIN square_post p ON p.id = v.post_id
        WHERE p.community_id = :community AND p.deleted_at IS NULL AND p.published_version IS NOT NULL
        GROUP BY v.post_id
        """,
                actor)
            .param("actor", actor.accountId())
            .query(Vote.class)
            .list();
    return new Snapshot(comments, votes);
  }

  @Transactional
  public long reply(long id, Long parentId, String body, UUID key, Actor actor) {
    requirePublic(id, actor);
    int depth = parentId == null ? 0 : depth(id, parentId) + 1;
    if (depth > 3) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "回复最多嵌套三层。");
    return replyKey(
            jdbc.sql(
                    """
        INSERT INTO square_reply (post_id, author_id, parent_id, depth, body, submission_key)
        VALUES (:post, :author, :parent, :depth, :body, :key) ON CONFLICT DO NOTHING RETURNING id
        """)
                .param("depth", depth)
                .param("body", FormText.required(body, "回复正文", 1200)),
            id,
            parentId,
            key,
            actor)
        .query(Long.class)
        .optional()
        .orElseGet(
            () ->
                replyKey(
                        jdbc.sql(
                            """
            SELECT id FROM square_reply WHERE post_id = :post AND author_id = :author
              AND parent_id IS NOT DISTINCT FROM :parent AND submission_key = :key
            """),
                        id,
                        parentId,
                        key,
                        actor)
                    .query(Long.class)
                    .single());
  }

  private JdbcClient.StatementSpec replyKey(
      JdbcClient.StatementSpec sql, long id, Long parent, UUID key, Actor actor) {
    return sql.param("post", id)
        .param("author", actor.accountId())
        .param("parent", parent, Types.BIGINT)
        .param("key", key);
  }

  @Transactional
  public Engagement vote(long id, boolean support, Actor actor) {
    requirePublic(id, actor);
    if (support)
      jdbc.sql(
              """
        INSERT INTO square_vote (post_id, voter_id) VALUES (:post, :actor) ON CONFLICT DO NOTHING
        """)
          .param("post", id)
          .param("actor", actor.accountId())
          .update();
    else
      jdbc.sql("DELETE FROM square_vote WHERE post_id = :post AND voter_id = :actor")
          .param("post", id)
          .param("actor", actor.accountId())
          .update();
    return jdbc.sql(
            """
        SELECT COALESCE(bool_or(voter_id = :actor), false) AS liked, count(*) AS count
        FROM square_vote WHERE post_id = :post
        """)
        .param("post", id)
        .param("actor", actor.accountId())
        .query(Engagement.class)
        .single();
  }

  @Transactional
  public Engagement replyVote(long id, long replyId, boolean support, Actor actor) {
    requirePublic(id, actor);
    depth(id, replyId);
    String change =
        support
            ? "INSERT INTO square_reply_like (reply_id, voter_id) VALUES (:reply, :actor) ON CONFLICT DO NOTHING"
            : "DELETE FROM square_reply_like WHERE reply_id = :reply AND voter_id = :actor";
    jdbc.sql(change).param("reply", replyId).param("actor", actor.accountId()).update();
    return jdbc.sql(
            """
        SELECT COALESCE(bool_or(voter_id = :actor), false) AS liked, count(*) AS count
        FROM square_reply_like WHERE reply_id = :reply
        """)
        .param("reply", replyId)
        .param("actor", actor.accountId())
        .query(Engagement.class)
        .single();
  }

  @Transactional
  public void pin(long id, long replyId, boolean pinned, Actor actor) {
    PublicPost post = requirePublic(id, actor);
    if (post.authorId() != actor.accountId()) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅话题作者可以置顶回复。");
    }
    depth(id, replyId);
    if (pinned) {
      jdbc.sql(
              """
          INSERT INTO square_reply_pin (post_id, reply_id, pinned_by)
          VALUES (:post, :reply, :actor) ON CONFLICT DO NOTHING
          """)
          .param("post", id)
          .param("reply", replyId)
          .param("actor", actor.accountId())
          .update();
    } else {
      jdbc.sql("DELETE FROM square_reply_pin WHERE post_id = :post AND reply_id = :reply")
          .param("post", id)
          .param("reply", replyId)
          .update();
    }
  }

  @Transactional
  public void report(long id, int version, Long replyId, String evidence, Actor actor) {
    int published = requirePublic(id, actor).publishedVersion();
    if (published != version)
      throw new ResponseStatusException(HttpStatus.CONFLICT, "公开版本已更新，请刷新后提交举报。");
    if (replyId != null) depth(id, replyId);
    jdbc.sql(
            """
        INSERT INTO square_report (post_id, version, reply_id, reporter_id, evidence)
        VALUES (:post, :version, :reply, :reporter, :evidence) ON CONFLICT DO NOTHING
        """)
        .param("post", id)
        .param("version", version)
        .param("reply", replyId, Types.BIGINT)
        .param("reporter", actor.accountId())
        .param("evidence", FormText.required(evidence, "证据说明", 1000))
        .update();
  }

  List<Report> reports(Actor actor) {
    actor.requireRole(Role.ADMIN);
    return scoped(
            REPORTS + " ORDER BY (g.resolved_at IS NULL) DESC, g.created_at DESC, g.id DESC", actor)
        .query(Report.class)
        .list();
  }

  public record AuditReply(
      long id, Long parentId, String author, String body, long likes, boolean formerBest) {}

  public record AuditVote(String voter, OffsetDateTime createdAt) {}

  public record Audit(List<AuditReply> replies, List<AuditVote> votes, List<Report> reports) {}

  Audit audit(long id, Actor actor) {
    actor.requireRole(Role.ADMIN);
    List<AuditReply> replies =
        scoped(
                """
        SELECT r.id, r.parent_id, a.display_name AS author, r.body,
          (SELECT count(*) FROM square_reply_like v WHERE v.reply_id = r.id) AS likes,
          EXISTS (SELECT 1 FROM square_best_answer b WHERE b.post_id = p.id AND b.reply_id = r.id) AS former_best
        FROM square_reply r JOIN square_post p ON p.id = r.post_id
        JOIN portal_account a ON a.id = r.author_id
        WHERE p.id = :post AND p.community_id = :community
        ORDER BY r.created_at, r.id
        """,
                actor)
            .param("post", id)
            .query(AuditReply.class)
            .list();
    List<AuditVote> votes =
        scoped(
                """
        SELECT a.display_name AS voter, v.created_at
        FROM square_vote v JOIN square_post p ON p.id = v.post_id
        JOIN portal_account a ON a.id = v.voter_id
        WHERE p.id = :post AND p.community_id = :community ORDER BY v.created_at
        """,
                actor)
            .param("post", id)
            .query(AuditVote.class)
            .list();
    List<Report> reports =
        scoped(REPORTS + " AND p.id = :post ORDER BY g.created_at", actor)
            .param("post", id)
            .query(Report.class)
            .list();
    return new Audit(replies, votes, reports);
  }

  Report reportDetail(long id, Actor actor) {
    actor.requireRole(Role.ADMIN);
    return scoped(REPORTS + " AND g.id = :id", actor)
        .param("id", id)
        .query(Report.class)
        .optional()
        .orElseThrow(SquareActivity::reportMissing);
  }

  void resolve(long id, String result, Actor actor) {
    reportDetail(id, actor);
    int updated =
        scoped(
                """
        UPDATE square_report g SET reviewer_id = :actor, resolution = :result, resolved_at = clock_timestamp()
        FROM square_post p WHERE p.id = g.post_id AND p.community_id = :community
          AND g.id = :id AND g.resolved_at IS NULL
        """,
                actor)
            .param("id", id)
            .param("actor", actor.accountId())
            .param("result", FormText.required(result, "处理结果", 1000))
            .update();
    if (updated != 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "举报已处理，请返回查看结果。");
  }

  private record PublicPost(int publishedVersion, long authorId) {}

  private PublicPost requirePublic(long id, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return scoped(
            """
        SELECT published_version, author_id FROM square_post
        WHERE id = :post AND community_id = :community AND deleted_at IS NULL
          AND published_version IS NOT NULL FOR UPDATE
        """,
            actor)
        .param("post", id)
        .query(PublicPost.class)
        .optional()
        .orElseThrow(SquarePosts::notFound);
  }

  private int depth(long post, long reply) {
    return jdbc.sql("SELECT depth FROM square_reply WHERE post_id = :post AND id = :reply")
        .param("post", post)
        .param("reply", reply)
        .query(Integer.class)
        .optional()
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "没有找到本话题的回复。"));
  }

  private JdbcClient.StatementSpec scoped(String sql, Actor actor) {
    return jdbc.sql(sql).param("community", actor.communityId());
  }

  private static ResponseStatusException reportMissing() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "没有找到可查看的举报。");
  }
}
