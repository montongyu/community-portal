package com.community.portal.identity;

import com.community.portal.web.BusinessList;
import com.community.portal.web.FormText;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class RegistrationService {
  public record Community(long id, String name) {}

  public record Form(
      Role identity,
      String username,
      String displayName,
      Long communityId,
      String password,
      String confirmPassword,
      String invitation) {}

  public record Application(
      long id,
      String username,
      String displayName,
      Role role,
      String accountStatus,
      OffsetDateTime registeredAt,
      String note,
      String reviewer,
      OffsetDateTime reviewedAt) {}

  public enum Decision {
    ENABLED,
    REJECTED
  }

  private final JdbcClient jdbc;
  private final PasswordEncoder encoder;
  private final ZoneId zone;

  RegistrationService(JdbcClient jdbc, PasswordEncoder encoder, ZoneId zone) {
    this.jdbc = jdbc;
    this.encoder = encoder;
    this.zone = zone;
  }

  public List<Community> communities() {
    return jdbc.sql("SELECT id, name FROM community ORDER BY name").query(Community.class).list();
  }

  @Transactional
  public Role register(Form form) {
    if (form.identity() == null
        || form.communityId() == null
        || jdbc.sql("SELECT 1 FROM community WHERE id = :community")
            .param("community", form.communityId())
            .query(Integer.class)
            .optional()
            .isEmpty()) {
      throw bad("请选择有效的身份和所属社区。");
    }
    String username = validateUsername(form.username());
    String name = IdentityService.validateDisplayName(form.displayName());
    validatePassword(form.password());
    if (!form.password().equals(form.confirmPassword())) {
      throw bad("两次输入的密码不一致。");
    }
    String status =
        switch (form.identity()) {
          case RESIDENT, ADMIN -> "ENABLED";
          default -> "PENDING";
        };
    Long id =
        jdbc.sql(
                """
        INSERT INTO portal_account (username, display_name, password_hash, account_status)
        VALUES (:username, :name, :password, :status) ON CONFLICT (username) DO NOTHING RETURNING id
        """)
            .param("username", username)
            .param("name", name)
            .param("password", encoder.encode(form.password()))
            .param("status", status)
            .query(Long.class)
            .optional()
            .orElseThrow(() -> bad("该账号已被使用，请换一个。"));
    if (form.identity() == Role.ADMIN) {
      String token = FormText.required(form.invitation(), "管理员邀请", 100);
      if (jdbc.sql(
                  """
          UPDATE admin_invitation SET consumed_by = :account, consumed_at = CURRENT_TIMESTAMP
          WHERE token_hash = :hash AND community_id = :community
            AND consumed_by IS NULL AND expires_at > CURRENT_TIMESTAMP
          """)
              .param("account", id)
              .param("hash", digest(token))
              .param("community", form.communityId())
              .update()
          != 1) {
        throw bad("需要该社区有效且未使用的管理员邀请。");
      }
    }
    jdbc.sql(
            """
        INSERT INTO community_role (account_id, community_id, role) VALUES (:account, :community, :role)
        """)
        .param("account", id)
        .param("community", form.communityId())
        .param("role", form.identity().name())
        .update();
    return form.identity();
  }

  static String validateUsername(String raw) {
    String username = FormText.required(raw, "账号", 40).toLowerCase(Locale.ROOT);
    if (!username.matches("[a-z][a-z0-9_.-]{2,39}")) {
      throw bad("账号须以字母开头，使用 3 至 40 位字母、数字、点、下划线或短横线。");
    }
    return username;
  }

  static void validatePassword(String password) {
    if (password == null
        || password.length() < 8
        || password.getBytes(StandardCharsets.UTF_8).length > 72) {
      throw bad("密码至少 8 个字符，UTF-8 长度不超过 72 字节。");
    }
  }

  @Transactional(
      readOnly = true,
      isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  public BusinessList.Page<Application> applications(BusinessList.Request browse, Actor actor) {
    actor.requireRole(Role.ADMIN);
    var source =
        """
        SELECT a.id, a.username, a.display_name, r.role, a.account_status, a.registered_at,
          rr.note, p.display_name AS reviewer, rr.reviewed_at
        FROM portal_account a JOIN community_role r ON r.account_id = a.id
        LEFT JOIN registration_review rr ON rr.account_id = a.id
        LEFT JOIN portal_account p ON p.id = rr.approved_by
        WHERE r.community_id = :community AND (a.account_status = 'PENDING' OR rr.account_id IS NOT NULL)
        """;
    return BusinessList.read(
        sql ->
            jdbc.sql(sql).param("community", actor.communityId()).param("browseZone", zone.getId()),
        source,
        null,
        new BusinessList.Fields(
            "concat(id,' ',username,' ',display_name)",
            "timezone(:browseZone,registered_at)::date",
            "申请日期",
            "account_status",
            List.of(
                new BusinessList.Option("PENDING", "待审核"),
                new BusinessList.Option("ENABLED", "已启用"),
                new BusinessList.Option("REJECTED", "已驳回"),
                new BusinessList.Option("REVIEW_REQUIRED", "待身份复核")),
            "account_status='PENDING'",
            "(account_status='PENDING') DESC,id DESC",
            "搜索账号、姓名或编号"),
        browse,
        Application.class);
  }

  @Transactional
  public void decide(long account, Decision decision, String note, Actor actor) {
    actor.requireRole(Role.ADMIN);
    String reason = FormText.required(note, "审核依据", 350);
    if (jdbc.sql(
                """
        UPDATE portal_account a SET account_status = :status
        FROM community_role r WHERE r.account_id = a.id AND r.community_id = :community
          AND r.role IN ('PARTNER', 'RESTAURANT', 'COURIER', 'CARER')
          AND a.id = :account AND a.account_status = 'PENDING'
        """)
            .param("status", decision.name())
            .param("community", actor.communityId())
            .param("account", account)
            .update()
        != 1) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到本社区待审核的工作人员申请。");
    }
    jdbc.sql(
            """
        INSERT INTO registration_review (account_id, approved_by, result, note) VALUES (:id, :actor, :result, :note)
        """)
        .param("id", account)
        .param("actor", actor.accountId())
        .param("result", decision.name())
        .param("note", reason)
        .update();
  }

  @Transactional
  public String invite(Actor actor) {
    actor.requireRole(Role.ADMIN);
    String token = UUID.randomUUID().toString();
    jdbc.sql(
            """
        INSERT INTO admin_invitation (token_hash, community_id, created_by, expires_at)
        VALUES (:hash, :community, :actor, CURRENT_TIMESTAMP + INTERVAL '7 days')
        """)
        .param("hash", digest(token))
        .param("community", actor.communityId())
        .param("actor", actor.accountId())
        .update();
    return token;
  }

  private static String digest(String token) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException unavailable) {
      throw new IllegalStateException(unavailable);
    }
  }

  private static ResponseStatusException bad(String reason) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
  }
}
