package com.community.portal.pet;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.pet.PetTypes.State;
import com.community.portal.web.FormText;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class PetReplacements {
  public record Proposal(
      long id,
      long candidateId,
      long candidateAccount,
      int fromVersion,
      String former,
      String candidate,
      String reason,
      String handover,
      String keyFollowup,
      OffsetDateTime proposedAt,
      String proposer,
      OffsetDateTime ownerAt,
      OffsetDateTime candidateAt,
      OffsetDateTime effectiveAt,
      OffsetDateTime withdrawnAt) {
    public boolean pending() {
      return effectiveAt == null && withdrawnAt == null;
    }
  }

  public record History(
      Proposal proposal, PetCare.Agreement oldAgreement, PetCare.Agreement nextAgreement) {}

  public record Candidate(long id, String name) {}

  public record Form(
      long candidateId,
      @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) LocalTime startTime,
      String reason,
      String handover) {}

  private static final String HISTORY =
      """
      SELECT r.id, r.candidate_application_id AS candidate_id, p.carer_id AS candidate_account,
        r.from_version, old.display_name AS former, next.display_name AS candidate,
        r.reason, r.handover, r.key_followup, r.proposed_at, by.display_name AS proposer,
        r.owner_at, r.candidate_at, r.effective_at, r.withdrawn_at
      FROM pet_replacement r JOIN pet_application a ON a.id = r.old_application_id
        JOIN pet_application p ON p.id = r.candidate_application_id
        JOIN portal_account old ON old.id = a.carer_id
        JOIN portal_account next ON next.id = p.carer_id
        JOIN portal_account by ON by.id = r.proposed_by
      WHERE r.task_id = :task
      """;

  private final JdbcClient jdbc;
  private final PetCare pets;
  private final ZoneId zone;

  PetReplacements(JdbcClient jdbc, PetCare pets, ZoneId zone) {
    this.jdbc = jdbc;
    this.pets = pets;
    this.zone = zone;
  }

  List<History> visible(PetCare.Detail detail, Actor actor) {
    if (actor.role() == Role.RESIDENT) {
      return jdbc
          .sql(HISTORY + " ORDER BY r.id DESC")
          .param("task", detail.task().id())
          .query(Proposal.class)
          .list()
          .stream()
          .map(this::history)
          .toList();
    }
    return jdbc
        .sql(HISTORY + " AND p.carer_id = :actor ORDER BY r.id DESC")
        .param("task", detail.task().id())
        .param("actor", actor.accountId())
        .query(Proposal.class)
        .list()
        .stream()
        .map(this::history)
        .toList();
  }

  private History history(Proposal proposal) {
    var next = snapshot(proposal.id(), "new_agreement");
    return new History(proposal, snapshot(proposal.id(), "old_agreement"), next);
  }

  private PetCare.Agreement snapshot(long id, String column) {
    return jdbc.sql(
            """
        SELECT a.version, a.starts_at, a.ends_at, a.care_snapshot, a.checklist_snapshot, a.fee, a.fee_basis
        FROM pet_replacement r CROSS JOIN LATERAL jsonb_populate_record(NULL::pet_agreement, r.%s) a
        WHERE r.id = :id
        """
                .formatted(column))
        .param("id", id)
        .query(PetCare.Agreement.class)
        .single();
  }

  List<Candidate> candidates(PetCare.Detail detail, Actor actor) {
    if (!detail.canManage() || !replaceable(detail.task().state())) {
      return List.of();
    }
    return jdbc.sql(
            """
        SELECT a.id, a.display_name AS name FROM pet_task t
        JOIN pet_application current ON current.id = t.selected_id
        JOIN pet_qualification q ON q.community_id = t.community_id AND q.pet_type = t.pet_type
          AND q.status = 'APPROVED' AND q.account_id <> current.carer_id
        JOIN community_role r ON r.account_id = q.account_id AND r.community_id = q.community_id AND r.role = 'CARER'
        JOIN portal_account a ON a.id = q.account_id AND a.account_status = 'ENABLED'
        WHERE t.id = :task AND t.community_id = :community
        ORDER BY a.display_name, a.id
        """)
        .param("task", detail.task().id())
        .param("community", actor.communityId())
        .query(Candidate.class)
        .list();
  }

  String confirmationBlock(PetCare.Detail detail, History history, Actor actor) {
    var proposal = history.proposal();
    var task = pets.task(detail.task().id(), actor, false);
    if (!replaceable(task.state()) || task.selectedId() == null) return "原照护安排已离开可换人阶段。";
    if (pets.agreement(task.id()).version() != proposal.fromVersion()) {
      return "原约定已改约，请撤回旧提案后重新提出换人。";
    }
    var candidate = pets.application(task, proposal.candidateId());
    return pets.appointmentBlock(
        task, candidate.carerId(), candidate.startsAt(), candidate.endsAt(), actor);
  }

  @Transactional
  public void propose(long id, Form form, Actor actor) {
    var task = pets.task(id, actor, true);
    pets.ownerAction(task, actor);
    requireReplaceable(task);
    if (form.startTime() == null) {
      throw PetCare.conflict("请选择新照护者的预计到访时间。");
    }
    if (jdbc.sql(
            "SELECT EXISTS (SELECT 1 FROM pet_replacement WHERE task_id = :task AND effective_at IS NULL AND withdrawn_at IS NULL)")
        .param("task", id)
        .query(Boolean.class)
        .single()) {
      throw PetCare.conflict("已有待确认的换人安排。");
    }
    var original = pets.application(task, task.selectedId());
    if (original.carerId() == form.candidateId()) {
      throw PetCare.conflict("请选择其他同社区合格照护者。");
    }
    String reason = FormText.required(form.reason(), "换人原因", 300);
    String handover = FormText.required(form.handover(), "线下交接与未完成事项", 350);
    var start =
        pets.zoned(
            task.windowStart().atZoneSameInstant(zone).toLocalDate().atTime(form.startTime()));
    var end = start.plusMinutes(task.durationMinutes());
    if (start.isBefore(task.windowStart()) || end.isAfter(task.windowEnd())) {
      throw PetCare.conflict("新到访时间须在原需求窗口内；需要调整日期时请按改约流程办理。");
    }
    pets.checkAppointment(task, form.candidateId(), start, end, actor);
    long candidate =
        jdbc.sql(
                """
        INSERT INTO pet_application (task_id, carer_id, starts_at, ends_at, note)
        VALUES (:task, :carer, :start, :end, '雇主发出换人邀请，等待相关人员确认。')
        ON CONFLICT (task_id, carer_id) DO UPDATE SET starts_at = EXCLUDED.starts_at, ends_at = EXCLUDED.ends_at,
          owner_met = false, carer_met = false, trial_allowed = false, meeting_kind = NULL,
          meeting_start = NULL, meeting_end = NULL, meeting_note = NULL
        RETURNING id
        """)
            .param("task", id)
            .param("carer", form.candidateId())
            .param("start", start)
            .param("end", end)
            .query(Long.class)
            .single();
    long replacement =
        jdbc.sql(
                """
        INSERT INTO pet_replacement (task_id, old_application_id, candidate_application_id,
          from_version, old_agreement, new_agreement, reason, handover, proposed_by)
        SELECT a.task_id, a.application_id, :candidate, a.version, to_jsonb(a), to_jsonb(a) ||
          jsonb_build_object('version', a.version + 1, 'application_id', :candidate, 'carer_id', :carer,
            'starts_at', :start, 'ends_at', :end), :reason, :handover, :actor
        FROM pet_agreement a WHERE a.task_id = :task RETURNING id
        """)
            .param("task", id)
            .param("candidate", candidate)
            .param("carer", form.candidateId())
            .param("start", start)
            .param("end", end)
            .param("reason", reason)
            .param("handover", handover)
            .param("actor", actor.accountId())
            .query(Long.class)
            .single();
    pets.event(id, actor, "提出换人 #" + replacement + "，新约定等待相关人员确认。");
  }

  @Transactional
  public void confirm(long id, long replacement, Actor actor) {
    var task = pets.task(id, actor, true);
    var proposal = proposal(id, replacement);
    boolean owner = actor.role() == Role.RESIDENT;
    if (owner) {
      pets.ownerAction(task, actor);
    } else {
      actor.requireRole(Role.CARER);
      if (proposal.candidateAccount() != actor.accountId()) {
        throw pets.missing();
      }
    }
    if (!proposal.pending() || (owner ? proposal.ownerAt() : proposal.candidateAt()) != null) {
      throw PetCare.conflict("本方已确认，或换人提案已结束。");
    }
    requireReplaceable(task);
    if (pets.agreement(id).version() != proposal.fromVersion()) {
      throw PetCare.conflict("原约定已改约，请撤回并重新发起换人。");
    }
    var candidate = pets.application(task, proposal.candidateId());
    pets.checkAppointment(task, candidate, actor);
    String changes =
        owner
            ? "owner_at = clock_timestamp(), owner_by = :actor"
            : "candidate_at = clock_timestamp()";
    var write =
        jdbc.sql("UPDATE pet_replacement SET " + changes + " WHERE id = :id")
            .param("id", replacement);
    if (owner) {
      write.param("actor", actor.accountId());
    }
    write.update();
    pets.event(id, actor, owner ? "主人确认换人新约定。" : "新照护者确认换人新约定。");
    if ((owner ? proposal.candidateAt() : proposal.ownerAt()) != null) {
      apply(id, replacement, proposal, candidate, actor);
    }
  }

  private void apply(
      long id, long replacement, Proposal proposal, PetCare.Application candidate, Actor actor) {
    jdbc.sql(
            """
        UPDATE pet_agreement SET application_id = :app, carer_id = :carer, starts_at = :start, ends_at = :end,
          version = version + 1 WHERE task_id = :task
        """)
        .param("app", candidate.id())
        .param("carer", candidate.carerId())
        .param("start", candidate.startsAt())
        .param("end", candidate.endsAt())
        .param("task", id)
        .update();
    jdbc.sql(
            """
        UPDATE pet_task t SET selected_id = :app, state = 'CONFIRMED',
          owner_confirmed_at = r.owner_at, carer_confirmed_at = r.candidate_at
        FROM pet_replacement r WHERE r.id = :replacement AND t.id = r.task_id
        """)
        .param("app", candidate.id())
        .param("replacement", replacement)
        .update();
    jdbc.sql("UPDATE pet_replacement SET effective_at = clock_timestamp() WHERE id = :id")
        .param("id", replacement)
        .update();
    pets.event(
        id,
        actor,
        "换人 #" + replacement + " 生效，照护约定第 " + (proposal.fromVersion() + 1) + " 版，原照护者临时入户权限已关闭。");
  }

  @Transactional
  public void withdraw(long id, long replacement, Actor actor) {
    var task = pets.task(id, actor, true);
    pets.ownerAction(task, actor);
    var proposal = proposal(id, replacement);
    if (!proposal.pending()) {
      throw PetCare.conflict("此换人提案已结束。");
    }
    jdbc.sql("UPDATE pet_replacement SET withdrawn_at = clock_timestamp() WHERE id = :id")
        .param("id", replacement)
        .update();
    jdbc.sql("UPDATE pet_application SET trial_allowed = false WHERE id = :app")
        .param("app", proposal.candidateId())
        .update();
    pets.event(id, actor, "撤回换人 #" + replacement + "，继续按原安排处理。");
  }

  @Transactional
  public void recordHandover(long id, long replacement, String note, Actor actor) {
    var task = pets.task(id, actor, true);
    pets.ownerAction(task, actor);
    var proposal = proposal(id, replacement);
    if (proposal.effectiveAt() == null || proposal.keyFollowup() != null) {
      throw PetCare.conflict("仅在换人生效后登记该次线下交接结果。");
    }
    jdbc.sql(
            """
        UPDATE pet_replacement SET key_followup = :note, key_followup_by = :actor, key_followup_at = clock_timestamp()
        WHERE id = :id
        """)
        .param("note", FormText.required(note, "线下交接结果", 350))
        .param("actor", actor.accountId())
        .param("id", replacement)
        .update();
    pets.event(id, actor, "登记换人 #" + replacement + " 的线下交接结果。");
  }

  private Proposal proposal(long task, long id) {
    return jdbc.sql(HISTORY + " AND r.id = :id")
        .param("task", task)
        .param("id", id)
        .query(Proposal.class)
        .optional()
        .orElseThrow(pets::missing);
  }

  private boolean replaceable(State state) {
    return state == State.CONFIRMED || state == State.ARRIVED;
  }

  private void requireReplaceable(PetCare.Task task) {
    if (!replaceable(task.state()) || Objects.isNull(task.selectedId())) {
      throw PetCare.conflict("仅可更换已确认且尚未离开的照护安排。");
    }
  }
}
