package com.community.portal.mutual;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Types;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * 邻里互助月度礼品：按自然月统计居民帮助邻居获得的互助时长，排名靠前者到社区管理处领取小礼品。
 * 统计与发放在管理员端完成，领取记录用于核对是否已线下发放。
 */
@Service
public class MutualGifts {
  private static final Logger LOG = LoggerFactory.getLogger(MutualGifts.class);
  public static final int DEFAULT_TOP_N = 5;
  public static final String DEFAULT_PRIZE = "社区生活小礼品";

  /** 排行榜单行。 */
  public record RankRow(int rank, long accountId, String name, BigDecimal hours) {}

  /** 已发布的一期名单。 */
  public record Period(long id, String period, int topN, String prize, OffsetDateTime createdAt) {}

  /** 获奖记录。 */
  public record Award(
      long id,
      long accountId,
      String accountName,
      int rankNo,
      BigDecimal hours,
      OffsetDateTime notifiedAt,
      OffsetDateTime claimedAt) {}

  /** 管理端统一排行榜单行：前 N 名锁定并带有领取状态，其余行仅作排名展示。 */
  public record BoardRow(
      int rank,
      long accountId,
      String name,
      BigDecimal hours,
      Long awardId,
      OffsetDateTime notifiedAt,
      OffsetDateTime claimedAt) {}

  /** 居民端视图：本月时长与排名、规则、历史获奖。 */
  public record ResidentView(
      String period,
      BigDecimal monthHours,
      int monthRank,
      int rankedCount,
      int topN,
      String prize,
      List<Award> awards) {}

  /** 管理端视图：选择月份后的统一排行与领取状态。 */
  public record AdminView(
      String period,
      int topN,
      String prize,
      List<RankRow> ranking,
      Period published,
      List<Award> awards,
      List<BoardRow> rows,
      boolean locked) {}

  private static final String AWARD_SELECT =
      """
      SELECT w.id, w.account_id, a.display_name, w.rank_no, w.hours, w.notified_at, w.claimed_at
      FROM mutual_gift_award w JOIN portal_account a ON a.id = w.account_id
      WHERE w.period_id = :period
      ORDER BY w.rank_no
      """;

  private final JdbcClient jdbc;
  private final ZoneId portalZone;
  private final TransactionTemplate transactions;

  MutualGifts(JdbcClient jdbc, ZoneId portalZone, TransactionTemplate transactions) {
    this.jdbc = jdbc;
    this.portalZone = portalZone;
    this.transactions = transactions;
  }

  public String currentPeriod() {
    return YearMonth.now(portalZone).toString();
  }

  @Transactional(readOnly = true)
  public ResidentView resident(Actor actor) {
    actor.requireRole(Role.RESIDENT);
    String period = currentPeriod();
    List<RankRow> ranking = ranking(actor.communityId(), period);
    BigDecimal mine = BigDecimal.ZERO;
    int rank = 0;
    for (RankRow row : ranking) {
      if (row.accountId() == actor.accountId()) {
        mine = row.hours();
        rank = row.rank();
        break;
      }
    }
    Period published = findPeriod(actor.communityId(), period);
    int topN = published == null ? DEFAULT_TOP_N : published.topN();
    String prize = published == null ? DEFAULT_PRIZE : published.prize();
    return new ResidentView(
        period, mine, rank, ranking.size(), topN, prize, awardsOfAccount(actor.communityId(), actor.accountId()));
  }

  @Transactional(readOnly = true)
  public AdminView admin(Actor actor, String requestedPeriod) {
    actor.requireRole(Role.ADMIN);
    String period = normalizePeriod(requestedPeriod);
    Period published = findPeriod(actor.communityId(), period);
    int topN = published == null ? DEFAULT_TOP_N : published.topN();
    String prize = published == null ? DEFAULT_PRIZE : published.prize();
    List<RankRow> ranking = ranking(actor.communityId(), period);
    List<Award> awards = published == null ? List.of() : awards(published.id());
    List<BoardRow> rows = buildBoardRows(ranking, published, awards);
    return new AdminView(
        period, topN, prize, ranking, published, awards, rows, published != null);
  }

  /**
   * 固定指定月份排行并向前若干名居民发送站内提醒。已生成过的期次直接返回，不重复发提醒。
   *
   * @return 实际写入的获奖人数
   */
  @Transactional
  public int issue(String requestedPeriod, int topN, String prize, Actor actor) {
    actor.requireRole(Role.ADMIN);
    String period = normalizePeriod(requestedPeriod);
    if (topN < 1 || topN > 20) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "获奖人数需在 1 至 20 之间。");
    }
    String cleanPrize = prize == null || prize.isBlank() ? DEFAULT_PRIZE : prize.strip();
    if (cleanPrize.length() > 120) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写礼品名称，且不超过 120 字。");
    }
    return finalizePeriod(actor.communityId(), period, topN, cleanPrize, actor.accountId());
  }

  /** 每月 1 日进入新月后，系统自动固定上月前五名排行并发送礼品领取提醒（幂等，不重复发送）。 */
  @Scheduled(cron = "${app.mutual-gifts.cron:0 */10 * * * *}", zone = "${app.zone}")
  public void settleFinishedMonth() {
    String previousPeriod = YearMonth.now(portalZone).minusMonths(1).toString();
    List<Long> communities =
        jdbc.sql("SELECT id FROM community ORDER BY id").query(Long.class).list();
    for (long communityId : communities) {
      try {
        transactions.executeWithoutResult(
            status ->
                finalizePeriod(communityId, previousPeriod, DEFAULT_TOP_N, DEFAULT_PRIZE, null));
      } catch (RuntimeException error) {
        LOG.warn(
            "Mutual gift auto settlement failed for community {} period {}",
            communityId,
            previousPeriod,
            error);
      }
    }
  }

  private int finalizePeriod(
      long communityId, String period, int topN, String prize, Long createdByAccountId) {
    if (findPeriod(communityId, period) != null) {
      return 0;
    }
    List<RankRow> ranking = ranking(communityId, period);
    if (ranking.isEmpty()) {
      if (createdByAccountId != null) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "该月份没有已确认的互助记录。");
      }
      return 0;
    }
    Long periodId =
        jdbc.sql(
                """
                INSERT INTO mutual_gift_period (community_id, period, top_n, prize, created_by)
                VALUES (:community, :period, :topN, :prize, :admin)
                ON CONFLICT (community_id, period) DO NOTHING
                RETURNING id
                """)
            .param("community", communityId)
            .param("period", period)
            .param("topN", topN)
            .param("prize", prize)
            .param("admin", createdByAccountId, Types.BIGINT)
            .query(Long.class)
            .optional()
            .orElse(null);
    if (periodId == null) {
      return 0;
    }
    int awarded = 0;
    for (RankRow row : ranking) {
      if (row.rank() > topN) {
        break;
      }
      jdbc.sql(
              """
              INSERT INTO mutual_gift_award (period_id, account_id, rank_no, hours)
              VALUES (:period, :account, :rank, :hours)
              """)
          .param("period", periodId)
          .param("account", row.accountId())
          .param("rank", row.rank())
          .param("hours", row.hours())
          .update();
      jdbc.sql("SELECT portal_notify(:community, :key, :title, :url, 'RESIDENT', :account)")
          .param("community", communityId)
          .param("key", "mutual:gift:" + period + ":" + row.accountId())
          .param(
              "title",
              period + " 互助排名第 " + row.rank() + " 名：恭喜您获得本月互助小礼品，请到社区管理处领取")
          .param("url", "/resident/mutual?tab=gifts")
          .param("account", row.accountId())
          .query((rs, rowNum) -> 1)
          .list();
      awarded += 1;
    }
    return awarded;
  }

  private List<BoardRow> buildBoardRows(
      List<RankRow> ranking, Period published, List<Award> awards) {
    if (published == null) {
      return ranking.stream()
          .map(r -> new BoardRow(r.rank(), r.accountId(), r.name(), r.hours(), null, null, null))
          .toList();
    }
    List<BoardRow> rows = new ArrayList<>(ranking.size() + awards.size());
    Set<Long> seenAccounts = new HashSet<>();
    for (Award award : awards) {
      seenAccounts.add(award.accountId());
      rows.add(
          new BoardRow(
              award.rankNo(),
              award.accountId(),
              award.accountName(),
              award.hours(),
              award.id(),
              award.notifiedAt(),
              award.claimedAt()));
    }
    int nextRank = awards.size() + 1;
    for (RankRow row : ranking) {
      if (seenAccounts.contains(row.accountId())) {
        continue;
      }
      rows.add(
          new BoardRow(nextRank++, row.accountId(), row.name(), row.hours(), null, null, null));
    }
    return rows;
  }

  /** 管理员线下发放礼品时切换领取状态：未领取置为已领取，已领取可撤回为未领取。 */
  @Transactional
  public void toggleClaimed(long awardId, Actor actor) {
    actor.requireRole(Role.ADMIN);
    int updated =
        jdbc.sql(
                """
                UPDATE mutual_gift_award w
                SET claimed_at = CASE WHEN w.claimed_at IS NULL THEN clock_timestamp() ELSE NULL END
                FROM mutual_gift_period p
                WHERE w.id = :id AND w.period_id = p.id AND p.community_id = :community
                """)
            .param("id", awardId)
            .param("community", actor.communityId())
            .update();
    if (updated == 0) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "该条获奖记录不存在。");
    }
  }

  private List<RankRow> ranking(long communityId, String period) {
    OffsetDateTime from = startOf(period);
    OffsetDateTime to = from.plusMonths(1);
    List<RankRow> rows =
        jdbc.sql(
                """
                SELECT l.account_id, a.display_name, sum(l.hours) AS hours
                FROM mutual_ledger l JOIN portal_account a ON a.id = l.account_id
                WHERE l.community_id = :community AND l.kind = 'EARN'
                  AND l.created_at >= :from AND l.created_at < :to
                GROUP BY l.account_id, a.display_name
                HAVING sum(l.hours) > 0
                ORDER BY hours DESC, l.account_id
                """)
            .param("community", communityId)
            .param("from", from)
            .param("to", to)
            .query(
                (rs, rowNum) ->
                    new RankRow(
                        0, rs.getLong("account_id"), rs.getString("display_name"), rs.getBigDecimal("hours")))
            .list();
    List<RankRow> ranked = new java.util.ArrayList<>(rows.size());
    for (int i = 0; i < rows.size(); i += 1) {
      RankRow row = rows.get(i);
      ranked.add(new RankRow(i + 1, row.accountId(), row.name(), row.hours()));
    }
    return ranked;
  }

  private Period findPeriod(long communityId, String period) {
    return jdbc.sql(
            """
            SELECT id, period, top_n, prize, created_at FROM mutual_gift_period
            WHERE community_id = :community AND period = :period
            """)
        .param("community", communityId)
        .param("period", period)
        .query(
            (rs, rowNum) ->
                new Period(
                    rs.getLong("id"),
                    rs.getString("period"),
                    rs.getInt("top_n"),
                    rs.getString("prize"),
                    rs.getObject("created_at", OffsetDateTime.class)))
        .optional()
        .orElse(null);
  }

  private List<Award> awards(long periodId) {
    return jdbc.sql(AWARD_SELECT)
        .param("period", periodId)
        .query(
            (rs, rowNum) ->
                new Award(
                    rs.getLong("id"),
                    rs.getLong("account_id"),
                    rs.getString("display_name"),
                    rs.getInt("rank_no"),
                    rs.getBigDecimal("hours"),
                    rs.getObject("notified_at", OffsetDateTime.class),
                    rs.getObject("claimed_at", OffsetDateTime.class)))
        .list();
  }

  private List<Award> awardsOfAccount(long communityId, long accountId) {
    return jdbc.sql(
            """
            SELECT w.id, w.account_id, a.display_name, w.rank_no, w.hours, w.notified_at, w.claimed_at
            FROM mutual_gift_award w
            JOIN portal_account a ON a.id = w.account_id
            JOIN mutual_gift_period p ON p.id = w.period_id
            WHERE w.account_id = :account AND p.community_id = :community
            ORDER BY p.period DESC, w.rank_no
            LIMIT 12
            """)
        .param("account", accountId)
        .param("community", communityId)
        .query(
            (rs, rowNum) ->
                new Award(
                    rs.getLong("id"),
                    rs.getLong("account_id"),
                    rs.getString("display_name"),
                    rs.getInt("rank_no"),
                    rs.getBigDecimal("hours"),
                    rs.getObject("notified_at", OffsetDateTime.class),
                    rs.getObject("claimed_at", OffsetDateTime.class)))
        .list();
  }

  private OffsetDateTime startOf(String period) {
    return YearMonth.parse(period).atDay(1).atStartOfDay(portalZone).toOffsetDateTime();
  }

  private String normalizePeriod(String requested) {
    if (requested == null || requested.isBlank()) {
      return currentPeriod();
    }
    String value = requested.strip();
    try {
      YearMonth parsed = YearMonth.parse(value);
      return parsed.toString();
    } catch (DateTimeParseException ex) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "月份格式应为 yyyy-MM。");
    }
  }

  /** 保留两位小数的时长展示，供模板外的调用方复用。 */
  public static BigDecimal round(BigDecimal hours) {
    return hours == null ? BigDecimal.ZERO : hours.setScale(1, RoundingMode.HALF_UP);
  }

  /** 当前自然月第一天，供页面显示统计区间。 */
  public LocalDate monthStart(String period) {
    return YearMonth.parse(period).atDay(1);
  }
}
