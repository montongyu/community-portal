package com.community.portal.household;

import com.community.portal.household.FamilyPermission.UtilityKind;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.FormText;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class UtilityLinkRequests {
  public enum Status {
    PENDING("待审核"),
    APPROVED("已通过"),
    REJECTED("已驳回");
    public final String label;

    Status(String label) {
      this.label = label;
    }
  }

  enum Decision {
    APPROVED,
    REJECTED
  }

  record Request(
      long id,
      long householdId,
      String householdName,
      long requesterId,
      String requesterName,
      UtilityKind kind,
      String accountNumber,
      String address,
      String note,
      OffsetDateTime submittedAt,
      Status status,
      String reviewNote,
      OffsetDateTime reviewedAt,
      String reviewer,
      Long previousId,
      boolean revised) {}

  private static final String SELECT =
      """
      SELECT q.id, q.household_id, h.name AS household_name, q.requester_id, a.display_name AS requester_name,
        q.kind, q.account_number, q.address, q.note, q.submitted_at, q.status, q.review_note,
        q.reviewed_at, reviewer.display_name AS reviewer, q.previous_id,
        EXISTS (SELECT 1 FROM utility_link_request later WHERE later.previous_id = q.id) AS revised
      FROM utility_link_request q JOIN household h ON h.id = q.household_id
      JOIN portal_account a ON a.id = q.requester_id
      LEFT JOIN portal_account reviewer ON reviewer.id = q.reviewed_by
      WHERE q.community_id = :community
      """;

  private final JdbcClient jdbc;
  private final HouseholdService households;

  UtilityLinkRequests(JdbcClient jdbc, HouseholdService households) {
    this.jdbc = jdbc;
    this.households = households;
  }

  List<HouseholdService.Household> owned(Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return jdbc.sql(
            """
        SELECT h.id, h.owner_account_id, h.name, a.display_name AS owner_name
        FROM household h JOIN portal_account a ON a.id = h.owner_account_id
        WHERE h.owner_account_id = :actor AND h.community_id = :community AND h.archived_at IS NULL
        ORDER BY h.name, h.id
        """)
        .param("actor", actor.accountId())
        .param("community", actor.communityId())
        .query(HouseholdService.Household.class)
        .list();
  }

  public List<Request> list(Actor actor, Status status) {
    var statement = scope(actor, status == null ? "" : " AND q.status = :status", false);
    if (status != null) statement.param("status", status.name());
    return statement.query(Request.class).list();
  }

  Request get(long id, Actor actor, boolean lock) {
    return scope(actor, " AND q.id = :id", lock)
        .param("id", id)
        .query(Request.class)
        .optional()
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到户号关联申请。"));
  }

  @Transactional
  long submit(
      long household,
      UtilityKind kind,
      String number,
      String address,
      String note,
      Long previous,
      Actor actor) {
    actor.requireRole(Role.RESIDENT);
    String normalized = FormText.required(number, "水电户号", 80);
    if (previous != null) {
      Request original = get(previous, actor, true);
      if (original.householdId() != household
          || original.status() != Status.REJECTED
          || original.revised()) {
        throw conflict("这条申请已经重提，或不属于所选家庭。");
      }
    }
    households.requireOwner(household, actor);
    if (jdbc.sql(
            """
        SELECT EXISTS (SELECT 1 FROM household_utility l JOIN utility_account u ON u.id = l.utility_account_id
          WHERE l.household_id = :household AND u.community_id = :community
            AND u.kind = :kind AND u.account_number = :number)
        """)
        .param("household", household)
        .param("community", actor.communityId())
        .param("kind", kind.name())
        .param("number", normalized)
        .query(Boolean.class)
        .single()) {
      throw conflict("所选家庭已关联该户号。");
    }
    return jdbc.sql(
            """
        INSERT INTO utility_link_request (community_id,household_id,requester_id,kind,account_number,address,note,previous_id)
        VALUES (:community,:household,:actor,:kind,:number,:address,:note,:previous)
        ON CONFLICT DO NOTHING RETURNING id
        """)
        .param("community", actor.communityId())
        .param("household", household)
        .param("actor", actor.accountId())
        .param("kind", kind.name())
        .param("number", normalized)
        .param("address", FormText.required(address, "服务地址", 250))
        .param("note", FormText.optional(note, "说明", 500))
        .param("previous", previous)
        .query(Long.class)
        .optional()
        .orElseThrow(() -> conflict("已有同户号待审核申请，或原申请已重提。"));
  }

  @Transactional
  void review(long id, Decision decision, String note, Actor actor) {
    actor.requireRole(Role.ADMIN);
    Request request = get(id, actor, true);
    if (request.status() != Status.PENDING) throw conflict("此申请已经审核。");
    boolean approve = decision == Decision.APPROVED;
    String reason =
        approve ? FormText.optional(note, "审核意见", 500) : FormText.required(note, "驳回原因", 500);
    Long linked = null;
    if (approve) {
      boolean owner =
          jdbc.sql(
                  """
          SELECT owner_account_id = :requester FROM household
          WHERE id = :id AND community_id = :community AND archived_at IS NULL FOR NO KEY UPDATE
          """)
              .param("requester", request.requesterId())
              .param("id", request.householdId())
              .param("community", actor.communityId())
              .query(Boolean.class)
              .optional()
              .orElse(false);
      if (!owner) throw conflict("申请人已无该家庭的办理权限，请核对后驳回。");
      linked =
          households.linkUtility(
              request.householdId(),
              request.kind(),
              request.accountNumber(),
              request.address(),
              actor);
    }
    jdbc.sql(
            """
        UPDATE utility_link_request SET status = :status, reviewed_by = :actor,
          reviewed_at = clock_timestamp(), review_note = :reason, utility_id = :linked WHERE id = :id
        """)
        .param("status", decision.name())
        .param("actor", actor.accountId())
        .param("reason", reason)
        .param("linked", linked)
        .param("id", id)
        .update();
  }

  private JdbcClient.StatementSpec scope(Actor actor, String filter, boolean lock) {
    boolean resident = actor.role() == Role.RESIDENT;
    if (!resident) actor.requireRole(Role.ADMIN);
    var statement =
        jdbc.sql(
                SELECT
                    + (resident ? " AND q.requester_id = :actor" : "")
                    + filter
                    + " ORDER BY q.id DESC"
                    + (lock ? " FOR UPDATE OF q" : ""))
            .param("community", actor.communityId());
    return resident ? statement.param("actor", actor.accountId()) : statement;
  }

  private static ResponseStatusException conflict(String text) {
    return new ResponseStatusException(HttpStatus.CONFLICT, text);
  }
}
