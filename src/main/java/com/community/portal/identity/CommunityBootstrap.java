package com.community.portal.identity;

import com.community.portal.web.FormText;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.JdbcClientAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Local command for creating a new community and its first administrator in one transaction. */
public final class CommunityBootstrap {
  private CommunityBootstrap() {}

  public static void run(Path input) {
    var configuration = new Properties();
    try (var reader = Files.newBufferedReader(input, StandardCharsets.UTF_8)) {
      configuration.load(reader);
    } catch (IOException error) {
      throw new IllegalArgumentException("无法读取本机初始化配置文件。", error);
    }
    String code = FormText.required(configuration.getProperty("community.code"), "社区编码", 32);
    if (!code.matches("[a-z][a-z0-9-]*")) {
      throw new IllegalArgumentException("社区编码须以小写字母开头，仅使用小写字母、数字和短横线。");
    }
    String community = FormText.required(configuration.getProperty("community.name"), "社区名称", 100);
    String username =
        RegistrationService.validateUsername(configuration.getProperty("admin.username"));
    String name =
        IdentityService.validateDisplayName(configuration.getProperty("admin.display-name"));
    String password = configuration.getProperty("admin.password");
    RegistrationService.validatePassword(password);
    String hash = new BCryptPasswordEncoder().encode(password);
    try (var context =
        new SpringApplicationBuilder(Database.class).web(WebApplicationType.NONE).run()) {
      var jdbc = context.getBean(JdbcClient.class);
      var transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
      transaction.executeWithoutResult(
          ignored -> create(jdbc, code, community, username, name, hash));
    }
    System.out.printf("已创建社区 %s，首位管理员账号为 %s。%n", code, username);
  }

  private static void create(
      JdbcClient jdbc, String code, String community, String username, String name, String hash) {
    long communityId =
        jdbc.sql(
                """
        INSERT INTO community (code, name) VALUES (:code, :name)
        ON CONFLICT (code) DO NOTHING RETURNING id
        """)
            .param("code", code)
            .param("name", community)
            .query(Long.class)
            .optional()
            .orElseThrow(() -> new IllegalStateException("该社区编码已存在，请通过管理员邀请增加管理员。"));
    long accountId =
        jdbc.sql(
                """
        INSERT INTO portal_account (username, display_name, password_hash, account_status)
        VALUES (:username, :name, :hash, 'ENABLED')
        ON CONFLICT (username) DO NOTHING RETURNING id
        """)
            .param("username", username)
            .param("name", name)
            .param("hash", hash)
            .query(Long.class)
            .optional()
            .orElseThrow(() -> new IllegalStateException("该账号已使用，未创建社区。"));
    jdbc.sql(
            """
        INSERT INTO community_role (community_id, account_id, role) VALUES (:community, :account, 'ADMIN')
        """)
        .param("community", communityId)
        .param("account", accountId)
        .update();
  }

  @ImportAutoConfiguration({
    DataSourceAutoConfiguration.class,
    JdbcTemplateAutoConfiguration.class,
    JdbcClientAutoConfiguration.class,
    DataSourceTransactionManagerAutoConfiguration.class,
    FlywayAutoConfiguration.class
  })
  static class Database {}
}
