package com.community.portal.bill;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.Workbench;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.Writer;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

@Controller
class OperationsController {
  private static final String REPAIR =
      "r.community_id=:community"
          + " AND NOT EXISTS (SELECT 1 FROM repair_public_merge m WHERE m.original_id=r.id)";
  private static final String FINISH =
      """
      SELECT DISTINCT ON (e.order_id) e.order_id AS id,e.occurred_at AS happened
      FROM repair_event e JOIN repair_order r ON r.id=e.order_id WHERE %s
      AND e.to_status='COMPLETED' AND e.from_status IS DISTINCT FROM e.to_status
      AND e.occurred_at>=:start AND e.occurred_at<:end
      ORDER BY e.order_id,e.occurred_at DESC,e.id DESC
      """
          .formatted(REPAIR);

  enum Metric {
    REPAIR_DONE(
        "工单验收完成",
        "/admin/repairs/",
        "每个主工单计一次，采用期间最后一次验收。平均从本轮提交或重开事件算到该次验收，分母为具有可信起点的工单。",
        """
        SELECT f.id, f.happened, extract(epoch FROM (f.happened-s.started))/3600.0 AS hours
        FROM (%s) f LEFT JOIN LATERAL (
          SELECT e.occurred_at AS started FROM repair_event e
          WHERE e.order_id=f.id AND e.occurred_at<=f.happened AND (
            (e.from_status IS NULL AND e.to_status='SUBMITTED') OR
            (e.from_status='COMPLETED' AND e.to_status='ACCEPTED')
          ) ORDER BY e.occurred_at DESC,e.id DESC LIMIT 1
        ) s ON true
        """
            .formatted(FINISH)),
    REPAIR_REOPEN(
        "工单重开",
        "/admin/repairs/",
        "统计验收后重新进入待派单的工单，期间同一主工单计一次。",
        """
        SELECT r.id,max(e.occurred_at) AS happened,NULL::numeric AS hours
        FROM repair_event e JOIN repair_order r ON r.id=e.order_id WHERE %s
        AND e.from_status='COMPLETED' AND e.to_status='ACCEPTED'
        AND e.occurred_at>=:start AND e.occurred_at<:end GROUP BY r.id
        """
            .formatted(REPAIR)),
    COMPLAINT(
        "工单收到投诉",
        "/admin/repairs/",
        "按投诉提交时间归入期间，同一主工单有多条投诉仍计一次。",
        """
        SELECT r.id,max(f.created_at) AS happened,NULL::numeric AS hours
        FROM repair_feedback f JOIN repair_order r ON r.id=f.order_id WHERE %s
        AND f.kind='COMPLAINT' AND f.created_at>=:start AND f.created_at<:end GROUP BY r.id
        """
            .formatted(REPAIR)),
    INCIDENT_CLOSE(
        "异常结案",
        "/admin/incidents/",
        "按结案事件计入期间，同一异常只计一次。之后的重开另按当前状态显示。",
        """
        SELECT c.id,max(e.happened_at) AS happened,NULL::numeric AS hours
        FROM incident_event e JOIN incident_case c ON c.id=e.incident_id
        WHERE c.community_id=:community AND e.action='CLOSE'
        AND e.happened_at>=:start AND e.happened_at<:end GROUP BY c.id
        """),
    BILL_REVIEW(
        "当前版缴费反馈已核对",
        "/admin/bills/",
        "以当前账单版本的最新反馈为准，确认事件在所选期间才计入。按账单去重，口径是社区核对登记。",
        "SELECT b.id,p.reviewed_at AS happened,NULL::numeric AS hours "
            + BillQueries.JOIN_CURRENT_VERSION
            + " WHERE u.community_id=:community AND p.decision='CONFIRMED' AND p.reviewed_at>=:start AND p.reviewed_at<:end");

    public final String label;
    public final String path;
    public final String definition;
    private final String sql;

    Metric(String label, String path, String definition, String sql) {
      this.label = label;
      this.path = path;
      this.definition = definition;
      this.sql = sql;
    }
  }

  record Period(LocalDate from, LocalDate to, OffsetDateTime start, OffsetDateTime end) {}

  record Counts(long amount, long timed, Double average) {}

  record Summary(Metric metric, Counts counts) {}

  record Row(long id, OffsetDateTime happened, Double hours) {}

  private final JdbcClient jdbc;
  private final ZoneId zone;
  private final Workbench workbench;

  OperationsController(JdbcClient jdbc, ZoneId zone, Workbench workbench) {
    this.jdbc = jdbc;
    this.zone = zone;
    this.workbench = workbench;
  }

  @GetMapping("/admin/operations")
  String overview(
      @RequestParam(required = false) LocalDate from,
      @RequestParam(required = false) LocalDate to,
      @RequestParam(required = false) Metric metric,
      @RequestParam(defaultValue = "1") int page,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    actor.requireRole(Role.ADMIN);
    var period = period(from, to);
    model.addAttribute("period", period);
    model.addAttribute("computedAt", OffsetDateTime.now(zone));
    model.addAttribute("metric", metric);
    if (metric == null) {
      model.addAttribute("summaries", summaries(period, actor));
      model.addAttribute("work", workbench.load(actor).groups());
    } else {
      int current = Math.max(1, Math.min(page, 100000));
      var rows =
          query(
                  "SELECT * FROM ("
                      + metric.sql
                      + ") data ORDER BY happened DESC,id DESC LIMIT 41 OFFSET :offset",
                  period,
                  actor)
              .param("offset", (current - 1) * 40)
              .query(Row.class)
              .list();
      model.addAttribute("rows", rows.stream().limit(40).toList());
      model.addAttribute("page", current);
      model.addAttribute("hasNext", rows.size() > 40);
    }
    return "operations";
  }

  record MobileMetric(String label, long count, long timed, Double average) {}

  record MobileOverview(LocalDate from, LocalDate to, java.util.List<MobileMetric> metrics) {}

  @GetMapping(com.community.portal.identity.SecurityConfig.MOBILE + "/workbench/operations")
  @org.springframework.web.bind.annotation.ResponseBody
  MobileOverview mobileOverview(
      @RequestParam(required = false) LocalDate from,
      @RequestParam(required = false) LocalDate to,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    var dates = period(from, to);
    return new MobileOverview(
        dates.from(),
        dates.to(),
        summaries(dates, actor).stream()
            .map(
                row ->
                    new MobileMetric(
                        row.metric().label,
                        row.counts().amount(),
                        row.counts().timed(),
                        row.counts().average()))
            .toList());
  }

  private java.util.List<Summary> summaries(Period period, Actor actor) {
    var summaries = new ArrayList<Summary>();
    for (var item : Metric.values()) {
      var counts =
          query(
                  "SELECT count(*) AS amount,count(hours) AS timed,avg(hours) AS average FROM ("
                      + item.sql
                      + ") data",
                  period,
                  actor)
              .query(Counts.class)
              .single();
      summaries.add(new Summary(item, counts));
    }
    return summaries;
  }

  @GetMapping("/admin/operations/export.csv")
  void export(
      @RequestParam(required = false) LocalDate from,
      @RequestParam(required = false) LocalDate to,
      @RequestParam(name = "metric", required = false) Metric selected,
      @ModelAttribute("currentActor") Actor actor,
      HttpServletResponse response)
      throws IOException {
    actor.requireRole(Role.ADMIN);
    var period = period(from, to);
    response.setContentType("text/csv;charset=UTF-8");
    response.setHeader("Content-Disposition", "attachment; filename=community-operations.csv");
    response.setHeader("Cache-Control", "no-store");
    try (Writer writer = response.getWriter()) {
      writer.write('\ufeff');
      write(writer, "指标", "开始日期", "结束日期", "编号", "事件时间", "处理小时");
      for (var metric : Metric.values()) {
        if (selected != null && selected != metric) continue;
        try (var rows =
            query(
                "SELECT * FROM (" + metric.sql + ") data ORDER BY happened DESC,id DESC",
                period,
                actor)
                .query(Row.class)
                .stream()) {
          var iterator = rows.iterator();
          while (iterator.hasNext()) {
            var row = iterator.next();
            write(
                writer,
                metric.label,
                period.from.toString(),
                period.to.toString(),
                Long.toString(row.id),
                row.happened.atZoneSameInstant(zone).toOffsetDateTime().toString(),
                row.hours == null ? "" : String.format(java.util.Locale.ROOT, "%.2f", row.hours));
          }
        }
      }
    }
  }

  private Period period(LocalDate from, LocalDate to) {
    var end = to == null ? LocalDate.now(zone) : to;
    var start = from == null ? end.minusDays(29) : from;
    if (start.getYear() < 1
        || end.getYear() > 9999
        || end.isBefore(start)
        || ChronoUnit.DAYS.between(start, end) >= 366) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择不超过 366 天的有效统计期间。");
    }
    return new Period(
        start,
        end,
        start.atStartOfDay(zone).toOffsetDateTime(),
        end.plusDays(1).atStartOfDay(zone).toOffsetDateTime());
  }

  private JdbcClient.StatementSpec query(String sql, Period period, Actor actor) {
    return jdbc.sql(sql)
        .param("community", actor.communityId())
        .param("start", period.start)
        .param("end", period.end);
  }

  private static void write(Writer writer, String... cells) throws IOException {
    for (int index = 0; index < cells.length; index++) {
      String value = cells[index];
      if (value.stripLeading().matches("(?s)^[=+@\\-].*")
          || value.startsWith("\t")
          || value.startsWith("\r")) {
        value = "'" + value;
      }
      if (index != 0) writer.write(',');
      writer.write('"');
      writer.write(value.replace("\"", "\"\""));
      writer.write('"');
    }
    writer.write("\r\n");
  }
}
