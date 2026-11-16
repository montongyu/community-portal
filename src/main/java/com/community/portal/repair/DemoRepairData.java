package com.community.portal.repair;

import javax.sql.DataSource;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Order(20)
@ConditionalOnProperty(name = "app.demo.enabled", havingValue = "true")
public class DemoRepairData implements ApplicationRunner {
  private final JdbcClient jdbc;
  private final DataSource dataSource;

  public DemoRepairData(JdbcClient jdbc, DataSource dataSource) {
    this.jdbc = jdbc;
    this.dataSource = dataSource;
  }

  @Override
  @Transactional
  public void run(ApplicationArguments args) {
    seed("repair-v1", "demo/repair.sql");
    seed("convenience-v1", "demo/convenience.sql");
  }

  private void seed(String marker, String resource) {
    if (jdbc.sql("INSERT INTO demo_seed VALUES (:code) ON CONFLICT DO NOTHING")
            .param("code", marker)
            .update()
        == 1) {
      ResourceDatabasePopulator data =
          new ResourceDatabasePopulator(new ClassPathResource(resource));
      data.setSqlScriptEncoding("UTF-8");
      data.execute(dataSource);
    }
  }
}
