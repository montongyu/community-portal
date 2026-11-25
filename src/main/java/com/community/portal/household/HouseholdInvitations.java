package com.community.portal.household;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.FormText;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class HouseholdInvitations {
  private final JdbcClient jdbc;
  private final HouseholdService households;

  HouseholdInvitations(JdbcClient jdbc, HouseholdService households) {
    this.jdbc = jdbc;
    this.households = households;
  }

  enum Decision {
    ACCEPTED,
    DECLINED
  }

  record Incoming(long id, String householdName, String inviterName, String relationship) {}

  record Outgoing(long id, String username, String displayName, String relationship) {}

  private record Pending(long householdId, String relationship, String status) {}

  List<Incoming> incoming(Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return jdbc.sql(
            """
        SELECT i.id, h.name AS household_name, sender.display_name AS inviter_name, i.relationship
        FROM household_invitation i JOIN household h ON h.id = i.household_id
        JOIN portal_account sender ON sender.id = i.inviter_account_id
        WHERE i.invitee_account_id = :account AND h.community_id = :community
          AND i.status = 'PENDING' AND h.archived_at IS NULL
        ORDER BY i.id DESC
        """)
        .param("account", actor.accountId())
        .param("community", actor.communityId())
        .query(Incoming.class)
        .list();
  }

  public long pendingCount(Actor actor) {
    return incoming(actor).size();
  }

  List<Outgoing> outgoing(HouseholdService.Household home, Actor actor) {
    if (!home.ownedBy(actor)) {
      return List.of();
    }
    return jdbc.sql(
            """
        SELECT i.id, a.username, a.display_name, i.relationship
        FROM household_invitation i JOIN portal_account a ON a.id = i.invitee_account_id
        WHERE i.household_id = :household AND i.inviter_account_id = :owner AND i.status = 'PENDING'
        ORDER BY i.id DESC
        """)
        .param("household", home.id())
        .param("owner", actor.accountId())
        .query(Outgoing.class)
        .list();
  }

  @Transactional
  public void invite(long householdId, String username, String relationship, Actor actor) {
    households.requireOwner(householdId, actor);
    long invitee =
        jdbc.sql(
                """
            SELECT a.id FROM portal_account a JOIN community_role r ON r.account_id = a.id
            WHERE a.username = :username AND a.id <> :owner AND a.account_status = 'ENABLED'
              AND r.community_id = :community AND r.role = 'RESIDENT'
            FOR SHARE OF a, r
            """)
            .param("username", FormText.required(username, "居民账号", 64))
            .param("owner", actor.accountId())
            .param("community", actor.communityId())
            .query(Long.class)
            .optional()
            .orElseThrow(
                () -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择本社区已启用的其他居民账号。"));
    if (jdbc.sql(
            """
            SELECT 1 FROM household_link
            WHERE household_id = :household AND account_id = :invitee AND removed_at IS NULL
            """)
        .param("household", householdId)
        .param("invitee", invitee)
        .query(Integer.class)
        .optional()
        .isPresent()) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "该居民已是本家庭成员。");
    }
    jdbc.sql(
            """
        INSERT INTO household_invitation (household_id, invitee_account_id, inviter_account_id, relationship)
        VALUES (:household, :invitee, :owner, :relationship)
        ON CONFLICT (household_id, invitee_account_id) WHERE status = 'PENDING' DO NOTHING
        """)
        .param("household", householdId)
        .param("invitee", invitee)
        .param("owner", actor.accountId())
        .param("relationship", FormText.required(relationship, "关系", 60))
        .update();
  }

  @Transactional
  public void cancel(long householdId, long id, Actor actor) {
    households.requireOwner(householdId, actor);
    if (jdbc.sql(
                """
            UPDATE household_invitation SET status = 'CANCELLED', answered_at = CURRENT_TIMESTAMP
            WHERE id = :id AND household_id = :household AND inviter_account_id = :owner
              AND status = 'PENDING'
            """)
            .param("id", id)
            .param("household", householdId)
            .param("owner", actor.accountId())
            .update()
        == 0) {
      throw unavailable();
    }
  }

  @Transactional
  public Long respond(long id, Decision decision, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    jdbc.sql(
            """
        SELECT h.id FROM household_invitation i JOIN household h ON h.id = i.household_id
        WHERE i.id = :id AND i.invitee_account_id = :account AND h.community_id = :community
          AND h.archived_at IS NULL
        FOR NO KEY UPDATE OF h
        """)
        .param("id", id)
        .param("account", actor.accountId())
        .param("community", actor.communityId())
        .query(Long.class)
        .optional()
        .orElseThrow(HouseholdInvitations::unavailable);
    Pending invitation =
        jdbc.sql(
                """
            SELECT i.household_id, i.relationship, i.status
            FROM household_invitation i JOIN household h ON h.id = i.household_id
            JOIN portal_account a ON a.id = i.invitee_account_id
            JOIN community_role r ON r.account_id = a.id AND r.community_id = h.community_id
            WHERE i.id = :id AND a.id = :account AND a.account_status = 'ENABLED'
              AND h.community_id = :community AND r.role = 'RESIDENT'
              AND i.inviter_account_id = h.owner_account_id
            FOR UPDATE OF i FOR SHARE OF a, r
            """)
            .param("id", id)
            .param("account", actor.accountId())
            .param("community", actor.communityId())
            .query(Pending.class)
            .optional()
            .orElseThrow(HouseholdInvitations::unavailable);
    if (!"PENDING".equals(invitation.status())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "这份家庭邀请已处理。");
    }
    if (decision == Decision.ACCEPTED) {
      households.requireUnassigned(actor);
      try {
        int joined =
            jdbc.sql(
                    """
            INSERT INTO household_link (household_id, account_id, relationship)
            VALUES (:household, :account, :relationship)
            ON CONFLICT (household_id, account_id) DO UPDATE SET relationship = EXCLUDED.relationship,
              removed_at = NULL, membership_version = household_link.membership_version + 1
            WHERE household_link.removed_at IS NOT NULL
            """)
                .param("household", invitation.householdId())
                .param("account", actor.accountId())
                .param("relationship", invitation.relationship())
                .update();
        if (joined == 0) {
          throw HouseholdService.alreadyAssigned();
        }
      } catch (DuplicateKeyException duplicate) {
        throw HouseholdService.alreadyAssigned();
      }
      households.addMemberProfile(invitation.householdId(), actor);
    }
    jdbc.sql(
            """
        UPDATE household_invitation SET status = :status, answered_at = CURRENT_TIMESTAMP WHERE id = :id
        """)
        .param("status", decision.name())
        .param("id", id)
        .update();
    return decision == Decision.ACCEPTED ? invitation.householdId() : null;
  }

  private static ResponseStatusException unavailable() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到可处理的家庭邀请。");
  }
}
