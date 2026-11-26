package com.community.portal.repair;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import com.community.portal.web.BusinessList;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/admin/partners")
public class MobileAdminPartnerController {
  private final PartnerDirectory directory;

  MobileAdminPartnerController(PartnerDirectory directory) {
    this.directory = directory;
  }

  record PartnerView(
      long id,
      String displayName,
      String status,
      String statusLabel,
      String organization,
      String contact,
      String coverage,
      String feeNotes,
      boolean accountEnabled) {}

  record PartnerPage(List<PartnerView> entries, int page, int lastPage) {}

  record PartnerDetail(PartnerView partner, List<String> categories, int inProgressCount) {}

  @GetMapping
  PartnerPage list(
      @RequestParam(defaultValue = "1") int page, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    var res =
        directory.list(
            new BusinessList.Request(null, null, null, null, BusinessList.Sort.DEFAULT, page, 20),
            actor);
    return new PartnerPage(
        res.entries().stream().map(this::view).toList(), res.page(), res.lastPage());
  }

  record PartnerStatusInput(PartnerDirectory.Status status, String note) {}

  @GetMapping("/{id}")
  PartnerDetail detail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    var p = directory.get(id, actor);
    var cats = directory.categories(id, actor).stream().map(c -> c.label).toList();
    var work = directory.inProgress(id, actor).size();
    return new PartnerDetail(view(p), cats, work);
  }

  @PostMapping("/{id}/status")
  PartnerDetail updateStatus(
      @PathVariable long id,
      @RequestBody PartnerStatusInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    if (input == null || input.status() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择合作状态。");
    }
    var p = directory.get(id, actor);
    var cats = directory.categories(id, actor);
    directory.save(
        id,
        new PartnerDirectory.Form(
            input.status(),
            p.organization(),
            p.contact(),
            p.coverage(),
            p.feeNotes(),
            p.availableFrom(),
            p.availableUntil(),
            cats,
            input.note() == null || input.note().isBlank() ? "移动端更新合作状态" : input.note(),
            p.revision(),
            true),
        actor);
    return detail(id, actor);
  }

  private PartnerView view(PartnerDirectory.Profile p) {
    return new PartnerView(
        p.id(),
        p.displayName(),
        p.status() == null ? "UNSET" : p.status().name(),
        p.status() == null ? "未建档" : p.status().label,
        p.organization() == null ? "" : p.organization(),
        p.contact() == null ? "" : p.contact(),
        p.coverage() == null ? "" : p.coverage(),
        p.feeNotes() == null ? "" : p.feeNotes(),
        p.accountEnabled());
  }
}
