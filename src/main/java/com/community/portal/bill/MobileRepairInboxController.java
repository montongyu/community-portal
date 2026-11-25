package com.community.portal.bill;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import com.community.portal.repair.RepairService;
import com.community.portal.web.BusinessList;
import java.net.URI;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/repair-messages")
public class MobileRepairInboxController {
  private static final Pattern REPAIR_PATH =
      Pattern.compile("/resident/repairs/([0-9]{1,18})(/public)?");
  private final ResidentInbox inbox;
  private final RepairService repairs;
  private final ZoneId zone;

  MobileRepairInboxController(ResidentInbox inbox, RepairService repairs, ZoneId zone) {
    this.inbox = inbox;
    this.repairs = repairs;
    this.zone = zone;
  }

  record Target(long id, boolean publicView) {}

  record Message(
      long id,
      String title,
      String summary,
      OffsetDateTime deliveredAt,
      OffsetDateTime readAt,
      Target target) {}

  record Page(List<Message> entries, int page, int lastPage) {}

  @GetMapping
  Page list(
      @RequestParam(defaultValue = "ALL") ResidentInbox.Filter filter,
      @RequestParam(defaultValue = "1") int page,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    var result =
        inbox.list(
            filter,
            new BusinessList.Request(null, null, null, null, BusinessList.Sort.DEFAULT, page, 20),
            actor,
            true);
    var entries =
        result.entries().stream()
            .filter(message -> !message.expired())
            .map(
                message -> {
                  try {
                    return visible(message, actor);
                  } catch (ResponseStatusException failure) {
                    if (failure.getStatusCode() == HttpStatus.NOT_FOUND) return null;
                    throw failure;
                  }
                })
            .filter(java.util.Objects::nonNull)
            .toList();
    return new Page(entries, result.page(), result.lastPage());
  }

  @GetMapping("/{id}")
  Message detail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return visible(inbox.detail(id, actor), actor);
  }

  @PostMapping("/{id}/read")
  Message read(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    var message = detail(id, actor);
    var readAt = inbox.markRead(id, actor);
    return new Message(
        id,
        message.title(),
        message.summary(),
        message.deliveredAt(),
        local(readAt),
        message.target());
  }

  private Message visible(ResidentInbox.Message message, Actor actor) {
    if (message.expired()) throw ResidentInbox.notFound();
    String destination = WorkflowNotices.target(message);
    if (destination == null) throw ResidentInbox.notFound();
    var path = REPAIR_PATH.matcher(URI.create(destination).getPath());
    if (!path.matches()) throw ResidentInbox.notFound();
    long repair = Long.parseLong(path.group(1));
    boolean publicView = path.group(2) != null;
    if (publicView) {
      try {
        repairs.requireVisible(repair, actor);
        publicView = false;
      } catch (ResponseStatusException missing) {
        if (missing.getStatusCode() != HttpStatus.NOT_FOUND) throw missing;
        repairs.requirePublicProgress(repair, actor);
      }
    } else {
      repairs.requireVisible(repair, actor);
    }
    return new Message(
        message.id(),
        message.title(),
        message.summary(),
        local(message.deliveredAt()),
        local(message.readAt()),
        new Target(repair, publicView));
  }

  private OffsetDateTime local(OffsetDateTime value) {
    return value == null ? null : value.atZoneSameInstant(zone).toOffsetDateTime();
  }
}
