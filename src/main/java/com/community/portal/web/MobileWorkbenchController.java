package com.community.portal.web;

import com.community.portal.identity.Actor;
import com.community.portal.identity.SecurityConfig;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/workbench")
public class MobileWorkbenchController {
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MM-dd");
  private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm");
  private final Workbench workbench;
  private final PortalView view;

  MobileWorkbenchController(Workbench workbench, PortalView view) {
    this.workbench = workbench;
    this.view = view;
  }

  record Task(String label, long count, String href, String target, String context, boolean risk) {}

  record Group(String label, List<Task> items) {}

  record Row(String title, String context, String href) {}

  record Board(List<Group> groups, List<Row> upcoming, List<Row> incidents, List<Row> history) {}

  @GetMapping
  Board board(@ModelAttribute("currentActor") Actor actor) {
    var board = workbench.load(actor);
    return new Board(
        board.groups().stream()
            .map(
                group ->
                    new Group(
                        group.label(),
                        group.active().stream()
                            .map(
                                item ->
                                    new Task(
                                        item.label(),
                                        item.count(),
                                        item.href(),
                                        item.target(),
                                        item.context(),
                                        item.risk()))
                            .toList()))
            .toList(),
        board.upcoming().stream()
            .map(
                entry ->
                    new Row(
                        entry.title(),
                        (entry.allDay() ? DATE : DATE_TIME).format(entry.startsAt())
                            + " · "
                            + entry.status(),
                        entry.href()))
            .toList(),
        board.incidents().stream()
            .map(
                entry ->
                    new Row(
                        "#" + entry.id() + " · " + entry.title(),
                        view.compact(entry.at()) + " · " + entry.progress(),
                        "/admin/incidents/" + entry.id()))
            .toList(),
        board.history().stream()
            .map(entry -> new Row(entry.label(), view.compact(entry.at()), entry.href()))
            .toList());
  }

  @GetMapping("/queue")
  Workbench.Queue queue(
      @RequestParam String href,
      @RequestParam(defaultValue = "1") int page,
      @ModelAttribute("currentActor") Actor actor) {
    return workbench.queue(href, page, actor);
  }
}
