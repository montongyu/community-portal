package com.community.portal.meal;

import com.community.portal.web.ImageStorage;
import java.io.IOException;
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
@Order(30)
@ConditionalOnProperty(name = "app.demo.enabled", havingValue = "true")
public class DemoMealData implements ApplicationRunner {
  private final JdbcClient jdbc;
  private final DataSource dataSource;
  private final PasswordEncoder encoder;
  private final MealCatalog catalog;
  private final ImageStorage storage;

  public DemoMealData(
      JdbcClient jdbc,
      DataSource dataSource,
      PasswordEncoder encoder,
      MealCatalog catalog,
      ImageStorage storage) {
    this.jdbc = jdbc;
    this.dataSource = dataSource;
    this.encoder = encoder;
    this.catalog = catalog;
    this.storage = storage;
  }

  @Override
  @Transactional(rollbackFor = IOException.class)
  public void run(ApplicationArguments args) throws IOException {
    if (jdbc.sql("INSERT INTO demo_seed VALUES ('meal-v1') ON CONFLICT DO NOTHING").update() == 0) {
      return;
    }
    jdbc.sql(
            """
        INSERT INTO portal_account (username, display_name, password_hash)
        VALUES ('courier_backup', '后备配送员', :hash) ON CONFLICT (username) DO NOTHING
        """)
        .param("hash", encoder.encode("DemoPortal!2026"))
        .update();
    var seed = new ResourceDatabasePopulator(new ClassPathResource("demo/meal.sql"));
    seed.setSqlScriptEncoding("UTF-8");
    seed.execute(dataSource);
    illustrations("南瓜鸡丝软饭", "pumpkin.png");
    illustrations("胡萝卜牛肉饭", "carrot.png");
  }

  private void illustrations(String dish, String photoFile) throws IOException {
    long id =
        jdbc.sql(
                """
        SELECT d.id FROM meal_dish d JOIN meal_restaurant r ON r.id = d.restaurant_id
        JOIN community c ON c.id = r.community_id
        WHERE d.name = :dish AND r.name = '青禾社区食堂（演示）' AND c.code = 'qinghe'
        """)
            .param("dish", dish)
            .query(Long.class)
            .single();
    addAsset(id, MealCatalog.AssetPurpose.PHOTO, photoFile);
    addAsset(id, MealCatalog.AssetPurpose.PROOF, "sample-proof.png");
  }

  private void addAsset(long dish, MealCatalog.AssetPurpose purpose, String file)
      throws IOException {
    try (var input = new ClassPathResource("demo/meal/" + file).getInputStream()) {
      catalog.storeAsset(dish, purpose, storage.save(input.readAllBytes()));
    }
  }
}
