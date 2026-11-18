package com.community.portal.web;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Order(60)
@ConditionalOnProperty(name = "app.demo.enabled", havingValue = "true")
class DemoSquareData implements ApplicationRunner {
  private record Sample(
      String key,
      String username,
      String author,
      LocalDate date,
      String title,
      String body,
      String category,
      String tags) {}

  private static final Sample BOOK_SWAP =
      new Sample(
          "book-swap",
          "resident",
          null,
          null,
          "周六旧书交换，欢迎带一本喜欢的书来",
          """
      本周六下午，演示社区的活动室将摆一张旧书交换桌。带一本适合分享的书，在推荐卡上写下你喜欢它的理由。

      儿童读物和成人读物分桌摆放。没有书可交换，也欢迎来读一读、聊一聊。这样的摆放方式是否方便大家？
      """
              .strip(),
          "社区活动",
          "旧书交换、周末");

  private static final List<Sample> FORMER_PREVIEWS =
      List.of(
          new Sample(
              "garden-walk",
              "_square_zhou",
              "周小宁",
              LocalDate.of(2026, 11, 17),
              "小花园步道观察，哪段适合亲子散步？",
              "最近想和孩子一起认识几种树。打算从小花园的入口走一圈，看看哪段好走、哪段有适合停下来的长椅。欢迎分享你喜欢的路段。",
              "邻里交流",
              "亲子、散步"),
          new Sample(
              "repair-tools",
              "_square_gu",
              "顾清",
              LocalDate.of(2026, 11, 15),
              "共享工具角可以准备哪些常用工具？",
              "我们想先列一份共享工具角的基础清单。工具只在活动室现场使用，离开前按标识放回。你希望清单里先放哪些工具？",
              "邻里互助",
              "互助、工具"),
          new Sample(
              "autumn-table",
              "_square_chen",
              "陈一",
              LocalDate.of(2026, 11, 13),
              "想在公共活动室办一次植物换盆交流",
              "计划准备简单的换盆台，分享家里常见绿植的照料经验。希望参加的邻居可带一个空花盆和想交流的问题。",
              "社区活动",
              "周末、绿植"));

  private final JdbcClient jdbc;
  private final PasswordEncoder encoder;
  private final ZoneId zone;

  DemoSquareData(JdbcClient jdbc, PasswordEncoder encoder, ZoneId zone) {
    this.jdbc = jdbc;
    this.encoder = encoder;
    this.zone = zone;
  }

  @Override
  @Transactional
  public void run(ApplicationArguments args) {
    seed(BOOK_SWAP);
    if (jdbc.sql("INSERT INTO demo_seed VALUES ('square-samples-v2') ON CONFLICT DO NOTHING")
            .update()
        == 0) return;
    String unavailablePassword = encoder.encode(UUID.randomUUID().toString());
    for (Sample sample : FORMER_PREVIEWS) {
      jdbc.sql(
              """
          INSERT INTO portal_account (username, display_name, password_hash, account_status)
          VALUES (:username, :author, :hash, 'REVIEW_REQUIRED') ON CONFLICT (username) DO NOTHING
          """)
          .param("username", sample.username())
          .param("author", sample.author())
          .param("hash", unavailablePassword)
          .update();
      jdbc.sql(
              """
          INSERT INTO community_role (account_id, community_id, role)
          SELECT a.id, c.id, 'RESIDENT' FROM portal_account a CROSS JOIN community c
          WHERE a.username = :username AND a.account_status = 'REVIEW_REQUIRED' AND c.code = 'qinghe'
          ON CONFLICT (account_id) DO NOTHING
          """)
          .param("username", sample.username())
          .update();
      seed(sample);
    }
  }

  private void seed(Sample sample) {
    var timestamp =
        sample.date() == null
            ? OffsetDateTime.now(zone)
            : sample.date().atStartOfDay(zone).toOffsetDateTime();
    var inserted =
        jdbc.sql(
                """
        INSERT INTO square_post (community_id, author_id, demo_key, created_at)
        SELECT c.id, a.id, :key, :timestamp
        FROM community c JOIN community_role r ON r.community_id = c.id
        JOIN portal_account a ON a.id = r.account_id
        WHERE c.code = 'qinghe' AND a.username = :username AND r.role = 'RESIDENT'
        ON CONFLICT (community_id, demo_key) DO NOTHING RETURNING id
        """)
            .param("key", sample.key())
            .param("username", sample.username())
            .param("timestamp", timestamp)
            .query(Long.class)
            .optional();
    if (inserted.isEmpty()) return;
    long id = inserted.get();
    jdbc.sql(
            """
        INSERT INTO square_post_version (post_id, version, title, body, category, tags, status, submitted_at)
        VALUES (:id, 1, :title, :body, :category, :tags, 'APPROVED', :timestamp)
        """)
        .param("id", id)
        .param("title", sample.title())
        .param("body", sample.body())
        .param("category", sample.category())
        .param("tags", sample.tags())
        .param("timestamp", timestamp)
        .update();
    jdbc.sql(
            """
        INSERT INTO square_post_review (post_id, version, reviewer_id, decision, reason)
        SELECT :id, 1, a.id, 'APPROVED', '课程演示初始化'
        FROM portal_account a JOIN community_role r ON r.account_id = a.id
        JOIN square_post p ON p.community_id = r.community_id
        WHERE p.id = :id AND a.username = 'admin' AND r.role = 'ADMIN'
        """)
        .param("id", id)
        .update();
    jdbc.sql("UPDATE square_post SET published_version = 1 WHERE id = :id")
        .param("id", id)
        .update();
  }
}
