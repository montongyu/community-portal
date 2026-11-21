package com.community.portal.repair;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.FormText;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class RepairFees {
  public enum Kind {
    WATER("送水总价"),
    CHECK("上门检查费"),
    ONSITE("现场疏通报价"),
    PUBLIC("公共项目报价"),
    EXTRA("追加费用");
    public final String label;

    Kind(String label) {
      this.label = label;
    }
  }

  public enum Decision {
    APPROVED("已确认"),
    REJECTED("已拒绝");
    public final String label;

    Decision(String label) {
      this.label = label;
    }
  }

  public record Quote(
      long id,
      int roundNo,
      Kind kind,
      BigDecimal amount,
      String note,
      String proposer,
      OffsetDateTime proposedAt,
      Decision decision,
      String reviewer,
      OffsetDateTime decidedAt) {}

  private final JdbcClient jdbc;
  private final BigDecimal fallbackCheckFee;

  RepairFees(JdbcClient jdbc, @Value("${app.repair.check-fee:}") String checkFee) {
    this.jdbc = jdbc;
    this.fallbackCheckFee =
        checkFee.isBlank() ? null : validAmount(new BigDecimal(checkFee.strip()));
  }

  BigDecimal checkFee(long community) {
    return jdbc.sql("SELECT check_fee FROM repair_service_settings WHERE community_id = :community")
        .param("community", community)
        .query(BigDecimal.class)
        .optional()
        .orElse(fallbackCheckFee);
  }

  void saveCheckFee(BigDecimal amount, Actor actor) {
    actor.requireRole(Role.ADMIN);
    BigDecimal price = validAmount(amount);
    lockCommunity(actor.communityId(), " FOR NO KEY UPDATE");
    jdbc.sql(
            """
        INSERT INTO repair_service_settings (community_id, check_fee, updated_by)
        VALUES (:community, :amount, :actor)
        ON CONFLICT (community_id) DO UPDATE SET check_fee = EXCLUDED.check_fee,
          updated_by = EXCLUDED.updated_by, updated_at = CURRENT_TIMESTAMP
        """)
        .param("community", actor.communityId())
        .param("amount", price)
        .param("actor", actor.accountId())
        .update();
  }

  BigDecimal verifyCheckFee(long community, BigDecimal reviewed) {
    lockCommunity(community, " FOR SHARE");
    BigDecimal current = checkFee(community);
    if (current == null || reviewed == null || current.compareTo(reviewed) != 0) {
      throw new CheckFeeChanged(current);
    }
    return current;
  }

  private void lockCommunity(long community, String lock) {
    jdbc.sql("SELECT id FROM community WHERE id = :community" + lock)
        .param("community", community)
        .query(Long.class)
        .single();
  }

  static class CheckFeeChanged extends RuntimeException {
    final BigDecimal current;

    CheckFeeChanged(BigDecimal current) {
      this.current = current;
    }
  }

  List<Quote> history(long order) {
    return jdbc.sql(
            """
        SELECT q.id, q.round_no, q.kind, q.amount, q.note, proposer.display_name AS proposer,
          q.proposed_at, q.decision, reviewer.display_name AS reviewer, q.decided_at
        FROM repair_quote q
        LEFT JOIN portal_account proposer ON proposer.id = q.proposed_by
        LEFT JOIN portal_account reviewer ON reviewer.id = q.decided_by
        WHERE q.order_id = :order ORDER BY q.id
        """)
        .param("order", order)
        .query(Quote.class)
        .list();
  }

  void addCheckFee(RepairOrder order, BigDecimal price) {
    insert(order, Kind.CHECK, price, "预约时公示的检查费，确认前不安排现场检查。", null);
  }

  void propose(RepairOrder order, Kind kind, BigDecimal amount, String note, Actor actor) {
    var previous = history(order.getId());
    if (kind != nextQuote(order.getCategory(), previous)) {
      throw conflict("当前阶段无法提交此类报价，请刷新后查看费用进度。");
    }
    BigDecimal originalPrice =
        kind == Kind.CHECK
            ? previous.stream()
                .filter(q -> q.kind() == Kind.CHECK)
                .findFirst()
                .map(Quote::amount)
                .orElseThrow(() -> conflict("该预约缺少原检查费记录，请联系社区核对。"))
            : null;
    BigDecimal price =
        originalPrice != null && amount == null ? originalPrice : validAmount(amount);
    if (originalPrice != null && price.compareTo(originalPrice) != 0) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请使用该订单预约时记录的检查费。");
    }
    insert(order, kind, price, FormText.required(note, "报价说明", 400), actor.accountId());
  }

  void decide(RepairOrder order, long id, Decision decision, Actor actor) {
    if (jdbc.sql(
                """
        UPDATE repair_quote SET decision = :decision, decided_by = :account,
          decided_at = CURRENT_TIMESTAMP
        WHERE order_id = :order AND id = :quote AND round_no = :round AND decision IS NULL
        """)
            .param("order", order.getId())
            .param("quote", id)
            .param("round", order.getRoundNo())
            .param("account", actor.accountId())
            .param("decision", decision.name())
            .update()
        == 0) {
      throw conflict("此报价已经处理或不属于当前工单。");
    }
  }

  static Kind nextQuote(RepairCategory category, List<Quote> quotes) {
    if (pending(quotes)) {
      return null;
    }
    return switch (category) {
      case WATER_DELIVERY -> approved(quotes, Kind.WATER) ? Kind.EXTRA : Kind.WATER;
      case PRIVATE_DRAINAGE ->
          !approved(quotes, Kind.CHECK)
              ? Kind.CHECK
              : approved(quotes, Kind.ONSITE) ? Kind.EXTRA : Kind.ONSITE;
      case LIGHTING, DRAINAGE -> approved(quotes, Kind.PUBLIC) ? Kind.EXTRA : Kind.PUBLIC;
    };
  }

  static boolean ready(RepairCategory category, List<Quote> quotes) {
    if (pending(quotes)) {
      return false;
    }
    return switch (category) {
      case WATER_DELIVERY -> approved(quotes, Kind.WATER);
      case PRIVATE_DRAINAGE -> approved(quotes, Kind.CHECK) && approved(quotes, Kind.ONSITE);
      case LIGHTING, DRAINAGE -> quotes.isEmpty() || approved(quotes, Kind.PUBLIC);
    };
  }

  private static boolean pending(List<Quote> quotes) {
    return quotes.stream().anyMatch(q -> q.decision() == null);
  }

  private static boolean approved(List<Quote> quotes, Kind kind) {
    return quotes.stream().anyMatch(q -> q.kind() == kind && q.decision() == Decision.APPROVED);
  }

  private void insert(RepairOrder order, Kind kind, BigDecimal amount, String note, Long proposer) {
    jdbc.sql(
            """
        INSERT INTO repair_quote (order_id, round_no, kind, amount, note, proposed_by)
        VALUES (:order, :round, :kind, :amount, :note, :actor)
        """)
        .param("order", order.getId())
        .param("round", order.getRoundNo())
        .param("kind", kind.name())
        .param("amount", amount)
        .param("note", note)
        .param("actor", proposer, Types.BIGINT)
        .update();
  }

  private static BigDecimal validAmount(BigDecimal amount) {
    if (amount == null
        || amount.signum() < 0
        || amount.compareTo(new BigDecimal("99999999.99")) > 0
        || amount.stripTrailingZeros().scale() > 2) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请输入非负金额，最多两位小数。");
    }
    return amount.setScale(2, RoundingMode.UNNECESSARY);
  }

  private static ResponseStatusException conflict(String reason) {
    return new ResponseStatusException(HttpStatus.CONFLICT, reason);
  }
}
