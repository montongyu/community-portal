package com.community.portal.web;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Order(60)
@ConditionalOnProperty(name = "app.demo.enabled", havingValue = "true")
class DemoSquareData implements ApplicationRunner {
  private final JdbcClient jdbc;

  DemoSquareData(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  @Transactional
  public void run(ApplicationArguments args) {
    var inserted =
        jdbc.sql(
                """
        INSERT INTO square_post (community_id, author_id, demo_key)
        SELECT c.id, a.id, 'book-swap'
        FROM community c JOIN community_role r ON r.community_id = c.id
        JOIN portal_account a ON a.id = r.account_id
        WHERE c.code = 'qinghe' AND a.username = 'resident' AND r.role = 'RESIDENT'
        ON CONFLICT (community_id, demo_key) DO NOTHING RETURNING id
        """)
            .query(Long.class)
            .optional();
    if (inserted.isEmpty()) return;
    long id = inserted.get();
    jdbc.sql(
            """
        INSERT INTO square_post_version (post_id, version, title, body, category, tags, status)
        VALUES (:id, 1, '周六旧书交换，欢迎带一本喜欢的书来', :body, '社区活动', '旧书交换、周末', 'APPROVED')
        """)
        .param("id", id)
        .param(
            "body",
            """
            本周六下午，演示社区的活动室将摆一张旧书交换桌。带一本适合分享的书，在推荐卡上写下你喜欢它的理由。

            儿童读物和成人读物分桌摆放。没有书可交换，也欢迎来读一读、聊一聊。这样的摆放方式是否方便大家？
            """
                .strip())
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
