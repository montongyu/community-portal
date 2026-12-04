package com.community.portal.map;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CommunityMap {
  private static final String ZONE_PATTERN = "'([0-9]+)[[:space:]]*号?[[:space:]]*[栋幢座]'";

  private static final String EVENTS =
      """
      SELECT 'REPAIR' AS kind, r.id AS ref_id, r.created_at AS happened_at,
        substring(coalesce(r.location_details, '') from %s) AS zone_no
      FROM repair_order r
      WHERE r.community_id = :community AND r.created_at >= :since
      UNION ALL
      SELECT 'MEAL', m.id, m.service_date::timestamp AT TIME ZONE 'Asia/Shanghai',
        substring(coalesce(m.delivery_address, '') from %s)
      FROM meal_order m
      WHERE m.community_id = :community AND m.service_date >= :sinceDate
      UNION ALL
      SELECT 'CARE', t.id, t.window_start,
        substring(coalesce(t.private_address, '') from %s)
      FROM pet_task t
      WHERE t.community_id = :community AND t.window_start >= :since
      UNION ALL
      SELECT 'INCIDENT', c.id, c.detected_at,
        substring(coalesce(r.location_details, t.private_address, m.delivery_address,
          c.source_context, '') from %s)
      FROM incident_case c
      LEFT JOIN repair_order r ON r.id = c.repair_order_id
      LEFT JOIN pet_task t ON t.id = c.pet_task_id
      LEFT JOIN meal_order m ON m.id = c.meal_order_id
      WHERE c.community_id = :community AND c.detected_at >= :since
      """
          .formatted(ZONE_PATTERN, ZONE_PATTERN, ZONE_PATTERN, ZONE_PATTERN);

  private final JdbcClient jdbc;

  CommunityMap(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public record EventRow(String kind, String kindLabel, long refId, OffsetDateTime happenedAt, String zoneCode) {}

  public record ZoneHeat(String code, String label, int repair, int meal, int care, int incident) {
    public int total() {
      return repair + meal + care + incident;
    }

    public String heat() {
      int total = total();
      if (total == 0) {
        return "none";
      }
      if (total <= 2) {
        return "low";
      }
      if (total <= 5) {
        return "medium";
      }
      if (total <= 9) {
        return "high";
      }
      return "peak";
    }
  }

  public record MetricBar(String label, int count, int percent) {}

  public record Snapshot(int days, int total, List<ZoneHeat> zones, List<MetricBar> metrics) {
    public boolean empty() {
      return zones.isEmpty();
    }
  }

  @Transactional(readOnly = true)
  public Snapshot snapshot(Actor actor, int days) {
    actor.requireRole(Role.ADMIN);
    int window = normalizeDays(days);
    List<EventRow> events = events(actor, window);
    Map<String, int[]> counts = new LinkedHashMap<>();
    for (EventRow event : events) {
      int[] row = counts.computeIfAbsent(event.zoneCode(), key -> new int[4]);
      switch (event.kind()) {
        case "REPAIR" -> row[0]++;
        case "MEAL" -> row[1]++;
        case "CARE" -> row[2]++;
        default -> row[3]++;
      }
    }
    List<ZoneHeat> zones = new ArrayList<>();
    counts.forEach(
        (code, row) ->
            zones.add(
                new ZoneHeat(
                    code,
                    "public".equals(code) ? "公共区域" : code + " 号楼",
                    row[0],
                    row[1],
                    row[2],
                    row[3])));
    zones.sort(Comparator.comparingInt(zone -> zoneRank(zone.code())));
    int repair = zones.stream().mapToInt(ZoneHeat::repair).sum();
    int meal = zones.stream().mapToInt(ZoneHeat::meal).sum();
    int care = zones.stream().mapToInt(ZoneHeat::care).sum();
    int incident = zones.stream().mapToInt(ZoneHeat::incident).sum();
    int peak = Math.max(Math.max(repair, meal), Math.max(care, incident));
    List<MetricBar> metrics =
        List.of(
            bar("报修工单", repair, peak),
            bar("助餐订单", meal, peak),
            bar("照护任务", care, peak),
            bar("异常工单", incident, peak));
    return new Snapshot(window, events.size(), zones, metrics);
  }

  private static MetricBar bar(String label, int count, int peak) {
    return new MetricBar(label, count, peak == 0 ? 0 : Math.max(6, count * 100 / peak));
  }

  private static int zoneRank(String code) {
    if ("public".equals(code)) {
      return Integer.MAX_VALUE;
    }
    try {
      return Integer.parseInt(code);
    } catch (NumberFormatException publicZone) {
      return Integer.MAX_VALUE - 1;
    }
  }

  @Transactional(readOnly = true)
  public List<EventRow> zoneEvents(Actor actor, String zoneCode) {
    actor.requireRole(Role.ADMIN);
    String code = zoneCode == null || zoneCode.isBlank() ? "public" : zoneCode.strip();
    return events(actor, 14).stream().filter(event -> event.zoneCode().equals(code)).toList();
  }

  private List<EventRow> events(Actor actor, int days) {
    OffsetDateTime since = OffsetDateTime.now(ZoneId.of("Asia/Shanghai")).minusDays(days);
    return jdbc.sql(EVENTS)
        .param("community", actor.communityId())
        .param("since", since)
        .param("sinceDate", LocalDate.now(ZoneId.of("Asia/Shanghai")).minusDays(days))
        .query(
            (rs, rowNum) -> {
              String kind = rs.getString("kind");
              String zone = rs.getString("zone_no");
              return new EventRow(
                  kind,
                  kindLabel(kind),
                  rs.getLong("ref_id"),
                  rs.getObject("happened_at", OffsetDateTime.class),
                  zone == null || zone.isBlank() ? "public" : zone);
            })
        .list();
  }

  private static int normalizeDays(int days) {
    return days == 7 || days == 30 ? days : 14;
  }

  static String kindLabel(String kind) {
    return switch (kind) {
      case "REPAIR" -> "报修工单";
      case "MEAL" -> "助餐订单";
      case "CARE" -> "照护任务";
      default -> "异常工单";
    };
  }
}
