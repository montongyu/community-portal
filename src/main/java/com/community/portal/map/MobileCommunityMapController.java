package com.community.portal.map;

import com.community.portal.identity.Actor;
import com.community.portal.identity.SecurityConfig;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/admin/community-map")
public class MobileCommunityMapController {
  private static final DateTimeFormatter DATE_TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

  private final CommunityMap map;
  private final ZoneId zone;

  MobileCommunityMapController(CommunityMap map, ZoneId zone) {
    this.map = map;
    this.zone = zone;
  }

  record ZoneHeatView(
      String code,
      String label,
      int repair,
      int meal,
      int care,
      int incident,
      int total,
      String heat) {}

  record SnapshotView(
      int days,
      int total,
      List<ZoneHeatView> zones,
      List<CommunityMap.MetricBar> metrics) {}

  record ZoneEventView(
      String kind, String kindLabel, long refId, String happenedAt, String zoneCode) {}

  record ZoneDetailView(String zoneCode, String zoneLabel, List<ZoneEventView> events) {}

  @GetMapping
  SnapshotView snapshot(
      @RequestParam(defaultValue = "14") int days, @ModelAttribute("currentActor") Actor actor) {
    var snap = map.snapshot(actor, days);
    return new SnapshotView(
        snap.days(),
        snap.total(),
        snap.zones().stream()
            .map(
                z ->
                    new ZoneHeatView(
                        z.code(),
                        z.label(),
                        z.repair(),
                        z.meal(),
                        z.care(),
                        z.incident(),
                        z.total(),
                        z.heat()))
            .toList(),
        snap.metrics());
  }

  @GetMapping("/zones/{zone}")
  ZoneDetailView zone(@PathVariable String zone, @ModelAttribute("currentActor") Actor actor) {
    String label = "public".equals(zone) ? "公共区域" : zone + " 号楼";
    List<ZoneEventView> events =
        map.zoneEvents(actor, zone).stream()
            .map(
                e ->
                    new ZoneEventView(
                        e.kind(),
                        e.kindLabel(),
                        e.refId(),
                        format(e.happenedAt()),
                        e.zoneCode()))
            .toList();
    return new ZoneDetailView(zone, label, events);
  }

  private String format(OffsetDateTime time) {
    return time == null ? "" : DATE_TIME.format(time.atZoneSameInstant(zone));
  }
}
