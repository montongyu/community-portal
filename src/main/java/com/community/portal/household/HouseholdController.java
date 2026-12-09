package com.community.portal.household;

import com.community.portal.household.FamilyPermission.Action;
import com.community.portal.household.FamilyPermission.Area;
import com.community.portal.household.FamilyPermission.UtilityKind;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class HouseholdController {
  private final HouseholdService households;
  private final FamilyHandoffs handoffs;
  private final HouseholdInvitations invitations;
  private final HouseholdArchives archives;
  private final UtilityLinkRequests utilityRequests;

  public HouseholdController(
      HouseholdService households,
      FamilyHandoffs handoffs,
      HouseholdInvitations invitations,
      HouseholdArchives archives,
      UtilityLinkRequests utilityRequests) {
    this.households = households;
    this.handoffs = handoffs;
    this.invitations = invitations;
    this.archives = archives;
    this.utilityRequests = utilityRequests;
  }

  @GetMapping("/resident/households/{id}/archive")
  String confirmArchive(
      @PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    var target = archives.target(id, actor, false);
    if (target.archived()) {
      return "redirect:/resident/households";
    }
    var home = households.accessible(id, actor);
    model.addAttribute("home", home);
    model.addAttribute("members", households.links(home));
    model.addAttribute(
        "activeGrants",
        households.grants(home, actor).stream()
            .filter(grant -> grant.revokedAt() == null)
            .toList());
    model.addAttribute("invitations", invitations.outgoing(home, actor));
    model.addAttribute("blockers", archives.blockers(id));
    model.addAttribute("followUps", archives.followUps(id));
    return "household/archive";
  }

  @PostMapping("/resident/households/{id}/archive")
  String archive(
      @PathVariable long id,
      @RequestParam(defaultValue = "false") boolean confirmed,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    if (!confirmed) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请确认删除家庭。");
    }
    if (!archives.archive(id, actor).isEmpty()) {
      redirect.addFlashAttribute("archiveNotice", "请处理下方在办事项后再删除家庭。");
      return detailUrl(id) + "/archive";
    }
    redirect.addFlashAttribute("membershipNotice", "家庭已删除，关联档案与业务历史已保留。");
    return "redirect:/resident/households";
  }

  @GetMapping("/resident/households")
  String list(@ModelAttribute("currentActor") Actor actor, Model model) {
    var list = households.list(actor);
    if (list.size() == 1) {
      return detailUrl(list.getFirst().id());
    }
    model.addAttribute("households", list);
    model.addAttribute("assigned", households.hasMembership(actor));
    model.addAttribute("incomingInvitationCount", invitations.incoming(actor).size());
    return "household/list";
  }

  @GetMapping("/resident/households/invitations")
  String invitationsPage(@ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("assigned", households.hasMembership(actor));
    model.addAttribute("invitations", invitations.incoming(actor));
    return "household/invitations";
  }

  @PostMapping("/resident/households")
  String create(@RequestParam String name, @ModelAttribute("currentActor") Actor actor) {
    return detailUrl(households.create(name, actor));
  }

  record GrantGroup(
      String grantee,
      String target,
      Area area,
      String grantor,
      List<HouseholdService.Grant> actions) {}

  @GetMapping("/resident/households/{id}")
  String detail(
      @PathVariable long id,
      @RequestParam(required = false) String tab,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    var home = households.accessible(id, actor);
    var grants = households.grants(home, actor);
    List<HouseholdService.Grant> activeGrants = new ArrayList<>();
    List<HouseholdService.Grant> revokedGrants = new ArrayList<>();
    for (HouseholdService.Grant grant : grants) {
      if (grant.revokedAt() == null) {
        activeGrants.add(grant);
      } else {
        revokedGrants.add(grant);
      }
    }
    Map<String, GrantGroup> grouped = new LinkedHashMap<>();
    for (HouseholdService.Grant grant : activeGrants) {
      String key = grant.grantee() + "\u0000" + grant.target() + "\u0000" + grant.area().name();
      grouped
          .computeIfAbsent(
              key,
              k ->
                  new GrantGroup(
                      grant.grantee(), grant.target(), grant.area(), grant.grantor(), new ArrayList<>()))
          .actions()
          .add(grant);
    }
    String householdTab = resolveHouseholdTab(tab, model);
    model.addAttribute("home", home);
    model.addAttribute("owner", home.ownedBy(actor));
    model.addAttribute("multipleHouseholds", households.list(actor).size() > 1);
    model.addAttribute("incomingInvitationCount", invitations.incoming(actor).size());
    model.addAttribute("items", households.items(home, actor));
    model.addAttribute("utilities", households.utilities(home, actor));
    model.addAttribute("grants", grants);
    model.addAttribute("activeGrantGroups", List.copyOf(grouped.values()));
    model.addAttribute("activeGrantCount", activeGrants.size());
    model.addAttribute("revokedGrants", revokedGrants);
    model.addAttribute("householdTab", householdTab);
    model.addAttribute("links", households.links(home));
    if (home.ownedBy(actor)) {
      model.addAttribute("removals", households.removals(home));
      model.addAttribute("sentInvitations", invitations.outgoing(home, actor));
      model.addAttribute("areas", Area.values());
      model.addAttribute("serviceActions", Action.services());
      model.addAttribute("utilityActions", Action.utilities());
    }
    return "household/detail";
  }

  private String resolveHouseholdTab(String tab, Model model) {
    if (model.containsAttribute("grantNotice")) {
      return "grants";
    }
    if (model.containsAttribute("membershipNotice")) {
      return "members";
    }
    if (tab != null) {
      String clean = tab.strip().toLowerCase();
      if ("profiles".equals(clean) || "members".equals(clean) || "grants".equals(clean)) {
        return clean;
      }
    }
    return "profiles";
  }

  @GetMapping("/resident/households/{id}/members/{member}/remove")
  String confirmRemoval(
      @PathVariable long id,
      @PathVariable long member,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    var home = households.accessible(id, actor);
    if (!home.ownedBy(actor) || member == actor.accountId()) {
      throw new AccessDeniedException("仅家庭负责人可移除其他成员。");
    }
    var link =
        households.links(home).stream()
            .filter(row -> row.accountId() == member)
            .findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到有效家庭成员。"));
    model.addAttribute("home", home);
    model.addAttribute("member", link);
    return "household/remove-member";
  }

  @PostMapping("/resident/households/{id}/members/{member}/remove")
  String removeMember(
      @PathVariable long id,
      @PathVariable long member,
      @RequestParam long membershipVersion,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    boolean removed = households.removeMember(id, member, membershipVersion, actor);
    redirect.addFlashAttribute(
        "membershipNotice", removed ? "已移除成员，相关家庭授权已撤销。" : "该成员关系已结束或发生变化，请核对当前成员。");
    return detailUrl(id) + "?tab=members";
  }

  @PostMapping("/resident/households/{id}/items")
  String saveItem(
      @PathVariable long id,
      @RequestParam(required = false) Long itemId,
      HouseholdService.ItemForm item,
      @ModelAttribute("currentActor") Actor actor) {
    households.saveItem(id, itemId, item, actor);
    return detailUrl(id) + "?tab=profiles";
  }

  @PostMapping("/resident/households/{id}/invitations")
  String invite(
      @PathVariable long id,
      @RequestParam String username,
      @RequestParam String relationship,
      @ModelAttribute("currentActor") Actor actor) {
    invitations.invite(id, username, relationship, actor);
    return detailUrl(id) + "?tab=members";
  }

  @PostMapping("/resident/households/{home}/invitations/{id}/cancel")
  String cancelInvitation(
      @PathVariable long home, @PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    invitations.cancel(home, id, actor);
    return detailUrl(home) + "?tab=members";
  }

  @PostMapping("/resident/households/invitations/{id}/respond")
  String respond(
      @PathVariable long id,
      @RequestParam HouseholdInvitations.Decision decision,
      @ModelAttribute("currentActor") Actor actor) {
    Long home = invitations.respond(id, decision, actor);
    return home == null ? "redirect:/resident/households/invitations" : detailUrl(home);
  }

  @PostMapping("/resident/households/{id}/grants")
  String grant(
      @PathVariable long id,
      @RequestParam long accountId,
      @RequestParam(name = "targetId", required = false) List<Long> targetIds,
      @RequestParam(name = "area", required = false) List<Area> areas,
      @RequestParam(name = "action", required = false) List<Action> actions,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    int granted = households.grantBatch(id, accountId, targetIds, areas, actions, actor);
    redirect.addFlashAttribute("grantNotice", "已授予 " + granted + " 项家庭业务权限。");
    return detailUrl(id) + "?tab=grants";
  }

  @PostMapping("/resident/households/{id}/grants/{grantId}/revoke")
  String revoke(
      @PathVariable long id,
      @PathVariable long grantId,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    households.revoke(id, grantId, actor);
    redirect.addFlashAttribute("grantNotice", "已撤销该项家庭业务权限。");
    return detailUrl(id) + "?tab=grants";
  }

  @GetMapping({"/resident/households/{home}/handoffs", "/admin/household-handoffs"})
  String handoffList(
      @PathVariable(required = false) Long home,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    boolean admin = actor.role() == Role.ADMIN;
    model.addAttribute("handoffs", handoffs.list(home, actor));
    model.addAttribute("base", handoffPath(home, actor));
    model.addAttribute("back", admin ? "/admin" : "/resident/households/" + home);
    model.addAttribute("admin", admin);
    return "household/handoffs";
  }

  @PostMapping({"/resident/households/{home}/handoffs/{id}", "/admin/household-handoffs/{id}"})
  String handleHandoff(
      @PathVariable(required = false) Long home,
      @PathVariable long id,
      @RequestParam(defaultValue = "false") boolean complete,
      @RequestParam(defaultValue = "") String result,
      @ModelAttribute("currentActor") Actor actor) {
    handoffs.handle(id, home, complete, result, actor);
    return "redirect:" + handoffPath(home, actor);
  }

  private String handoffPath(Long home, Actor actor) {
    return actor.role() == Role.ADMIN
        ? "/admin/household-handoffs"
        : "/resident/households/" + home + "/handoffs";
  }

  @GetMapping("/admin/utility-links")
  String utilityLinks(
      @RequestParam(required = false) UtilityLinkRequests.Status status,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    model.addAttribute("requests", utilityRequests.list(actor, status));
    model.addAttribute("status", status);
    model.addAttribute("requestStatuses", UtilityLinkRequests.Status.values());
    return "household/utility-links";
  }

  @GetMapping("/admin/utility-links/new")
  String newUtilityLink(@ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("households", households.adminList(actor));
    model.addAttribute("kinds", UtilityKind.values());
    return "household/utility-link-new";
  }

  @GetMapping("/admin/household-membership-conflicts")
  String membershipConflicts(@ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("conflicts", households.membershipConflicts(actor));
    return "household/conflicts";
  }

  @PostMapping("/admin/utility-links")
  String linkUtility(
      @RequestParam long householdId,
      @RequestParam UtilityKind kind,
      @RequestParam String number,
      @RequestParam String address,
      @ModelAttribute("currentActor") Actor actor) {
    households.linkUtility(householdId, kind, number, address, actor);
    return "redirect:/admin/utility-links?linked=1";
  }

  private String detailUrl(long householdId) {
    return "redirect:/resident/households/" + householdId;
  }
}
