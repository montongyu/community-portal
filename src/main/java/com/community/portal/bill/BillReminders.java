package com.community.portal.bill;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class BillReminders {
  private static final Logger LOG = LoggerFactory.getLogger(BillReminders.class);
  private static final String ELIGIBLE_STATUS = "(p.id IS NULL OR p.decision = 'RETURNED')";

  private final JdbcClient jdbc;
  private final TransactionTemplate transactions;
  private final ZoneId zone;
  private final Set<Integer> offsets;

  BillReminders(
      JdbcClient jdbc,
      TransactionTemplate transactions,
      ZoneId zone,
      @Value("${app.bill-reminders.offsets}") List<Integer> offsets) {
    this.jdbc = jdbc;
    this.transactions = transactions;
    this.zone = zone;
    this.offsets = new TreeSet<>(offsets);
    if (this.offsets.isEmpty() || this.offsets.stream().anyMatch(n -> n < -366 || n > 366)) {
      throw new IllegalArgumentException("Reminder offsets must be between -366 and 366 days");
    }
  }

  @Scheduled(cron = "${app.bill-reminders.cron}", zone = "${app.zone}")
  public void scan() {
    LocalDate day = LocalDate.now(zone);
    var nodes = nodeDates(day);
    var candidates =
        jdbc.sql(
                "SELECT b.id "
                    + BillQueries.JOIN_CURRENT_VERSION
                    + " WHERE v.due_date IN (:dates) AND "
                    + ELIGIBLE_STATUS
                    + " ORDER BY b.id")
            .param("dates", nodes.keySet())
            .query(Long.class)
            .list();
    for (long id : candidates) {
      try {
        deliver(id, day, nodes, false);
      } catch (RuntimeException error) {
        LOG.warn("Bill reminder scan could not complete bill {}", id, error);
      }
    }
  }

  int demo(long id, LocalDate day) {
    return deliver(id, day, nodeDates(day), true);
  }

  String nodes() {
    return offsets.stream().map(String::valueOf).collect(Collectors.joining("、"));
  }

  private Map<LocalDate, Integer> nodeDates(LocalDate day) {
    return offsets.stream().collect(Collectors.toMap(offset -> day.minusDays(offset), n -> n));
  }

  private record Due(int versionNo, LocalDate dueDate) {}

  private int deliver(long bill, LocalDate day, Map<LocalDate, Integer> nodes, boolean sampleOnly) {
    return transactions.execute(
        transaction -> {
          // Bill writes take the same bill-row lock. The separate query below reads after the wait.
          if (jdbc.sql(
                  """
                  SELECT b.id FROM utility_bill b JOIN utility_account u ON u.id = b.utility_account_id
                  WHERE b.id = :id FOR UPDATE OF b FOR SHARE OF u
                  """)
              .param("id", bill)
              .query(Long.class)
              .optional()
              .isEmpty()) {
            return 0;
          }
          var current =
              jdbc.sql(
                      "SELECT v.version_no, v.due_date "
                          + BillQueries.JOIN_CURRENT_VERSION
                          + " WHERE b.id = :id AND v.due_date IN (:dates) AND "
                          + ELIGIBLE_STATUS
                          + " AND (NOT :sampleOnly OR v.sample)")
                  .param("id", bill)
                  .param("dates", nodes.keySet())
                  .param("sampleOnly", sampleOnly)
                  .query(Due.class)
                  .optional();
          if (current.isEmpty()) {
            return 0;
          }
          var due = current.get();
          // Scope is evaluated after the utility lock, which serializes delivery with receipt
          // revocation.
          return jdbc.sql(
                  """
                  INSERT INTO portal_message (recipient_id, kind, bill_id, bill_version,
                                              reminder_offset, scheduled_for)
                  SELECT a.id, 'BILL_DUE', b.id, :version, :offset, :day
                  FROM utility_bill b JOIN utility_account u ON u.id = b.utility_account_id
                  JOIN community_role r ON r.community_id = u.community_id AND r.role = 'RESIDENT'
                  JOIN portal_account a ON a.id = r.account_id AND a.account_status = 'ENABLED'
                  WHERE b.id = :id AND
                  """
                      + BillQueries.residentScope("a.id", "'RECEIVE_BILL'")
                      + " FOR SHARE OF a, r"
                      + " ON CONFLICT (bill_id, bill_version, recipient_id, reminder_offset) DO NOTHING")
              .param("id", bill)
              .param("version", due.versionNo())
              .param("offset", nodes.get(due.dueDate()))
              .param("day", day)
              .update();
        });
  }
}
