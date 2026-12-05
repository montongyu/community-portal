package com.community.portal.mutual;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
public class MutualBank {
  public enum Category {
    ERRAND("代办跑腿"),
    SHOPPING("代买代购"),
    REPAIR("小修小补"),
    COMPANION("陪伴照料"),
    OTHER("其他互助");

    public final String label;

    Category(String label) {
      this.label = label;
    }
  }

  public enum Status {
    OPEN("待认领"),
    CLAIMED("已认领"),
    DONE("待发布人确认"),
    CONFIRMED("已完成"),
    CANCELLED("已撤销");

    public final String label;

    Status(String label) {
      this.label = label;
    }
  }

  private static final String TASK_SELECT =
      """
      SELECT t.id, t.title, t.description, t.category, t.hours, t.location, t.needed_before,
        t.contact_name, t.contact_phone,
        t.status, t.author_id, a.display_name AS author_name, t.claimer_id,
        c.display_name AS claimer_name, t.created_at
      FROM mutual_task t
      JOIN portal_account a ON a.id = t.author_id
      LEFT JOIN portal_account c ON c.id = t.claimer_id
      WHERE t.community_id = :community
      """;

  private final JdbcClient jdbc;

  MutualBank(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public record Task(
      long id,
      String title,
      String description,
      String category,
      BigDecimal hours,
      String location,
      LocalDate neededBefore,
      String contactName,
      String contactPhone,
      String status,
      String statusLabel,
      long authorId,
      String authorName,
      Long claimerId,
      String claimerName,
      OffsetDateTime createdAt) {}

  public record ContactDefaults(String contactName, String contactPhone, String location) {}

  public record LedgerEntry(
      long id, OffsetDateTime createdAt, BigDecimal hours, String kind, String note, String peer) {}

  public record Redemption(
      long id,
      String accountName,
      String reward,
      BigDecimal hours,
      String status,
      OffsetDateTime requestedAt,
      String decidedNote) {}

  public record Board(
      BigDecimal balance,
      BigDecimal earnedHours,
      int completedCount,
      int score,
      List<Task> open,
      List<Task> mine,
      List<Task> claimed,
      List<LedgerEntry> entries,
      List<Redemption> redemptions) {}

  public record PublishForm(
      String title,
      String description,
      Category category,
      BigDecimal hours,
      String location,
      LocalDate neededBefore,
      String contactName,
      String contactPhone) {}

  public record RedeemForm(String reward, BigDecimal hours) {}

  @Transactional(readOnly = true)
  public Board board(Actor actor) {
    actor.requireRole(Role.RESIDENT);
    BigDecimal balance = balance(actor.communityId(), actor.accountId());
    BigDecimal earned = earnedHours(actor.communityId(), actor.accountId());
    int completed = completedCount(actor.communityId(), actor.accountId());
    int score = Math.min(100, 60 + completed * 4);
    List<Task> open =
        jdbc.sql(TASK_SELECT + " AND t.status = 'OPEN' ORDER BY t.created_at DESC, t.id DESC")
            .param("community", actor.communityId())
            .query(this::mapTask)
            .list();
    List<Task> mine =
        jdbc.sql(TASK_SELECT + " AND t.author_id = :account ORDER BY t.created_at DESC, t.id DESC")
            .param("community", actor.communityId())
            .param("account", actor.accountId())
            .query(this::mapTask)
            .list();
    List<Task> claimed =
        jdbc.sql(
                TASK_SELECT
                    + " AND t.claimer_id = :account AND t.status IN ('CLAIMED', 'DONE', 'CONFIRMED')"
                    + " ORDER BY COALESCE(t.claimed_at, t.created_at) DESC, t.id DESC")
            .param("community", actor.communityId())
            .param("account", actor.accountId())
            .query(this::mapTask)
            .list();
    List<LedgerEntry> entries =
        jdbc.sql(
                """
                SELECT l.id, l.created_at, l.hours, l.kind, l.note, a.display_name
                FROM mutual_ledger l JOIN portal_account a ON a.id = l.account_id
                WHERE l.community_id = :community AND l.account_id = :account AND l.kind <> 'SPEND'
                ORDER BY l.id DESC LIMIT 12
                """)
            .param("community", actor.communityId())
            .param("account", actor.accountId())
            .query(
                (rs, rowNum) ->
                    new LedgerEntry(
                        rs.getLong("id"),
                        rs.getObject("created_at", OffsetDateTime.class),
                        rs.getBigDecimal("hours"),
                        rs.getString("kind"),
                        rs.getString("note"),
                        rs.getString("display_name")))
            .list();
    List<Redemption> redemptions =
        jdbc.sql(
                """
                SELECT r.id, a.display_name, r.reward, r.hours, r.status, r.requested_at, r.note
                FROM mutual_redemption r JOIN portal_account a ON a.id = r.account_id
                WHERE r.community_id = :community AND r.account_id = :account
                ORDER BY r.id DESC LIMIT 8
                """)
            .param("community", actor.communityId())
            .param("account", actor.accountId())
            .query(
                (rs, rowNum) ->
                    new Redemption(
                        rs.getLong("id"),
                        rs.getString("display_name"),
                        rs.getString("reward"),
                        rs.getBigDecimal("hours"),
                        rs.getString("status"),
                        rs.getObject("requested_at", OffsetDateTime.class),
                        rs.getString("note")))
            .list();
    return new Board(balance, earned, completed, score, open, mine, claimed, entries, redemptions);
  }

  @Transactional(readOnly = true)
  public ContactDefaults defaultContact(Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return jdbc.sql(
            """
            SELECT a.display_name,
              COALESCE(
                NULLIF(btrim(a.contact_phone), ''),
                (
                  SELECT hi.contact
                  FROM household_item hi
                  JOIN household h ON h.id = hi.household_id
                  WHERE h.community_id = :community
                    AND hi.member_account_id = a.id
                    AND hi.contact <> ''
                  ORDER BY hi.id
                  LIMIT 1
                ),
                ''
              ) AS contact_phone,
              COALESCE(
                (
                  SELECT hi.address
                  FROM household_item hi
                  JOIN household h ON h.id = hi.household_id
                  WHERE h.community_id = :community
                    AND hi.member_account_id = a.id
                    AND hi.address <> ''
                  ORDER BY hi.id
                  LIMIT 1
                ),
                ''
              ) AS address
            FROM portal_account a
            WHERE a.id = :account
            """)
        .param("community", actor.communityId())
        .param("account", actor.accountId())
        .query(
            (rs, rowNum) ->
                new ContactDefaults(
                    rs.getString("display_name") == null ? "" : rs.getString("display_name"),
                    rs.getString("contact_phone") == null ? "" : rs.getString("contact_phone"),
                    rs.getString("address") == null ? "" : rs.getString("address")))
        .optional()
        .orElse(new ContactDefaults("", "", ""));
  }

  @Transactional
  public long publish(PublishForm form, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (form.title() == null || form.title().isBlank() || form.title().length() > 100) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "互助标题需填写，且不超过 100 字。");
    }
    if (form.description() == null || form.description().isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请说明互助内容。");
    }
    String contactName = form.contactName() == null ? "" : form.contactName().strip();
    if (contactName.isBlank() || contactName.length() > 60) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写联系人姓名，且不超过 60 字。");
    }
    String contactPhone = form.contactPhone() == null ? "" : form.contactPhone().strip();
    if (contactPhone.isBlank() || contactPhone.length() > 40) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写联系电话，方便帮忙的邻居联系您。");
    }
    if (form.hours() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写预计时长。");
    }
    BigDecimal hours = form.hours().setScale(1, RoundingMode.HALF_UP);
    if (hours.compareTo(new BigDecimal("0.5")) < 0 || hours.compareTo(new BigDecimal("24")) > 0) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "预计时长需在 0.5 至 24 小时之间。");
    }
    return jdbc.sql(
            """
            INSERT INTO mutual_task
              (community_id, author_id, title, description, category, hours, location, needed_before,
               contact_name, contact_phone)
            VALUES (:community, :author, :title, :description, :category, :hours, :location, :needed,
                    :contactName, :contactPhone)
            RETURNING id
            """)
        .param("community", actor.communityId())
        .param("author", actor.accountId())
        .param("title", form.title().strip())
        .param("description", form.description().strip())
        .param("category", form.category() == null ? Category.OTHER.name() : form.category().name())
        .param("hours", hours)
        .param("location", form.location() == null ? "" : form.location().strip())
        .param("needed", form.neededBefore())
        .param("contactName", contactName)
        .param("contactPhone", contactPhone)
        .query(Long.class)
        .single();
  }

  @Transactional
  public void claim(long taskId, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    Task task = requireTask(taskId, actor.communityId());
    if (task.status() != null && !"OPEN".equals(task.status())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "该互助任务已被认领或已结束。");
    }
    if (task.authorId() == actor.accountId()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "不能认领自己发布的互助任务。");
    }
    int updated =
        jdbc.sql(
                """
                UPDATE mutual_task SET status = 'CLAIMED', claimer_id = :account,
                  claimed_at = clock_timestamp()
                WHERE id = :id AND community_id = :community AND status = 'OPEN'
                """)
            .param("account", actor.accountId())
            .param("id", taskId)
            .param("community", actor.communityId())
            .update();
    if (updated == 0) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "该互助任务已被其他邻居认领。");
    }
  }

  @Transactional
  public void unclaim(long taskId, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    int updated =
        jdbc.sql(
                """
                UPDATE mutual_task
                SET status = 'OPEN', claimer_id = NULL, claimed_at = NULL, done_at = NULL
                WHERE id = :id AND community_id = :community AND claimer_id = :account
                  AND status IN ('CLAIMED', 'DONE')
                """)
            .param("id", taskId)
            .param("community", actor.communityId())
            .param("account", actor.accountId())
            .update();
    if (updated == 0) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "只有尚未确认完成的已认领互助可以取消认领。");
    }
  }

  @Transactional
  public void finish(long taskId, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    int updated =
        jdbc.sql(
                """
                UPDATE mutual_task SET status = 'DONE', done_at = clock_timestamp()
                WHERE id = :id AND community_id = :community AND status = 'CLAIMED'
                  AND claimer_id = :account
                """)
            .param("id", taskId)
            .param("community", actor.communityId())
            .param("account", actor.accountId())
            .update();
    if (updated == 0) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "只有认领人可以标记该互助已完成。");
    }
  }

  @Transactional
  public void confirm(long taskId, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    Task task = requireTask(taskId, actor.communityId());
    if (task.authorId() != actor.accountId()) {
      throw new AccessDeniedException("只有发布人可以确认互助完成。");
    }
    if ("CONFIRMED".equals(task.status())) {
      return;
    }
    if (!"DONE".equals(task.status())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "该互助任务尚未由认领人标记完成。");
    }
    int updated =
        jdbc.sql(
                """
                UPDATE mutual_task SET status = 'CONFIRMED', confirmed_at = clock_timestamp()
                WHERE id = :id AND community_id = :community AND status = 'DONE'
                """)
            .param("id", taskId)
            .param("community", actor.communityId())
            .update();
    if (updated == 0) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "该互助任务状态已变化，请刷新后重试。");
    }
    Long claimer = task.claimerId();
    if (claimer == null) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "该互助任务缺少认领人。");
    }
    jdbc.sql(
            """
            INSERT INTO mutual_ledger (community_id, account_id, task_id, hours, kind, note)
            VALUES (:community, :account, :task, :hours, 'EARN', :note)
            """)
        .param("community", actor.communityId())
        .param("account", claimer)
        .param("task", taskId)
        .param("hours", task.hours())
        .param("note", "完成互助：" + task.title())
        .update();
  }

  @Transactional
  public void cancel(long taskId, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    int updated =
        jdbc.sql(
                """
                UPDATE mutual_task SET status = 'CANCELLED'
                WHERE id = :id AND community_id = :community AND author_id = :account
                  AND status = 'OPEN'
                """)
            .param("id", taskId)
            .param("community", actor.communityId())
            .param("account", actor.accountId())
            .update();
    if (updated == 0) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "只有待认领的任务可以由发布人撤销。");
    }
  }

  @Transactional
  public void redeem(RedeemForm form, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (form.reward() == null || form.reward().isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写兑换内容。");
    }
    BigDecimal hours = form.hours() == null ? null : form.hours().setScale(1, RoundingMode.HALF_UP);
    if (hours == null || hours.compareTo(new BigDecimal("0.5")) < 0) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "兑换时长至少 0.5 小时。");
    }
    BigDecimal balance = balance(actor.communityId(), actor.accountId());
    if (balance.compareTo(hours) < 0) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "可兑换时长不足。");
    }
    jdbc.sql(
            """
            INSERT INTO mutual_redemption (community_id, account_id, reward, hours)
            VALUES (:community, :account, :reward, :hours)
            """)
        .param("community", actor.communityId())
        .param("account", actor.accountId())
        .param("reward", form.reward().strip())
        .param("hours", hours)
        .update();
  }

  @Transactional(readOnly = true)
  public List<Redemption> pending(Actor actor) {
    actor.requireRole(Role.ADMIN);
    return jdbc.sql(
            """
            SELECT r.id, a.display_name, r.reward, r.hours, r.status, r.requested_at, r.note
            FROM mutual_redemption r JOIN portal_account a ON a.id = r.account_id
            WHERE r.community_id = :community
            ORDER BY CASE r.status WHEN 'PENDING' THEN 0 ELSE 1 END, r.id DESC
            LIMIT 40
            """)
        .param("community", actor.communityId())
        .query(
            (rs, rowNum) ->
                new Redemption(
                    rs.getLong("id"),
                    rs.getString("display_name"),
                    rs.getString("reward"),
                    rs.getBigDecimal("hours"),
                    rs.getString("status"),
                    rs.getObject("requested_at", OffsetDateTime.class),
                    rs.getString("note")))
        .list();
  }

  @Transactional
  public void decide(long redemptionId, boolean approve, String note, Actor actor) {
    actor.requireRole(Role.ADMIN);
    Redemption target = findRedemption(redemptionId, actor.communityId());
    if (!"PENDING".equals(target.status())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "该兑换申请已处理。");
    }
    BigDecimal balance = balance(actor.communityId(), accountOf(redemptionId));
    if (approve && balance.compareTo(target.hours()) < 0) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "申请人当前可兑换时长不足，无法通过。");
    }
    jdbc.sql(
            """
            UPDATE mutual_redemption SET status = :status, decided_by = :admin,
              decided_at = clock_timestamp(), note = :note
            WHERE id = :id AND community_id = :community AND status = 'PENDING'
            """)
        .param("status", approve ? "APPROVED" : "REJECTED")
        .param("admin", actor.accountId())
        .param("note", note == null ? "" : note.strip())
        .param("id", redemptionId)
        .param("community", actor.communityId())
        .update();
    if (approve) {
      jdbc.sql(
              """
              INSERT INTO mutual_ledger
                (community_id, account_id, redemption_id, hours, kind, note)
              VALUES (:community, :account, :redemption, :hours, 'REDEEM', :note)
              """)
          .param("community", actor.communityId())
          .param("account", accountOf(redemptionId))
          .param("redemption", redemptionId)
          .param("hours", target.hours().negate())
          .param("note", "兑换：" + target.reward())
          .update();
    }
  }

  private BigDecimal balance(long communityId, long accountId) {
    return jdbc.sql(
            """
            SELECT coalesce(sum(hours), 0) FROM mutual_ledger
            WHERE community_id = :community AND account_id = :account AND kind <> 'SPEND'
            """)
        .param("community", communityId)
        .param("account", accountId)
        .query(BigDecimal.class)
        .single();
  }

  private BigDecimal earnedHours(long communityId, long accountId) {
    return jdbc.sql(
            """
            SELECT coalesce(sum(hours), 0) FROM mutual_ledger
            WHERE community_id = :community AND account_id = :account AND hours > 0
            """)
        .param("community", communityId)
        .param("account", accountId)
        .query(BigDecimal.class)
        .single();
  }

  private int completedCount(long communityId, long accountId) {
    return jdbc.sql(
            """
            SELECT count(*) FROM mutual_task
            WHERE community_id = :community AND status = 'CONFIRMED'
              AND claimer_id = :account
            """)
        .param("community", communityId)
        .param("account", accountId)
        .query(Integer.class)
        .single();
  }

  private Task requireTask(long taskId, long communityId) {
    return jdbc
        .sql(TASK_SELECT + " AND t.id = :id")
        .param("community", communityId)
        .param("id", taskId)
        .query(this::mapTask)
        .optional()
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "互助任务不存在。"));
  }

  private Redemption findRedemption(long id, long communityId) {
    return jdbc.sql(
            """
            SELECT r.id, a.display_name, r.reward, r.hours, r.status, r.requested_at, r.note
            FROM mutual_redemption r JOIN portal_account a ON a.id = r.account_id
            WHERE r.id = :id AND r.community_id = :community
            """)
        .param("id", id)
        .param("community", communityId)
        .query(
            (rs, rowNum) ->
                new Redemption(
                    rs.getLong("id"),
                    rs.getString("display_name"),
                    rs.getString("reward"),
                    rs.getBigDecimal("hours"),
                    rs.getString("status"),
                    rs.getObject("requested_at", OffsetDateTime.class),
                    rs.getString("note")))
        .optional()
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "兑换申请不存在。"));
  }

  private long accountOf(long redemptionId) {
    return jdbc.sql("SELECT account_id FROM mutual_redemption WHERE id = :id")
        .param("id", redemptionId)
        .query(Long.class)
        .single();
  }

  private Task mapTask(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
    String status = rs.getString("status");
    return new Task(
        rs.getLong("id"),
        rs.getString("title"),
        rs.getString("description"),
        rs.getString("category"),
        rs.getBigDecimal("hours"),
        rs.getString("location"),
        rs.getObject("needed_before", LocalDate.class),
        rs.getString("contact_name") == null ? "" : rs.getString("contact_name"),
        rs.getString("contact_phone") == null ? "" : rs.getString("contact_phone"),
        status,
        Status.valueOf(status).label,
        rs.getLong("author_id"),
        rs.getString("author_name"),
        rs.getObject("claimer_id", Long.class),
        rs.getString("claimer_name"),
        rs.getObject("created_at", OffsetDateTime.class));
  }
}
