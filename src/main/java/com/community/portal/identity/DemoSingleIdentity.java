package com.community.portal.identity;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Order(35)
@ConditionalOnProperty(name = "app.demo.enabled", havingValue = "true")
class DemoSingleIdentity implements ApplicationRunner {
  private final JdbcClient jdbc;
  private final PasswordEncoder encoder;

  DemoSingleIdentity(JdbcClient jdbc, PasswordEncoder encoder) {
    this.jdbc = jdbc;
    this.encoder = encoder;
  }

  @Override
  @Transactional
  public void run(ApplicationArguments args) {
    if (jdbc.sql("INSERT INTO demo_seed VALUES ('single-identity-v1') ON CONFLICT DO NOTHING")
            .update()
        == 0) {
      return;
    }
    jdbc.sql(
            """
        WITH created AS (
          INSERT INTO portal_account (username, display_name, password_hash)
          VALUES ('multi_partner', '独立合作人员演示员', :hash)
          ON CONFLICT (username) DO NOTHING RETURNING id
        )
        INSERT INTO community_role (account_id, community_id, role)
        SELECT created.id, c.id, 'PARTNER' FROM created CROSS JOIN community c WHERE c.code = 'qinghe'
        """)
        .param("hash", encoder.encode("PartnerPortal!2026"))
        .update();
  }
}
