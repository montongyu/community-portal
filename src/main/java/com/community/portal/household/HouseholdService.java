package com.community.portal.household;

import com.community.portal.household.FamilyPermission.Action;
import com.community.portal.household.FamilyPermission.Area;
import com.community.portal.household.FamilyPermission.ObjectKind;
import com.community.portal.household.FamilyPermission.UtilityKind;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.FormText;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class HouseholdService {
  private final JdbcClient jdbc;
  private final FamilyHandoffs handoffs;

  public HouseholdService(JdbcClient jdbc, FamilyHandoffs handoffs) {
    this.jdbc = jdbc;
    this.handoffs = handoffs;
  }

  public record Household(long id, long ownerAccountId, String name, String ownerName) {
    public boolean ownedBy(Actor actor) {
      return ownerAccountId == actor.accountId();
    }
  }

  public record Item(
      long id,
      ObjectKind kind,
      String name,
      String notes,
      String preferences,
      String restrictions,
      String address,
      String contact,
      Long memberAccountId) {
    public boolean canEdit(Actor actor, boolean owner) {
      return owner || (memberAccountId != null && memberAccountId == actor.accountId());
    }
  }

  public record ContactLink(
      long accountId,
      String username,
      String displayName,
      String relationship,
      long membershipVersion) {}

  public record MemberRemoval(
      String displayName, String relationship, String removedBy, OffsetDateTime removedAt) {}

  public record Utility(long id, UtilityKind kind, String accountNumber, String address) {}

  public record MembershipConflict(
      long accountId,
      String username,
      String displayName,
      long householdId,
      String householdName) {}

  public record Grant(
      long id,
      String grantee,
      String target,
      Area area,
      Action action,
      OffsetDateTime revokedAt,
      String grantor,
      String revoker) {}

  public record ItemForm(
      ObjectKind kind,
      String name,
      String notes,
      String preferences,
      String restrictions,
      String address,
      String contact) {}

  public List<Household> list(Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return jdbc.sql(
            """
        SELECT h.id, h.owner_account_id, h.name, a.display_name AS owner_name
        FROM household h JOIN portal_account a ON a.id = h.owner_account_id
        WHERE h.community_id = :community AND h.archived_at IS NULL AND (h.owner_account_id = :account
          OR EXISTS (SELECT 1 FROM household_link l WHERE l.household_id = h.id
                     AND l.account_id = :account AND l.removed_at IS NULL))
        ORDER BY h.name, h.id
        """)
        .param("community", actor.communityId())
        .param("account", actor.accountId())
        .query(Household.class)
        .list();
  }

  public Household accessible(long householdId, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    Household household = inCommunity(householdId, actor, false);
    if (!household.ownedBy(actor)
        && jdbc.sql(
                """
        SELECT 1 FROM household_link WHERE household_id = :id AND account_id = :account
          AND removed_at IS NULL
        """)
            .param("id", householdId)
            .param("account", actor.accountId())
            .query(Integer.class)
            .optional()
            .isEmpty()) {
      throw missingHousehold();
    }
    return household;
  }

  public List<Item> items(Household household, Actor actor) {
    return jdbc.sql(
            """
        SELECT i.id, i.kind, i.name, i.notes, i.preferences, i.restrictions, i.address, i.contact,
          i.member_account_id
        FROM household_item i WHERE i.household_id = :household
          AND (:owner OR i.member_account_id = :account OR EXISTS (SELECT 1 FROM family_grant g
            WHERE g.household_id = i.household_id AND g.item_id = i.id
              AND g.grantee_account_id = :account AND g.action = 'VIEW_RECORD'
              AND g.revoked_at IS NULL))
        ORDER BY i.kind, i.id
        """)
        .param("household", household.id())
        .param("owner", household.ownedBy(actor))
        .param("account", actor.accountId())
        .query(Item.class)
        .list();
  }

  public List<Utility> utilities(Household household, Actor actor) {
    return jdbc.sql(
            """
        SELECT u.id, u.kind, u.account_number, u.address
        FROM household_utility l JOIN utility_account u ON u.id = l.utility_account_id
        WHERE l.household_id = :household
          AND (:owner OR EXISTS (SELECT 1 FROM family_grant g
            WHERE g.household_id = l.household_id AND g.utility_account_id = u.id
              AND g.grantee_account_id = :account AND g.action = 'VIEW_BILL'
              AND g.revoked_at IS NULL))
        ORDER BY u.kind, u.account_number
        """)
        .param("household", household.id())
        .param("owner", household.ownedBy(actor))
        .param("account", actor.accountId())
        .query(Utility.class)
        .list();
  }

  public List<ContactLink> links(Household household) {
    return jdbc.sql(
            """
        SELECT a.id AS account_id, a.username, a.display_name, l.relationship, l.membership_version
        FROM household_link l JOIN portal_account a ON a.id = l.account_id
        WHERE l.household_id = :household AND l.removed_at IS NULL
          AND l.account_id <> :owner ORDER BY a.username
        """)
        .param("household", household.id())
        .param("owner", household.ownerAccountId())
        .query(ContactLink.class)
        .list();
  }

  List<MemberRemoval> removals(Household home) {
    return jdbc.sql(
            """
        SELECT a.display_name, r.relationship, operator.display_name AS removed_by, r.removed_at
        FROM household_member_removal r JOIN portal_account a ON a.id = r.account_id
        JOIN portal_account operator ON operator.id = r.removed_by
        WHERE r.household_id = :home ORDER BY r.removed_at DESC, r.account_id
        """)
        .param("home", home.id())
        .query(MemberRemoval.class)
        .list();
  }

  @Transactional
  public boolean removeMember(
      long householdId, long memberId, long membershipVersion, Actor actor) {
    requireOwner(householdId, actor);
    if (memberId == actor.accountId()) {
      throw new AccessDeniedException("负责人不能移除自己。");
    }

    // Serialize changes to the occupancy of historical members shared by multiple households.
    jdbc.sql("SELECT account_id FROM household_occupancy WHERE account_id = :member FOR UPDATE")
        .param("member", memberId)
        .query(Long.class)
        .optional();
    int removed =
        jdbc.sql(
                """
        WITH ended AS (
          UPDATE household_link SET removed_at = CURRENT_TIMESTAMP
          WHERE household_id = :home AND account_id = :member
            AND membership_version = :version AND removed_at IS NULL
          RETURNING household_id, account_id, membership_version, relationship, removed_at
        )
        INSERT INTO household_member_removal
          (household_id, account_id, membership_version, relationship, removed_by, removed_at)
        SELECT household_id, account_id, membership_version, relationship, :actor, removed_at FROM ended
        """)
            .param("home", householdId)
            .param("member", memberId)
            .param("version", membershipVersion)
            .param("actor", actor.accountId())
            .update();
    if (removed == 0) {
      return false;
    }

    revokeHouseholdGrants(householdId, memberId, actor);
    refreshOccupancy(memberId);
    return true;
  }

  void revokeHouseholdGrants(long householdId, Long memberId, Actor actor) {
    // Use the single-revocation lock and keep utility-account locking ordered.
    jdbc.sql(
            """
        SELECT u.id FROM utility_account u WHERE EXISTS (
          SELECT 1 FROM family_grant g WHERE g.utility_account_id = u.id
            AND g.household_id = :home AND (:member IS NULL OR g.grantee_account_id = :member)
            AND g.action = 'RECEIVE_BILL' AND g.revoked_at IS NULL
        ) ORDER BY u.id FOR NO KEY UPDATE OF u
        """)
        .param("home", householdId)
        .param("member", memberId, Types.BIGINT)
        .query(Long.class)
        .list();
    List<Long> revoked =
        jdbc.sql(
                """
        UPDATE family_grant SET revoked_at = CURRENT_TIMESTAMP, revoked_by = :actor
        WHERE household_id = :home AND (:member IS NULL OR grantee_account_id = :member)
          AND revoked_at IS NULL
        RETURNING id
        """)
            .param("home", householdId)
            .param("member", memberId, Types.BIGINT)
            .param("actor", actor.accountId())
            .query(Long.class)
            .list();
    revoked.forEach(grantId -> handoffs.recordRevocation(householdId, grantId));
  }

  void refreshOccupancy(long memberId) {
    jdbc.sql(
            """
        UPDATE household_occupancy
        SET household_id = (SELECT CASE WHEN count(*) = 1 THEN min(household_id) END
                            FROM household_membership_records WHERE account_id = :member)
        WHERE account_id = :member
        """)
        .param("member", memberId)
        .update();
    jdbc.sql(
            """
        DELETE FROM household_occupancy WHERE account_id = :member
          AND NOT EXISTS (SELECT 1 FROM household_membership_records WHERE account_id = :member)
        """)
        .param("member", memberId)
        .update();
  }

  public List<Grant> grants(Household household, Actor actor) {
    return jdbc.sql(
            """
        SELECT g.id, a.display_name AS grantee, COALESCE(i.name, u.account_number) AS target,
          g.area, g.action, g.revoked_at, source.display_name AS grantor,
          revocation.display_name AS revoker
        FROM family_grant g JOIN portal_account a ON a.id = g.grantee_account_id
        JOIN portal_account source ON source.id = g.granted_by
        LEFT JOIN portal_account revocation ON revocation.id = g.revoked_by
        LEFT JOIN household_item i ON i.id = g.item_id
        LEFT JOIN utility_account u ON u.id = g.utility_account_id
        WHERE g.household_id = :household
          AND (:owner OR (g.grantee_account_id = :account AND g.revoked_at IS NULL))
        ORDER BY g.id DESC
        """)
        .param("household", household.id())
        .param("owner", household.ownedBy(actor))
        .param("account", actor.accountId())
        .query(Grant.class)
        .list();
  }

  @Transactional
  public long create(String name, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    requireUnassigned(actor);
    long householdId;
    try {
      householdId =
          jdbc.sql(
                  """
        INSERT INTO household (community_id, owner_account_id, name)
        VALUES (:community, :account, :name) RETURNING id
        """)
              .param("community", actor.communityId())
              .param("account", actor.accountId())
              .param("name", FormText.required(name, "家庭名称", 80))
              .query(Long.class)
              .single();
    } catch (DuplicateKeyException duplicate) {
      throw alreadyAssigned();
    }
    addMemberProfile(householdId, actor);
    return householdId;
  }

  @Transactional
  public void saveItem(long householdId, Long itemId, ItemForm item, Actor actor) {
    inCommunity(householdId, actor, true);
    Household home = accessible(householdId, actor);
    if (item.kind() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择档案类型。");
    }
    boolean owner = home.ownedBy(actor);
    if (itemId == null && (!owner || item.kind() != ObjectKind.PET)) {
      throw new AccessDeniedException("仅家庭负责人可直接添加宠物，家庭成员通过邀请加入。");
    }
    String sql =
        itemId == null
            ? """
        INSERT INTO household_item
          (household_id, kind, name, notes, preferences, restrictions, address, contact)
        VALUES (:household, :kind, :name, :notes, :preferences, :restrictions, :address, :contact)
        """
            : """
        UPDATE household_item SET name = :name, notes = :notes, preferences = :preferences,
          restrictions = :restrictions, address = :address, contact = :contact
        WHERE household_id = :household AND id = :item AND kind = :kind
          AND (:owner OR member_account_id = :actor)
        """;
    JdbcClient.StatementSpec write =
        jdbc.sql(sql)
            .param("household", householdId)
            .param("kind", item.kind().name())
            .param("name", FormText.required(item.name(), "档案名称", 80))
            .param("notes", FormText.optional(item.notes(), "说明", 400))
            .param("preferences", FormText.optional(item.preferences(), "饮食偏好", 250))
            .param("restrictions", FormText.optional(item.restrictions(), "忌口", 250))
            .param("address", FormText.optional(item.address(), "地址", 250))
            .param("contact", FormText.optional(item.contact(), "联系方式", 80));
    if (itemId != null) {
      write.param("item", itemId).param("owner", owner).param("actor", actor.accountId());
    }
    if (write.update() == 0) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到对应档案。");
    }
  }

  boolean hasMembership(Actor actor) {
    return jdbc.sql("SELECT 1 FROM household_occupancy WHERE account_id = :account")
        .param("account", actor.accountId())
        .query(Integer.class)
        .optional()
        .isPresent();
  }

  void requireUnassigned(Actor actor) {
    if (hasMembership(actor)) {
      throw alreadyAssigned();
    }
  }

  static ResponseStatusException alreadyAssigned() {
    return new ResponseStatusException(HttpStatus.CONFLICT, "你已属于一个家庭。");
  }

  void addMemberProfile(long householdId, Actor member) {
    jdbc.sql(
            """
        INSERT INTO household_item (household_id, kind, name, member_account_id)
        VALUES (:household, 'MEMBER', :name, :member)
        ON CONFLICT (household_id, member_account_id) DO NOTHING
        """)
        .param("household", householdId)
        .param("name", member.displayName())
        .param("member", member.accountId())
        .update();
  }

  @Transactional
  public void grant(
      long householdId, long accountId, long targetId, Area area, Action action, Actor actor) {
    requireOwner(householdId, actor);
    boolean utility = area == Area.UTILITY;
    if (utility) {
      if (!Action.utilities().contains(action)
          || jdbc.sql(
                  """
          SELECT 1 FROM household_utility WHERE household_id = :household
            AND utility_account_id = :target
          """)
              .param("household", householdId)
              .param("target", targetId)
              .query(Integer.class)
              .optional()
              .isEmpty()) {
        throw badPermission();
      }
    } else if (!Action.services().contains(action)
        || jdbc.sql(
                """
        SELECT kind FROM household_item WHERE household_id = :household AND id = :target
        """)
            .param("household", householdId)
            .param("target", targetId)
            .query(ObjectKind.class)
            .optional()
            .filter(area::supports)
            .isEmpty()) {
      throw badPermission();
    }
    if (jdbc.sql(
            """
        SELECT 1 FROM household_link l JOIN community_role r ON r.account_id = l.account_id
        WHERE l.household_id = :household AND l.account_id = :grantee AND r.community_id = :community
          AND r.role = 'RESIDENT' AND l.removed_at IS NULL
        """)
        .param("household", householdId)
        .param("grantee", accountId)
        .param("community", actor.communityId())
        .query(Integer.class)
        .optional()
        .isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请先邀请居民加入本家庭。");
    }
    jdbc.sql(
            """
        INSERT INTO family_grant
          (household_id, grantee_account_id, item_id, utility_account_id, area, action, granted_by)
        VALUES (:household, :grantee, :item, :utility, :area, :action, :owner)
        ON CONFLICT DO NOTHING
        """)
        .param("household", householdId)
        .param("grantee", accountId)
        .param("item", utility ? null : targetId, Types.BIGINT)
        .param("utility", utility ? targetId : null, Types.BIGINT)
        .param("area", area.name())
        .param("action", action.name())
        .param("owner", actor.accountId())
        .update();
  }

  @Transactional
  public int grantBatch(
      long householdId,
      long accountId,
      List<Long> targetIds,
      List<Area> areas,
      List<Action> actions,
      Actor actor) {
    requireOwner(householdId, actor);
    if (targetIds == null
        || targetIds.isEmpty()
        || areas == null
        || areas.isEmpty()
        || actions == null
        || actions.isEmpty()) {
      throw badPermission();
    }
    if (jdbc.sql(
            """
        SELECT 1 FROM household_link l JOIN community_role r ON r.account_id = l.account_id
        WHERE l.household_id = :household AND l.account_id = :grantee AND r.community_id = :community
          AND r.role = 'RESIDENT' AND l.removed_at IS NULL
        """)
        .param("household", householdId)
        .param("grantee", accountId)
        .param("community", actor.communityId())
        .query(Integer.class)
        .optional()
        .isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请先邀请居民加入本家庭。");
    }
    int count = 0;
    for (Area area : areas) {
      boolean utility = area == Area.UTILITY;
      for (Long rawTargetId : targetIds) {
        if (rawTargetId == null) {
          continue;
        }
        long targetId = rawTargetId;
        boolean targetValid;
        if (utility) {
          targetValid =
              jdbc.sql(
                      """
                  SELECT 1 FROM household_utility
                  WHERE household_id = :household AND utility_account_id = :target
                  """)
                  .param("household", householdId)
                  .param("target", targetId)
                  .query(Integer.class)
                  .optional()
                  .isPresent();
        } else {
          targetValid =
              jdbc.sql(
                      """
                  SELECT kind FROM household_item WHERE household_id = :household AND id = :target
                  """)
                  .param("household", householdId)
                  .param("target", targetId)
                  .query(ObjectKind.class)
                  .optional()
                  .filter(area::supports)
                  .isPresent();
        }
        if (!targetValid) {
          continue;
        }
        for (Action action : actions) {
          if (action == null) {
            continue;
          }
          boolean actionValid =
              utility ? Action.utilities().contains(action) : Action.services().contains(action);
          if (!actionValid) {
            continue;
          }
          jdbc.sql(
                  """
              INSERT INTO family_grant
                (household_id, grantee_account_id, item_id, utility_account_id, area, action, granted_by)
              VALUES (:household, :grantee, :item, :utility, :area, :action, :owner)
              ON CONFLICT DO NOTHING
              """)
              .param("household", householdId)
              .param("grantee", accountId)
              .param("item", utility ? null : targetId, Types.BIGINT)
              .param("utility", utility ? targetId : null, Types.BIGINT)
              .param("area", area.name())
              .param("action", action.name())
              .param("owner", actor.accountId())
              .update();
          count++;
        }
      }
    }
    if (count == 0) {
      throw badPermission();
    }
    return count;
  }

  @Transactional
  public void revoke(long householdId, long grantId, Actor actor) {
    requireOwner(householdId, actor);
    // An in-flight bill delivery holds a shared lock on the same utility account.
    jdbc.sql(
            """
            SELECT u.id FROM utility_account u JOIN family_grant g ON g.utility_account_id = u.id
            WHERE g.household_id = :household AND g.id = :id
              AND g.action = 'RECEIVE_BILL' AND g.revoked_at IS NULL
            FOR NO KEY UPDATE OF u
            """)
        .param("household", householdId)
        .param("id", grantId)
        .query(Long.class)
        .optional();
    if (jdbc.sql(
                """
        UPDATE family_grant SET revoked_at = CURRENT_TIMESTAMP, revoked_by = :owner
        WHERE household_id = :household AND id = :id AND revoked_at IS NULL
        """)
            .param("owner", actor.accountId())
            .param("household", householdId)
            .param("id", grantId)
            .update()
        == 0) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到生效的授权。");
    }
    handoffs.recordRevocation(householdId, grantId);
  }

  public List<Household> adminList(Actor actor) {
    actor.requireRole(Role.ADMIN);
    return jdbc.sql(
            """
        SELECT h.id, h.owner_account_id, h.name, a.display_name AS owner_name
        FROM household h JOIN portal_account a ON a.id = h.owner_account_id
        WHERE h.community_id = :community AND h.archived_at IS NULL ORDER BY h.name, h.id
        """)
        .param("community", actor.communityId())
        .query(Household.class)
        .list();
  }

  @Transactional
  public long linkUtility(
      long householdId, UtilityKind kind, String number, String address, Actor actor) {
    actor.requireRole(Role.ADMIN);
    inCommunity(householdId, actor, true);
    String accountNumber = FormText.required(number, "水电户号", 80);
    String serviceAddress = FormText.required(address, "服务地址", 250);
    jdbc.sql(
            """
        INSERT INTO utility_account (community_id, kind, account_number, address)
        VALUES (:community, :kind, :number, :address)
        ON CONFLICT (community_id, kind, account_number) DO NOTHING
        """)
        .param("community", actor.communityId())
        .param("kind", kind.name())
        .param("number", accountNumber)
        .param("address", serviceAddress)
        .update();
    Utility account =
        jdbc.sql(
                """
        SELECT id, kind, account_number, address FROM utility_account
        WHERE community_id = :community AND kind = :kind AND account_number = :number FOR NO KEY UPDATE
        """)
            .param("community", actor.communityId())
            .param("kind", kind.name())
            .param("number", accountNumber)
            .query(Utility.class)
            .single();
    if (!account.address().equals(serviceAddress)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "该户号已存在，请核对已登记的服务地址。");
    }
    if (jdbc.sql(
            """
        SELECT EXISTS (SELECT 1 FROM household_utility
          WHERE utility_account_id = :utility AND household_id <> :household)
        """)
        .param("utility", account.id())
        .param("household", householdId)
        .query(Boolean.class)
        .single()) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "此户号已关联其他家庭，请先核对归属。");
    }
    jdbc.sql(
            """
        INSERT INTO household_utility (household_id, utility_account_id)
        VALUES (:household, :utility) ON CONFLICT DO NOTHING
        """)
        .param("household", householdId)
        .param("utility", account.id())
        .update();
    return account.id();
  }

  public List<MembershipConflict> membershipConflicts(Actor actor) {
    actor.requireRole(Role.ADMIN);
    return jdbc.sql(
            """
        SELECT a.id AS account_id, a.username, a.display_name, h.id AS household_id,
          h.name AS household_name
        FROM household_occupancy o JOIN portal_account a ON a.id = o.account_id
        JOIN household_membership_records m ON m.account_id = a.id
        JOIN household h ON h.id = m.household_id
        WHERE o.household_id IS NULL AND h.community_id = :community
        ORDER BY a.id, h.id
        """)
        .param("community", actor.communityId())
        .query(MembershipConflict.class)
        .list();
  }

  void requireOwner(long householdId, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (!inCommunity(householdId, actor, true).ownedBy(actor)) {
      throw new AccessDeniedException("仅家庭负责人可执行此操作。");
    }
  }

  private Household inCommunity(long householdId, Actor actor, boolean lock) {
    return jdbc.sql(
            """
        SELECT h.id, h.owner_account_id, h.name, a.display_name AS owner_name
        FROM household h JOIN portal_account a ON a.id = h.owner_account_id
        WHERE h.id = :household AND h.community_id = :community AND h.archived_at IS NULL
        """
                + (lock ? " FOR NO KEY UPDATE OF h" : ""))
        .param("household", householdId)
        .param("community", actor.communityId())
        .query(Household.class)
        .optional()
        .orElseThrow(this::missingHousehold);
  }

  private ResponseStatusException missingHousehold() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到可查看的家庭档案。");
  }

  private ResponseStatusException badPermission() {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, "档案对象、服务与授权动作不匹配。");
  }
}
