package com.community.portal.pet;

import com.community.portal.household.FamilyPermission.Action;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.pet.PetTypes.State;
import com.community.portal.web.FormText;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class PetRescheduling {
  public enum Decision {
    ACCEPTED("已确认"),
    REJECTED("已拒绝"),
    WITHDRAWN("已撤回");
    public final String label;

    Decision(String label) {
      this.label = label;
    }
  }

  public record Form(
      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime start,
      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime end,
      String reason) {}

  public record Change(
      long id,
      int versionNo,
      long applicationId,
      long proposerId,
      Role proposerRole,
      String proposer,
      OffsetDateTime oldStart,
      OffsetDateTime oldEnd,
      OffsetDateTime startsAt,
      OffsetDateTime endsAt,
      OffsetDateTime windowEnd,
      String reason,
      OffsetDateTime proposedAt,
      Decision decision,
      String decisionNote,
      String responder,
      OffsetDateTime decidedAt) {}

  public record Panel(
      List<Change> history,
      boolean canPropose,
      boolean canDecide,
      boolean canWithdraw,
      boolean openForDecision) {}

  private static final String HISTORY =
      """
      SELECT q.id,q.version_no,q.application_id,q.proposer_id,q.proposer_role,p.display_name AS proposer,
        old.starts_at AS old_start,old.ends_at AS old_end,q.starts_at,q.ends_at,q.window_end,
        q.reason,q.proposed_at,q.decision,q.decision_note,d.display_name AS responder,q.decided_at
      FROM pet_reschedule q JOIN portal_account p ON p.id = q.proposer_id
        LEFT JOIN portal_account d ON d.id = q.decided_by
        CROSS JOIN LATERAL jsonb_populate_record(NULL::pet_agreement,q.original) old
      WHERE q.task_id = :task
      """;
  private final JdbcClient jdbc;
  private final PetCare pets;
  private final ZoneId zone;

  PetRescheduling(JdbcClient jdbc, PetCare pets, ZoneId zone) {
    this.jdbc = jdbc;
    this.pets = pets;
    this.zone = zone;
  }

  Panel panel(PetCare.Detail detail, Actor actor) {
    long id = detail.task().id();
    if (detail.recurring() || !pets.caseParticipant(id, actor)) {
      return new Panel(List.of(), false, false, false, false);
    }
    var history =
        jdbc.sql(HISTORY + " ORDER BY q.id DESC").param("task", id).query(Change.class).list();
    boolean eligible =
        detail.task().state() == State.CONFIRMED
            && detail.agreement().startsAt().isAfter(OffsetDateTime.now(zone))
            && (actor.role() == Role.CARER
                || pets.allowed(pets.task(id, actor, false), Action.RESCHEDULE, actor));
    var pending = history.stream().filter(row -> row.decision() == null).findFirst().orElse(null);
    return new Panel(
        history,
        eligible && pending == null,
        eligible && pending != null && pending.proposerRole() != actor.role(),
        eligible && pending != null && canWithdraw(id, pending, actor),
        pending != null
            && detail.task().state() == State.CONFIRMED
            && detail.agreement().startsAt().isAfter(OffsetDateTime.now(zone)));
  }

  @Transactional
  public void propose(long id, Form form, Actor actor) {
    var task = authorized(id, actor, true);
    var slot = slot(task, form);
    var start = slot.start();
    var end = slot.end();
    var window = slot.windowEnd();
    var worker = pets.application(task, task.selectedId());
    pets.checkAppointment(task, worker.carerId(), start, end, actor);
    if (jdbc.sql(
                """
        INSERT INTO pet_reschedule (task_id, application_id, version_no, original, starts_at,
          ends_at, window_end, proposer_id, proposer_role, reason)
        SELECT a.task_id,a.application_id,a.version,to_jsonb(a),:start,:end,:window,:actor,:role,:reason
        FROM pet_agreement a WHERE a.task_id = :task ON CONFLICT DO NOTHING
        """)
            .param("task", id)
            .param("start", start)
            .param("end", end)
            .param("window", window)
            .param("actor", actor.accountId())
            .param("role", actor.role().name())
            .param("reason", FormText.required(form.reason(), "改约原因", 300))
            .update()
        != 1) {
      throw PetCare.conflict("本次照护已有待确认改约。");
    }
    pets.event(id, actor, "提出单次改约，等待另一方确认。");
  }

  @Transactional
  public void decide(long id, long changeId, Decision decision, String note, Actor actor) {
    var task = authorized(id, actor, true);
    var change =
        jdbc.sql(HISTORY + " AND q.id = :id")
            .param("task", id)
            .param("id", changeId)
            .query(Change.class)
            .optional()
            .orElseThrow(pets::missing);
    if (change.decision() != null || decision == null) {
      throw PetCare.conflict("此提案已处理。");
    }
    if (decision == Decision.WITHDRAWN
        ? !canWithdraw(id, change, actor)
        : change.proposerRole() == actor.role()) {
      throw new AccessDeniedException("须由提案的另一方确认或拒绝。");
    }
    String reason = FormText.required(note, "处理说明", 300);
    if (decision == Decision.ACCEPTED) {
      var agreement = editable(task);
      if (agreement.version() != change.versionNo()
          || !Objects.equals(task.selectedId(), change.applicationId())
          || !stillAuthorized(change, task.id(), actor, true)) {
        throw PetCare.conflict("原参与者、确认权限或约定已变化，请重新提出。");
      }
      var worker = pets.application(task, task.selectedId());
      pets.checkAppointment(task, worker.carerId(), change.startsAt(), change.endsAt(), actor);
      pets.rescheduleAgreement(task, change.startsAt(), change.endsAt(), change.windowEnd());
    }
    jdbc.sql(
            """
        UPDATE pet_reschedule SET decision = :decision, decided_by = :actor,
          decided_at = clock_timestamp(), decision_note = :note WHERE id = :id
        """)
        .param("id", changeId)
        .param("decision", decision.name())
        .param("actor", actor.accountId())
        .param("note", reason)
        .update();
    pets.event(id, actor, "单次改约 #" + changeId + "：" + decision.label + "。");
  }

  private record Slot(OffsetDateTime start, OffsetDateTime end, OffsetDateTime windowEnd) {}

  private Slot slot(PetCare.Task task, Form form) {
    var agreement = editable(task);
    if (form.start() == null || form.end() == null) throw PetCare.conflict("请提供新预约起止时间。");
    var start = pets.zoned(form.start());
    var end = start.plusMinutes(task.durationMinutes());
    var window = pets.zoned(form.end());
    if (end.isAfter(window) || start.isEqual(agreement.startsAt())) {
      throw PetCare.conflict("请选择不同时间，且新窗口应容纳原服务时长。");
    }
    return new Slot(start, end, window);
  }

  @Transactional(readOnly = true)
  public String warning(long id, Form form, Actor actor) {
    var task = authorized(id, actor, false);
    var slot = slot(task, form);
    var worker = pets.application(task, task.selectedId());
    return pets.appointmentBlock(task, worker.carerId(), slot.start(), slot.end(), actor);
  }

  private PetCare.Task authorized(long id, Actor actor, boolean lock) {
    var task = pets.task(id, actor, lock);
    if (lock && actor.role() == Role.RESIDENT) {
      lockResidentGrants(task.id(), actor.accountId());
    }
    if (!pets.caseParticipant(id, actor)
        || (actor.role() == Role.RESIDENT && !pets.allowed(task, Action.RESCHEDULE, actor))) {
      throw pets.missing();
    }
    return task;
  }

  private PetCare.Agreement editable(PetCare.Task task) {
    var agreement = pets.agreement(task.id());
    if (task.state() != State.CONFIRMED
        || !agreement.startsAt().isAfter(OffsetDateTime.now(zone))
        || jdbc.sql("SELECT EXISTS (SELECT 1 FROM recurring_occurrence WHERE pet_task_id = :task)")
            .param("task", task.id())
            .query(Boolean.class)
            .single()) {
      throw PetCare.conflict("这里只处理尚未开始的已确认单次照护，周期任务请从计划申请。");
    }
    return agreement;
  }

  private void lockResidentGrants(long task, long account) {
    jdbc.sql(
            """
        SELECT g.id FROM family_grant g JOIN pet_task t ON t.household_id = g.household_id AND t.pet_id = g.item_id
        WHERE t.id = :task AND g.grantee_account_id = :account AND g.area = 'PET_CARE'
          AND g.revoked_at IS NULL FOR SHARE OF g
        """)
        .param("task", task)
        .param("account", account)
        .query(Long.class)
        .list();
  }

  private boolean canWithdraw(long task, Change change, Actor actor) {
    if (change.proposerId() == actor.accountId()) {
      return true;
    }
    return actor.role() == Role.RESIDENT
        && change.proposerRole() == Role.RESIDENT
        && jdbc.sql(
                """
          SELECT EXISTS (SELECT 1 FROM pet_task t JOIN household h ON h.id = t.household_id
            WHERE t.id = :task AND h.community_id = :community AND h.owner_account_id = :actor)
          """)
            .param("task", task)
            .param("community", actor.communityId())
            .param("actor", actor.accountId())
            .query(Boolean.class)
            .single()
        && !stillAuthorized(change, task, actor, false);
  }

  private boolean stillAuthorized(Change change, long task, Actor actor, boolean lock) {
    if (lock && change.proposerRole() == Role.RESIDENT) {
      lockResidentGrants(task, change.proposerId());
    }
    return jdbc.sql(
            """
        SELECT EXISTS (SELECT 1 FROM portal_account a JOIN community_role r ON r.account_id = a.id
          JOIN pet_task t ON t.id = :task JOIN household h ON h.id = t.household_id
          WHERE a.id = :proposer AND a.account_status = 'ENABLED' AND r.community_id = :community
            AND r.role = :role AND (r.role = 'CARER' OR h.owner_account_id = a.id OR EXISTS (
              SELECT 1 FROM family_grant g WHERE g.household_id = h.id AND g.item_id = t.pet_id
                AND g.grantee_account_id = a.id AND g.area = 'PET_CARE' AND g.action = 'RESCHEDULE'
                AND g.revoked_at IS NULL)))
        """)
        .param("task", task)
        .param("proposer", change.proposerId())
        .param("community", actor.communityId())
        .param("role", change.proposerRole().name())
        .query(Boolean.class)
        .single();
  }
}
