package com.community.portal.map;

import com.community.portal.identity.Actor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
class CommunityMapController {
  private final CommunityMap map;

  CommunityMapController(CommunityMap map) {
    this.map = map;
  }

  @GetMapping("/admin/community-map")
  String board(
      @RequestParam(defaultValue = "14") int days,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    model.addAttribute("snapshot", map.snapshot(actor, days));
    model.addAttribute("window", days);
    return "map/board";
  }

  @GetMapping("/admin/community-map/zones/{zone}")
  String zone(
      @PathVariable String zone,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    var events = map.zoneEvents(actor, zone);
    model.addAttribute("events", events);
    model.addAttribute("zoneCode", zone);
    model.addAttribute("zoneLabel", "public".equals(zone) ? "公共区域" : zone + " 号楼");
    return "map/zone";
  }
}
