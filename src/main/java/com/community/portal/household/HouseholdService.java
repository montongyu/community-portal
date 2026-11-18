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

  public record Household(long id, long ownerAccountId, String name) {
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
      String contact) {}

  public record ContactLink(
      long accountId, String username, String displayName, String relationship) {}

  public record Utility(long id, UtilityKind kind, String accountNumber, String address) {}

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
        SELECT h.id, h.owner_account_id, h.name FROM household h
        WHERE h.community_id = :community AND (h.owner_account_id = :account
          OR EXISTS (SELECT 1 FROM household_link l WHERE l.household_id = h.id
                     AND l.account_id = :account))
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
        SELECT i.id, i.kind, i.name, i.notes, i.preferences, i.restrictions, i.address, i.contact
        FROM household_item i WHERE i.household_id = :household
          AND (:owner OR EXISTS (SELECT 1 FROM family_grant g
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
        SELECT a.id AS account_id, a.username, a.display_name, l.relationship
        FROM household_link l JOIN portal_account a ON a.id = l.account_id
        WHERE l.household_id = :household ORDER BY a.username
        """)
        .param("household", household.id())
        .query(ContactLink.class)
        .list();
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
    return jdbc.sql(
            """
        INSERT INTO household (community_id, owner_account_id, name)
        VALUES (:community, :account, :name) ON CONFLICT DO NOTHING RETURNING id
        """)
        .param("community", actor.communityId())
        .param("account", actor.accountId())
        .param("name", FormText.required(name, "家庭名称", 80))
        .query(Long.class)
        .optional()
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "家庭名称已存在。"));
  }

  @Transactional
  public void saveItem(long householdId, Long itemId, ItemForm item, Actor actor) {
    requireOwner(householdId, actor);
    if (item.kind() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择档案类型。");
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
      write.param("item", itemId);
    }
    if (write.update() == 0) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到对应档案。");
    }
  }

  @Transactional
  public void linkResident(long householdId, String username, String relationship, Actor actor) {
    requireOwner(householdId, actor);
    int linked =
        jdbc.sql(
                """
        INSERT INTO household_link (household_id, account_id, relationship)
        SELECT :household, a.id, :relationship
        FROM portal_account a JOIN community_role r ON r.account_id = a.id
        WHERE a.username = :username AND a.id <> :owner AND r.community_id = :community
          AND r.role = 'RESIDENT'
        ON CONFLICT (household_id, account_id) DO UPDATE SET relationship = EXCLUDED.relationship
        """)
            .param("household", householdId)
            .param("owner", actor.accountId())
            .param("community", actor.communityId())
            .param("username", FormText.required(username, "居民账号", 64))
            .param("relationship", FormText.required(relationship, "关联说明", 60))
            .update();
    if (linked == 0) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择本社区的其他居民账号。");
    }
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
          AND r.role = 'RESIDENT'
        """)
        .param("household", householdId)
        .param("grantee", accountId)
        .param("community", actor.communityId())
        .query(Integer.class)
        .optional()
        .isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请先关联本社区的居民账号。");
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
        SELECT id, owner_account_id, name FROM household WHERE community_id = :community
        ORDER BY name, id
        """)
        .param("community", actor.communityId())
        .query(Household.class)
        .list();
  }

  @Transactional
  public void linkUtility(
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
        WHERE community_id = :community AND kind = :kind AND account_number = :number
        """)
            .param("community", actor.communityId())
            .param("kind", kind.name())
            .param("number", accountNumber)
            .query(Utility.class)
            .single();
    if (!account.address().equals(serviceAddress)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "该户号已存在，请核对已登记的服务地址。");
    }
    jdbc.sql(
            """
        INSERT INTO household_utility (household_id, utility_account_id)
        VALUES (:household, :utility) ON CONFLICT DO NOTHING
        """)
        .param("household", householdId)
        .param("utility", account.id())
        .update();
  }

  private void requireOwner(long householdId, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (!inCommunity(householdId, actor, true).ownedBy(actor)) {
      throw new AccessDeniedException("仅家庭负责人可变更档案、关联及授权。");
    }
  }

  private Household inCommunity(long householdId, Actor actor, boolean lock) {
    return jdbc.sql(
            """
        SELECT id, owner_account_id, name FROM household
        WHERE id = :household AND community_id = :community
        """
                + (lock ? " FOR NO KEY UPDATE" : ""))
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
