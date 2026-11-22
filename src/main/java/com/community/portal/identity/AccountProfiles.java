package com.community.portal.identity;

import com.community.portal.web.FormText;
import java.util.Objects;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AccountProfiles {
  private static final Pattern PHONE = Pattern.compile("\\+?[0-9][0-9 ()-]{4,30}");
  private static final Pattern EMAIL = Pattern.compile("[^\\s@]+@[^\\s@.]+(?:\\.[^\\s@.]+)+");

  private final JdbcClient jdbc;
  private final PasswordEncoder encoder;

  AccountProfiles(JdbcClient jdbc, PasswordEncoder encoder) {
    this.jdbc = jdbc;
    this.encoder = encoder;
  }

  public record Profile(String username, String accountStatus, String phone, String email) {}

  public Profile profile(Actor actor) {
    return jdbc.sql(
            """
        SELECT username, account_status, contact_phone AS phone, contact_email AS email
        FROM portal_account WHERE id = :id AND account_status = 'ENABLED'
        """)
        .param("id", actor.accountId())
        .query(Profile.class)
        .optional()
        .orElseThrow(AccountProfiles::denied);
  }

  public void save(Actor actor, String name, String phone, String email) {
    String currentName = IdentityService.validateDisplayName(name);
    String currentPhone = FormText.optional(phone, "手机号", 32);
    String currentEmail = FormText.optional(email, "邮箱", 254);
    if (!currentPhone.isEmpty()
        && (!PHONE.matcher(currentPhone).matches()
            || currentPhone.chars().filter(Character::isDigit).count() < 6
            || currentPhone.chars().filter(Character::isDigit).count() > 15)) {
      throw bad("请输入有效手机号或留空。");
    }
    if (!currentEmail.isEmpty() && !EMAIL.matcher(currentEmail).matches()) {
      throw bad("请输入有效邮箱或留空。");
    }
    if (jdbc.sql(
                """
        UPDATE portal_account SET display_name = :name, contact_phone = NULLIF(:phone, ''),
          contact_email = NULLIF(:email, '') WHERE id = :id AND account_status = 'ENABLED'
        """)
            .param("id", actor.accountId())
            .param("name", currentName)
            .param("phone", currentPhone)
            .param("email", currentEmail)
            .update()
        != 1) throw denied();
  }

  @Transactional
  public void changePassword(Actor actor, String current, String replacement, String confirmation) {
    RegistrationService.validatePassword(replacement);
    if (!Objects.equals(replacement, confirmation)) throw bad("两次输入的新密码不一致。");
    String hash =
        jdbc.sql(
                """
        SELECT password_hash FROM portal_account WHERE id = :id AND account_status = 'ENABLED'
        FOR UPDATE
        """)
            .param("id", actor.accountId())
            .query(String.class)
            .optional()
            .orElseThrow(AccountProfiles::denied);
    if (current == null
        || current.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72
        || !encoder.matches(current, hash)) throw bad("当前密码不正确。");
    if (encoder.matches(replacement, hash)) throw bad("新密码必须与当前密码不同。");
    jdbc.sql(
            """
        UPDATE portal_account SET password_hash = :hash, credential_version = credential_version + 1
        WHERE id = :id
        """)
        .param("id", actor.accountId())
        .param("hash", encoder.encode(replacement))
        .update();
  }

  private static ResponseStatusException bad(String reason) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
  }

  private static AccessDeniedException denied() {
    return new AccessDeniedException("当前账号无法操作个人资料。");
  }
}
