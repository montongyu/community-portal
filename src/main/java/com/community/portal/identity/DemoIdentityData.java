package com.community.portal.identity;

import javax.sql.DataSource;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Order(10)
@ConditionalOnProperty(name = "app.demo.enabled", havingValue = "true")
public class DemoIdentityData implements ApplicationRunner {
  private final JdbcClient jdbc;
  private final DataSource dataSource;
  private final PasswordEncoder encoder;

  public DemoIdentityData(JdbcClient jdbc, DataSource dataSource, PasswordEncoder encoder) {
    this.jdbc = jdbc;
    this.dataSource = dataSource;
    this.encoder = encoder;
  }

  @Override
  @Transactional
  public void run(ApplicationArguments args) {
    int seeded =
        jdbc.sql("INSERT INTO demo_seed VALUES ('identity-v1') ON CONFLICT DO NOTHING").update();
    if (seeded == 0) {
      return;
    }
    jdbc.sql(
            """
        INSERT INTO portal_account (username, display_name, password_hash)
        SELECT username, display_name, :password_hash
        FROM (VALUES
          ('resident', '居民甲'), ('family', '授权家属'), ('viewer', '仅查看家属'),
          ('outsider', '外社区居民'), ('admin', '社区管理员'), ('worker', '维修员周师傅'),
          ('unassigned', '维修员林师傅'), ('multi', '多角色演示员'),
          ('restaurant', '餐厅演示员'), ('courier', '配送演示员'), ('carer', '照护演示员')
        ) AS seed(username, display_name)
        ON CONFLICT (username) DO NOTHING
        """)
        .param("password_hash", encoder.encode("DemoPortal!2026"))
        .update();
    ResourceDatabasePopulator data =
        new ResourceDatabasePopulator(new ClassPathResource("demo/identity.sql"));
    data.setSqlScriptEncoding("UTF-8");
    data.execute(dataSource);
  }
}
