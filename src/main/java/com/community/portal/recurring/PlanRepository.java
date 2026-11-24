package com.community.portal.recurring;

import com.community.portal.household.FamilyPermission.Action;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.recurring.PlanTypes.Business;
import com.community.portal.recurring.PlanTypes.Change;
import com.community.portal.recurring.PlanTypes.ChangeForm;
import com.community.portal.recurring.PlanTypes.Decision;
import com.community.portal.recurring.PlanTypes.Occurrence;
import com.community.portal.recurring.PlanTypes.Plan;
import com.community.portal.recurring.PlanTypes.Schedule;
import com.community.portal.recurring.PlanTypes.StaffChange;
import com.community.portal.recurring.PlanTypes.State;
import com.community.portal.recurring.PlanTypes.Target;
import com.community.portal.recurring.PlanTypes.Version;
import java.sql.Types;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

@Repository
public class PlanRepository {
  private static final String OBJECTS =
      """
      SELECT i.id, h.id AS household_id, h.name AS household_name, i.name,
             CASE i.kind WHEN 'MEMBER' THEN 'MEAL' ELSE 'PET' END AS kind
      FROM household_item i JOIN household h ON h.id = i.household_id
      WHERE h.community_id = :community AND i.kind IN ('MEMBER','PET') AND h.archived_at IS NULL
      """;
  private static final String PLANS =
      """
      SELECT p.id, p.community_id, p.item_id, i.name, p.kind
      FROM recurring_plan p JOIN household_item i ON i.id = p.item_id
      JOIN household h ON h.id = p.household_id AND h.community_id = p.community_id
      WHERE p.community_id = :community
      """;
  private static final String GRANT =
      """
      SELECT 1 FROM family_grant g
      WHERE g.household_id = h.id AND g.item_id = i.id AND g.grantee_account_id = :account
        AND g.revoked_at IS NULL
        AND g.area = CASE i.kind WHEN 'MEMBER' THEN 'MEAL' ELSE 'PET_CARE' END
      """;
  private static final String OCCURRENCES =
      """
      SELECT o.*, m.status AS meal_status, t.state AS pet_state,
        a.starts_at AS agreed_start, a.ends_at AS agreed_end
      FROM recurring_occurrence o
      LEFT JOIN meal_order m ON m.id = o.meal_order_id
      LEFT JOIN pet_task t ON t.id = o.pet_task_id
      LEFT JOIN pet_agreement a ON a.task_id=t.id AND t.state IN ('CONFIRMED','ARRIVED','LEFT','VERIFIED')
      WHERE o.plan_id = :plan
      """;
  private final JdbcClient jdbc;

  PlanRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  List<Target> targets(Actor actor) {
    return scoped(
            OBJECTS
                + " AND (h.owner_account_id = :account OR (EXISTS ("
                + GRANT
                + " AND g.action = 'VIEW_RECORD') AND EXISTS ("
                + GRANT
                + " AND g.action = 'CREATE_SERVICE'))) ORDER BY h.name,i.name",
            actor)
        .query(Target.class)
        .list();
  }

  List<Plan> plans(Actor actor) {
    return scoped(
            PLANS
                + " AND h.archived_at IS NULL AND (h.owner_account_id = :account OR EXISTS ("
                + GRANT
                + " AND g.action = 'VIEW_RECORD')) ORDER BY p.id DESC",
            actor)
        .query(Plan.class)
        .list();
  }

  Plan plan(long id, Actor actor, boolean lock) {
    return scoped(
            PLANS
                + " AND p.id = :id AND (h.owner_account_id = :account OR EXISTS ("
                + GRANT
                + " AND g.action = 'VIEW_RECORD'"
                + "))"
                + (lock ? " FOR UPDATE OF p" : ""),
            actor)
        .param("id", id)
        .query(Plan.class)
        .optional()
        .orElseThrow(PlanRepository::missing);
  }

  Plan staffPlan(long id, Actor staff) {
    return jdbc.sql(PLANS + " AND p.id = :id FOR UPDATE OF p")
        .param("community", staff.communityId())
        .param("id", id)
        .query(Plan.class)
        .optional()
        .orElseThrow(PlanRepository::missing);
  }

  Target target(long id, Business kind, Actor actor) {
    Target item =
        jdbc.sql(OBJECTS + " AND i.id = :id")
            .param("community", actor.communityId())
            .param("id", id)
            .query(Target.class)
            .optional()
            .filter(t -> t.kind() == kind)
            .orElseThrow(PlanRepository::missing);
    require(id, Action.VIEW_RECORD, actor);
    require(id, Action.CREATE_SERVICE, actor);
    return item;
  }

  boolean can(long item, Action action, Actor actor, boolean lock) {
    if (lock
        && jdbc.sql(
                """
            SELECT h.id FROM household h JOIN household_item i ON i.household_id = h.id
            WHERE i.id = :id AND h.community_id = :community AND h.archived_at IS NULL FOR SHARE OF h
            """)
            .param("id", item)
            .param("community", actor.communityId())
            .query(Long.class)
            .optional()
            .isEmpty()) {
      return false;
    }
    return scoped(
            OBJECTS
                + " AND i.id = :id AND (h.owner_account_id = :account OR EXISTS ("
                + GRANT
                + " AND g.action = :action"
                + (lock ? " FOR SHARE OF g" : "")
                + "))",
            actor)
        .param("id", item)
        .param("action", action.name())
        .query(Target.class)
        .optional()
        .isPresent();
  }

  void require(long item, Action action, Actor actor) {
    if (!can(item, action, actor, true)) {
      throw new AccessDeniedException("当前账号没有该对象的「" + action.label + "」权限。");
    }
  }

  long create(Target target, Actor actor) {
    return jdbc.sql(
            """
        INSERT INTO recurring_plan (community_id,household_id,item_id,kind,created_by)
        VALUES (:community,:home,:item,:kind,:actor) RETURNING id
        """)
        .param("community", actor.communityId())
        .param("home", target.householdId())
        .param("item", target.id())
        .param("kind", target.kind().name())
        .param("actor", actor.accountId())
        .query(Long.class)
        .single();
  }

  void saveVersion(long plan, Version version, Actor actor) {
    jdbc.sql(
            """
        INSERT INTO recurring_plan_version (plan_id,effective_on,starts_on,ends_on,weekdays,start_time,end_time,setup,changed_by)
        VALUES (:plan,:effective,:first,:last,:weekdays,:start,:end,CAST(:setup AS jsonb),:actor)
        """)
        .param("plan", plan)
        .param("effective", version.effectiveOn())
        .param("first", version.startsOn())
        .param("last", version.endsOn())
        .param("weekdays", version.weekdays())
        .param("start", version.startTime())
        .param("end", version.endTime())
        .param("setup", version.setup())
        .param("actor", actor.accountId())
        .update();
  }

  List<Version> versions(long plan) {
    return jdbc.sql(
            """
        SELECT id,effective_on,starts_on,ends_on,weekdays,start_time,end_time,setup::text AS setup
        FROM recurring_plan_version WHERE plan_id = :plan ORDER BY id DESC
        """)
        .param("plan", plan)
        .query(Version.class)
        .list();
  }

  List<Occurrence> occurrences(long plan) {
    return jdbc.sql(OCCURRENCES + " ORDER BY o.original_date")
        .param("plan", plan)
        .query(Occurrence.class)
        .list();
  }

  Occurrence occurrence(long plan, LocalDate date) {
    return jdbc.sql(OCCURRENCES + " AND o.original_date = :date")
        .param("plan", plan)
        .param("date", date)
        .query(Occurrence.class)
        .optional()
        .orElse(null);
  }

  Occurrence materialize(long plan, LocalDate original, Schedule schedule) {
    jdbc.sql(
            """
        INSERT INTO recurring_occurrence (plan_id,original_date,service_date,start_time,end_time,state)
        VALUES (:plan,:date,:service,:start,:end,'PLANNED') ON CONFLICT (plan_id,original_date) DO NOTHING
        """)
        .param("plan", plan)
        .param("date", original)
        .param("service", schedule.day())
        .param("start", schedule.start())
        .param("end", schedule.end())
        .update();
    return occurrence(plan, original);
  }

  void update(Occurrence current, Schedule time, State state, boolean custom, String failure) {
    jdbc.sql(
            """
        UPDATE recurring_occurrence SET service_date = :day,start_time = :start,end_time = :end,
          state = :state,custom_time = :custom,failure = :failure WHERE id = :id
        """)
        .param("day", time.day())
        .param("start", time.start())
        .param("end", time.end())
        .param("state", state.name())
        .param("custom", custom)
        .param("failure", failure, Types.VARCHAR)
        .param("id", current.id())
        .update();
  }

  void link(Occurrence current, Schedule time, Business kind, long id) {
    jdbc.sql(
            """
        UPDATE recurring_occurrence SET state = 'GENERATED', failure = NULL, service_date = :day,
          start_time = :start, end_time = :end, meal_order_id = :meal, pet_task_id = :pet WHERE id = :id
        """)
        .param("day", time.day())
        .param("start", time.start())
        .param("end", time.end())
        .param("meal", kind == Business.MEAL ? id : null, Types.BIGINT)
        .param("pet", kind == Business.PET ? id : null, Types.BIGINT)
        .param("id", current.id())
        .update();
  }

  List<Change> history(long plan) {
    return jdbc.sql(
            """
        SELECT c.*,o.original_date,r.display_name AS requester_name,d.display_name AS decider_name
        FROM recurring_change c JOIN recurring_occurrence o ON o.id=c.occurrence_id
        JOIN portal_account r ON r.id=c.requested_by LEFT JOIN portal_account d ON d.id=c.decided_by
        WHERE o.plan_id=:plan ORDER BY c.id DESC
        """)
        .param("plan", plan)
        .query(Change.class)
        .list();
  }

  void change(Occurrence current, Schedule old, ChangeForm form, Decision decision, Actor actor) {
    jdbc.sql(
            """
        INSERT INTO recurring_change (occurrence_id,kind,decision,old_date,old_start,old_end,
          new_date,new_start,new_end,reason,requested_by,decided_by,decided_at)
        VALUES (:id,:kind,:decision,:old,:oldStart,:oldEnd,:new,:newStart,:newEnd,:reason,
          :actor,:decider,CASE WHEN :decision = 'PENDING' THEN NULL ELSE CURRENT_TIMESTAMP END)
        """)
        .param("id", current.id())
        .param("kind", form.kind().name())
        .param("decision", decision.name())
        .param("old", old.day())
        .param("oldStart", old.start())
        .param("oldEnd", old.end())
        .param("new", form.serviceDate(), Types.DATE)
        .param("newStart", form.startTime(), Types.TIME)
        .param("newEnd", form.endTime(), Types.TIME)
        .param("reason", form.reason())
        .param("actor", actor.accountId())
        .param("decider", decision == Decision.PENDING ? null : actor.accountId(), Types.BIGINT)
        .update();
  }

  void decide(long id, Decision decision, Actor staff) {
    jdbc.sql(
            """
        UPDATE recurring_change SET decision=:decision,decided_by=:staff,decided_at=CURRENT_TIMESTAMP
        WHERE id=:id AND decision='PENDING'
        """)
        .param("id", id)
        .param("decision", decision.name())
        .param("staff", staff.accountId())
        .update();
  }

  public long pendingStaffChanges(Actor actor) {
    return staffChanges(actor).size();
  }

  List<StaffChange> staffChanges(Actor staff) {
    if (staff.role() != Role.RESTAURANT && staff.role() != Role.CARER) {
      throw new AccessDeniedException("当前身份无权受理周期变更。");
    }
    return jdbc.sql(
            """
        SELECT c.id,o.plan_id,c.kind,c.old_date,c.old_start,c.old_end,c.new_date,c.new_start,c.new_end,
          c.reason,o.meal_order_id,o.pet_task_id
        FROM recurring_change c JOIN recurring_occurrence o ON o.id=c.occurrence_id
        JOIN recurring_plan p ON p.id=o.plan_id
        LEFT JOIN meal_order m ON m.id=o.meal_order_id
        LEFT JOIN pet_task t ON t.id=o.pet_task_id
        LEFT JOIN pet_application a ON a.id=t.selected_id
        WHERE c.decision='PENDING' AND p.community_id=:community AND (
          (:role='RESTAURANT' AND EXISTS (
            SELECT 1 FROM meal_restaurant_staff s WHERE s.restaurant_id=m.restaurant_id AND s.account_id=:actor
          )) OR (:role='CARER' AND a.carer_id=:actor)
        ) ORDER BY c.id
        """)
        .param("community", staff.communityId())
        .param("role", staff.role().name())
        .param("actor", staff.accountId())
        .query(StaffChange.class)
        .list();
  }

  private JdbcClient.StatementSpec scoped(String sql, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return jdbc.sql(sql)
        .param("community", actor.communityId())
        .param("account", actor.accountId());
  }

  static ResponseStatusException missing() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到可访问的周期计划或发生记录。");
  }
}
