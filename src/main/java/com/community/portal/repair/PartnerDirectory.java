package com.community.portal.repair;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.BusinessList;
import com.community.portal.web.FormText;
import java.sql.Types;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PartnerDirectory {
  public enum Status {
    ACTIVE("合作中"),
    SUSPENDED("暂停派单"),
    TERMINATED("终止合作");
    public final String label;

    Status(String label) {
      this.label = label;
    }
  }

  public record Partner(long id, String displayName) {}

  public record Profile(
      long id,
      String displayName,
      Status status,
      String organization,
      String contact,
      String coverage,
      String feeNotes,
      LocalTime availableFrom,
      LocalTime availableUntil,
      int revision,
      boolean accountEnabled) {}

  public record Work(long id, RepairStatus status, RepairCategory category) {}

  public record Change(
      String actor, Status status, String note, java.time.OffsetDateTime occurredAt) {}

  public record Form(
      Status status,
      String organization,
      String contact,
      String coverage,
      String feeNotes,
      @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) LocalTime availableFrom,
      @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) LocalTime availableUntil,
      List<RepairCategory> categories,
      String note,
      Integer revision,
      Boolean confirmed) {}

  private static final String PEOPLE =
      """
      SELECT a.id, a.display_name, p.status, p.organization, p.contact, p.coverage, p.fee_notes,
        p.available_from, p.available_until, coalesce(p.catalog_revision,0) AS revision,
        a.account_status='ENABLED' AS account_enabled
      FROM community_role r JOIN portal_account a ON a.id = r.account_id
      LEFT JOIN repair_partner_profile p ON p.community_id = r.community_id AND p.account_id = a.id
      WHERE r.community_id = :community AND r.role = 'PARTNER'
      """;
  private static final String CANDIDATES =
      """
      SELECT a.id, a.display_name
      FROM repair_partner p
      JOIN repair_partner_profile pr ON pr.community_id = p.community_id AND pr.account_id = p.account_id
      JOIN portal_account a ON a.id = p.account_id
      JOIN community_role r ON r.account_id = a.id AND r.community_id = p.community_id
      LEFT JOIN repair_booking b ON b.order_id = :order
      WHERE p.community_id = :community AND p.service_category = :category AND p.active
        AND r.role = 'PARTNER' AND a.account_status = 'ENABLED' AND pr.status = 'ACTIVE'
        AND (b.order_id IS NULL OR (
          (pr.available_from IS NULL OR (
            CAST(timezone(:zone, b.starts_at) AS time) >= pr.available_from
            AND CAST(timezone(:zone, b.ends_at) AS time) <= pr.available_until
          ))
          AND NOT EXISTS (
            SELECT 1 FROM repair_order other JOIN repair_booking slot ON slot.order_id = other.id
            WHERE other.community_id = p.community_id AND other.assignee_account_id = p.account_id
              AND other.id <> :order AND other.status IN ('ASSIGNED', 'AWAITING_INSPECTION')
              AND b.starts_at < slot.ends_at AND b.ends_at > slot.starts_at
          )
        ))
      """;

  private final JdbcClient jdbc;
  private final ZoneId zone;

  public PartnerDirectory(JdbcClient jdbc, ZoneId zone) {
    this.jdbc = jdbc;
    this.zone = zone;
  }

  @Transactional(
      readOnly = true,
      isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  public BusinessList.Page<Profile> list(BusinessList.Request browse, Actor actor) {
    actor.requireRole(Role.ADMIN);
    var statuses = new java.util.ArrayList<BusinessList.Option>();
    statuses.add(new BusinessList.Option("NEW", "待建档"));
    for (var status : Status.values())
      statuses.add(new BusinessList.Option(status.name(), status.label));
    return BusinessList.read(
        sql -> jdbc.sql(sql).param("community", actor.communityId()),
        PEOPLE,
        null,
        new BusinessList.Fields(
            "concat(id,' ',display_name,' ',organization,' ',coverage)",
            null,
            null,
            "coalesce(status,'NEW')",
            statuses,
            "status IS NULL AND account_enabled",
            "display_name,id",
            "搜索合作人员、机构或服务范围"),
        browse,
        Profile.class);
  }

  public Profile get(long account, Actor actor) {
    actor.requireRole(Role.ADMIN);
    return jdbc.sql(PEOPLE + " AND a.id = :account")
        .param("community", actor.communityId())
        .param("account", account)
        .query(Profile.class)
        .optional()
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到本社区合作人员账号。"));
  }

  public List<RepairCategory> categories(long account, Actor actor) {
    actor.requireRole(Role.ADMIN);
    return jdbc.sql(
            """
        SELECT service_category FROM repair_partner
        WHERE community_id = :community AND account_id = :account AND active ORDER BY service_category
        """)
        .param("community", actor.communityId())
        .param("account", account)
        .query(RepairCategory.class)
        .list();
  }

  public List<Change> changes(long account, Actor actor) {
    actor.requireRole(Role.ADMIN);
    return jdbc.sql(
            """
        SELECT a.display_name AS actor, c.status, c.note, c.occurred_at
        FROM repair_partner_change c JOIN portal_account a ON a.id = c.actor_account_id
        WHERE c.community_id = :community AND c.account_id = :account ORDER BY c.id DESC
        """)
        .param("community", actor.communityId())
        .param("account", account)
        .query(Change.class)
        .list();
  }

  List<Work> inProgress(long account, Actor actor) {
    get(account, actor);
    return jdbc.sql(
            """
        SELECT id,status,service_category AS category FROM repair_order r
        WHERE community_id=:community AND assignee_account_id=:account
          AND status IN ('ASSIGNED','AWAITING_INSPECTION')
          AND NOT EXISTS (SELECT 1 FROM repair_public_merge m WHERE m.original_id=r.id)
        ORDER BY id
        """)
        .param("community", actor.communityId())
        .param("account", account)
        .query(Work.class)
        .list();
  }

  @Transactional
  public void save(long account, Form form, Actor actor) {
    actor.requireRole(Role.ADMIN);
    jdbc.sql(
            """
        SELECT 1 FROM community_role r JOIN portal_account a ON a.id=r.account_id
        WHERE r.community_id=:community AND r.account_id=:account AND r.role='PARTNER'
        FOR UPDATE OF r FOR SHARE OF a
        """)
        .param("community", actor.communityId())
        .param("account", account)
        .query(Integer.class)
        .optional()
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到本社区合作人员。"));
    var old = get(account, actor);
    int expected = form.revision() == null ? 0 : form.revision();
    if (old.revision() != expected)
      throw new ResponseStatusException(HttpStatus.CONFLICT, "合作档案已更新，请核对最新版本。");
    if (form.status() == null
        || (form.availableFrom() == null) != (form.availableUntil() == null)
        || (form.availableFrom() != null
            && !form.availableFrom().isBefore(form.availableUntil()))) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择合作状态，且每日可服务起止时间须成对填写。");
    }
    List<RepairCategory> categories = form.categories() == null ? List.of() : form.categories();
    if (form.status() == Status.ACTIVE && categories.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "合作中人员至少需要一个服务类别。");
    }
    if (form.status() == Status.ACTIVE && !old.accountEnabled()) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "恢复派单前须先按现有账号管理流程启用账号。");
    }
    if (old.revision() != 0
        && ((old.status() != form.status() && form.status() != Status.ACTIVE)
            || !categories.containsAll(categories(account, actor)))
        && !Boolean.TRUE.equals(form.confirmed())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请核对在办工单并确认会暂停新增派单的变更。");
    }
    String note = FormText.required(form.note(), "维护原因", 400);
    jdbc.sql(
            """
        INSERT INTO repair_partner_profile
          (community_id, account_id, status, organization, contact, coverage, fee_notes,
           available_from, available_until)
        VALUES (:community, :account, :status, :organization, :contact, :coverage, :fee, :start, :end)
        ON CONFLICT (community_id, account_id) DO UPDATE SET status = EXCLUDED.status,
          organization = EXCLUDED.organization, contact = EXCLUDED.contact, coverage = EXCLUDED.coverage,
          fee_notes = EXCLUDED.fee_notes, available_from = EXCLUDED.available_from,
          available_until = EXCLUDED.available_until, catalog_revision=repair_partner_profile.catalog_revision+1
        """)
        .param("community", actor.communityId())
        .param("account", account)
        .param("status", form.status().name())
        .param("organization", FormText.optional(form.organization(), "服务单位", 120))
        .param("contact", FormText.optional(form.contact(), "联系方式", 80))
        .param("coverage", FormText.optional(form.coverage(), "服务范围", 160))
        .param("fee", FormText.optional(form.feeNotes(), "收费说明", 400))
        .param("start", form.availableFrom(), Types.TIME)
        .param("end", form.availableUntil(), Types.TIME)
        .update();
    jdbc.sql(
            """
        UPDATE repair_partner SET active = false WHERE community_id = :community AND account_id = :account
        """)
        .param("community", actor.communityId())
        .param("account", account)
        .update();
    for (RepairCategory category : categories.stream().distinct().toList()) {
      jdbc.sql(
              """
          INSERT INTO repair_partner (community_id, account_id, service_category, active)
          VALUES (:community, :account, :category, true)
          ON CONFLICT (community_id, account_id, service_category) DO UPDATE SET active = true
          """)
          .param("community", actor.communityId())
          .param("account", account)
          .param("category", category.name())
          .update();
    }
    jdbc.sql(
            """
        INSERT INTO repair_partner_change (community_id, account_id, actor_account_id, status, note)
        VALUES (:community, :account, :actor, :status, :note)
        """)
        .param("community", actor.communityId())
        .param("account", account)
        .param("actor", actor.accountId())
        .param("status", form.status().name())
        .param("note", note)
        .update();
  }

  @Transactional
  void deleteUnreferenced(long account, int revision, Actor actor) {
    actor.requireRole(Role.ADMIN);
    var found =
        jdbc.sql(
                """
        SELECT catalog_revision FROM repair_partner_profile WHERE community_id=:community AND account_id=:account FOR UPDATE
        """)
            .param("community", actor.communityId())
            .param("account", account)
            .query(Integer.class)
            .optional();
    get(account, actor);
    if (found.isEmpty() || found.get() != revision)
      throw new ResponseStatusException(HttpStatus.CONFLICT, "合作档案已变化。");
    if (jdbc.sql(
            """
        SELECT EXISTS(SELECT 1 FROM repair_order WHERE community_id=:community AND assignee_account_id=:account
          UNION ALL SELECT 1 FROM repair_assignment x JOIN repair_order r ON r.id=x.order_id
            WHERE r.community_id=:community AND (x.previous_id=:account OR x.assignee_id=:account)
          UNION ALL SELECT 1 FROM repair_partner_change WHERE community_id=:community AND account_id=:account
          UNION ALL SELECT 1 FROM repair_quality_warning WHERE community_id=:community AND partner_id=:account)
        """)
        .param("community", actor.communityId())
        .param("account", account)
        .query(Boolean.class)
        .single()) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "合作档案已有工单、交接、维护或信誉引用，请暂停派单并保留历史。");
    }
    jdbc.sql("DELETE FROM repair_partner WHERE community_id=:community AND account_id=:account")
        .param("community", actor.communityId())
        .param("account", account)
        .update();
    jdbc.sql(
            "DELETE FROM repair_partner_profile WHERE community_id=:community AND account_id=:account")
        .param("community", actor.communityId())
        .param("account", account)
        .update();
  }

  List<Partner> candidates(RepairOrder order, Actor actor) {
    return candidates(CANDIDATES + " ORDER BY a.display_name, a.id", order, actor)
        .query(Partner.class)
        .list();
  }

  Partner lockCandidate(RepairOrder order, long assignee, Actor actor) {
    jdbc.sql(
            """
        SELECT 1 FROM community_role r JOIN portal_account a ON a.id=r.account_id
        WHERE r.community_id=:community AND r.account_id=:account AND r.role='PARTNER'
          AND a.account_status='ENABLED' FOR SHARE OF r,a
        """)
        .param("community", actor.communityId())
        .param("account", assignee)
        .query(Integer.class)
        .optional()
        .orElseThrow(this::unavailable);
    // Serialize assignments to one person before evaluating their current bookings.
    jdbc.sql(
            """
        SELECT 1 FROM repair_partner_profile
        WHERE community_id = :community AND account_id = :account FOR UPDATE
        """)
        .param("community", actor.communityId())
        .param("account", assignee)
        .query(Integer.class)
        .optional()
        .orElseThrow(this::unavailable);
    return candidates(CANDIDATES + " AND a.id = :assignee", order, actor)
        .param("assignee", assignee)
        .query(Partner.class)
        .optional()
        .orElseThrow(this::unavailable);
  }

  private JdbcClient.StatementSpec candidates(String sql, RepairOrder order, Actor actor) {
    return jdbc.sql(sql)
        .param("community", actor.communityId())
        .param("order", order.getId())
        .param("category", order.getServiceCategory())
        .param("zone", zone.getId());
  }

  private ResponseStatusException unavailable() {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, "该人员无法承接此类别或当前预约时段。");
  }
}
