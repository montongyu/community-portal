package com.community.portal.pet;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Order(40)
@ConditionalOnProperty(name = "app.demo.enabled", havingValue = "true")
class DemoPetDossier implements ApplicationRunner {
  private final JdbcClient jdbc;
  private final PasswordEncoder encoder;

  DemoPetDossier(JdbcClient jdbc, PasswordEncoder encoder) {
    this.jdbc = jdbc;
    this.encoder = encoder;
  }

  @Override
  @Transactional
  public void run(ApplicationArguments args) {
    if (jdbc.sql("INSERT INTO demo_seed VALUES ('pet-v1') ON CONFLICT DO NOTHING").update() == 0) {
      return;
    }
    jdbc.sql(
            """
        WITH created AS (
          INSERT INTO portal_account (username, display_name, password_hash)
          VALUES ('carer_backup', '后备照护演示员', :hash) ON CONFLICT (username) DO NOTHING RETURNING id
        )
        INSERT INTO community_role (account_id, community_id, role)
        SELECT created.id, c.id, 'CARER' FROM created CROSS JOIN community c WHERE c.code = 'qinghe'
        """)
        .param("hash", encoder.encode("DemoPortal!2026"))
        .update();
    jdbc.sql(
            """
        INSERT INTO pet_resident_verification (account_id, community_id, verified_by, evidence)
        SELECT a.id, c.id, m.id, '课程演示住户名册 QH-DEMO-01，青禾样例住户登记'
        FROM portal_account a, portal_account m, community c
        WHERE a.username = 'resident' AND m.username = 'admin' AND c.code = 'qinghe'
        ON CONFLICT DO NOTHING
        """)
        .update();
    jdbc.sql(
            """
        INSERT INTO pet_qualification (account_id, community_id, experience, pet_type, status)
        SELECT a.id, c.id, '课程演示资料：有养猫经验，可按说明添粮、换水和清洁。', 'CAT', 'PENDING'
        FROM portal_account a JOIN community_role r ON r.account_id = a.id JOIN community c ON c.id = r.community_id
        WHERE a.username IN ('carer','carer_backup') AND r.role = 'CARER' AND c.code = 'qinghe'
        ON CONFLICT DO NOTHING
        """)
        .update();
  }
}
