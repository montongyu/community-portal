package com.community.portal.repair;

import com.community.portal.identity.Actor;
import com.community.portal.web.FormText;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class RepairFeedback {
  public enum Kind {
    REVIEW("服务评价"),
    COMPLAINT("投诉"),
    REOPEN("问题仍存在");
    public final String label;

    Kind(String label) {
      this.label = label;
    }
  }

  public enum Conclusion {
    CONFIRMED("核查确认"),
    UNSUBSTANTIATED("现有资料未证实");

    public final String label;

    Conclusion(String label) {
      this.label = label;
    }
  }

  public record Entry(
      long id,
      int roundNo,
      Kind kind,
      Integer rating,
      String author,
      String assignee,
      String note,
      OffsetDateTime createdAt,
      OffsetDateTime supersededAt,
      String response,
      String responder,
      OffsetDateTime respondedAt,
      Conclusion conclusion) {}

  private final JdbcClient jdbc;

  RepairFeedback(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  List<Entry> history(long order) {
    return history(order, null);
  }

  List<Entry> history(long order, Long author) {
    return jdbc.sql(
            """
        SELECT f.id, f.round_no, f.kind, f.rating, author.display_name AS author,
          assignee.display_name AS assignee, f.note, f.created_at, f.superseded_at,
          f.response, responder.display_name AS responder, f.responded_at, f.conclusion
        FROM repair_feedback f JOIN portal_account author ON author.id = f.author_account_id
        LEFT JOIN portal_account assignee ON assignee.id = f.assignee_account_id
        LEFT JOIN portal_account responder ON responder.id = f.responded_by
        WHERE f.order_id = :order AND (:author IS NULL OR f.author_account_id = :author) ORDER BY f.id DESC
        """)
        .param("order", order)
        .param("author", author, Types.BIGINT)
        .query(Entry.class)
        .list();
  }

  void add(RepairOrder order, Kind kind, Integer rating, String note, Actor actor) {
    String text = FormText.required(note, kind.label + "说明", 1200);
    if (kind == Kind.REVIEW) {
      if (rating == null || rating < 1 || rating > 5) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择 1 至 5 分。");
      }
      jdbc.sql(
              """
          UPDATE repair_feedback SET superseded_at = CURRENT_TIMESTAMP
          WHERE order_id = :order AND author_account_id = :author
            AND kind = 'REVIEW' AND superseded_at IS NULL
          """)
          .param("order", order.getId())
          .param("author", actor.accountId())
          .update();
    }
    int inserted =
        jdbc.sql(
                """
        INSERT INTO repair_feedback
          (order_id, round_no, author_account_id, assignee_account_id, kind, rating, note)
        VALUES (:order, :round, :author, :assignee, :kind, :rating, :note) ON CONFLICT DO NOTHING
        """)
            .param("order", order.getId())
            .param("round", order.getRoundNo())
            .param("author", actor.accountId())
            .param("assignee", order.getAssigneeAccountId(), Types.BIGINT)
            .param("kind", kind.name())
            .param("rating", kind == Kind.REVIEW ? rating : null, Types.INTEGER)
            .param("note", text)
            .update();
    if (inserted == 0) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "已有待核查的重新处理申请。");
    }
  }

  Kind respond(RepairOrder order, long id, String note, Conclusion conclusion, Actor actor) {
    return jdbc.sql(
            """
        UPDATE repair_feedback SET response = :note, responded_at = CURRENT_TIMESTAMP,
          responded_by = :actor, conclusion = :conclusion
        WHERE order_id = :order AND id = :id AND kind IN ('COMPLAINT', 'REOPEN')
          AND responded_at IS NULL
        RETURNING kind
        """)
        .param("note", FormText.required(note, "社区核查答复", 1200))
        .param("conclusion", conclusion == null ? null : conclusion.name(), Types.VARCHAR)
        .param("actor", actor.accountId())
        .param("order", order.getId())
        .param("id", id)
        .query(Kind.class)
        .optional()
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "该事项不存在或已有核查答复。"));
  }
}
