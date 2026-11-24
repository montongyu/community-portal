package com.community.portal.pet;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.pet.PetTypes.State;
import com.community.portal.web.FormText;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PetRefusals {
  public enum Decision {
    APPROVED("已同意"),
    REJECTED("已驳回");
    public final String label;

    Decision(String label) {
      this.label = label;
    }
  }

  public record Entry(
      long id,
      long taskId,
      String carer,
      String reason,
      OffsetDateTime submittedAt,
      Decision decision,
      String reviewNote,
      String reviewer,
      OffsetDateTime reviewedAt) {
    public String status() {
      return decision == null ? "待处理" : decision.label;
    }
  }

  private static final String SELECT =
      """
      SELECT f.id, f.task_id, a.display_name AS carer, f.reason, f.submitted_at,
        f.decision, f.review_note, reviewer.display_name AS reviewer, f.reviewed_at
      FROM pet_dispatch_refusal f JOIN pet_task t ON t.id = f.task_id
      JOIN portal_account a ON a.id = f.carer_id
      LEFT JOIN portal_account reviewer ON reviewer.id = f.reviewed_by
      WHERE t.community_id = :community
      """;
  private final JdbcClient jdbc;
  private final PetCare pets;

  PetRefusals(JdbcClient jdbc, PetCare pets) {
    this.jdbc = jdbc;
    this.pets = pets;
  }

  List<Entry> history(PetCare.Detail detail, Actor actor) {
    boolean carer = actor.role() == Role.CARER;
    if (!carer && !detail.canManage()) return List.of();
    var query =
        jdbc.sql(
                SELECT
                    + " AND f.task_id = :task"
                    + (carer ? " AND f.carer_id = :carer" : "")
                    + " ORDER BY f.id DESC")
            .param("community", actor.communityId())
            .param("task", detail.task().id());
    if (carer) query.param("carer", actor.accountId());
    return query.query(Entry.class).list();
  }

  public List<Entry> managed(Actor actor) {
    actor.requireRole(Role.ADMIN);
    return jdbc.sql(SELECT + " ORDER BY (f.decision IS NOT NULL), f.id DESC")
        .param("community", actor.communityId())
        .query(Entry.class)
        .list();
  }

  @Transactional
  void submit(long id, String reason, Actor actor) {
    actor.requireRole(Role.CARER);
    var task = pets.task(id, actor, true);
    pets.selected(task, actor);
    if (task.state() != State.CONFIRMED && task.state() != State.ARRIVED) {
      throw PetCare.conflict("到访结束后请使用异常处理入口。");
    }
    if (jdbc.sql(
                """
        INSERT INTO pet_dispatch_refusal (task_id,carer_id,reason) VALUES (:task,:carer,:reason)
        ON CONFLICT (task_id) WHERE decision IS NULL DO NOTHING
        """)
            .param("task", id)
            .param("carer", actor.accountId())
            .param("reason", FormText.required(reason, "申请理由", 500))
            .update()
        != 1) {
      throw PetCare.conflict("此任务已有待处理的拒绝派单申请。");
    }
  }

  Entry managedEntry(long id, Actor actor) {
    actor.requireRole(Role.ADMIN);
    return jdbc.sql(SELECT + " AND f.id = :id")
        .param("community", actor.communityId())
        .param("id", id)
        .query(Entry.class)
        .optional()
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到拒绝派单申请。"));
  }

  @Transactional
  void recordDecision(long id, Decision decision, String note, Actor actor) {
    var entry = managedEntry(id, actor);
    pets.task(entry.taskId(), actor, true);
    if (jdbc.sql(
                """
        UPDATE pet_dispatch_refusal SET decision = :decision, review_note = :note,
          reviewed_by = :actor, reviewed_at = clock_timestamp()
        WHERE id = :id AND decision IS NULL
        """)
            .param("id", id)
            .param("decision", decision.name())
            .param("actor", actor.accountId())
            .param("note", FormText.required(note, "处理意见", 500))
            .update()
        != 1) {
      throw PetCare.conflict("此申请已处理。");
    }
  }
}
