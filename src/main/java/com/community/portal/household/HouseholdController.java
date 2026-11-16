package com.community.portal.household;

import com.community.portal.household.FamilyPermission.Action;
import com.community.portal.household.FamilyPermission.Area;
import com.community.portal.household.FamilyPermission.ObjectKind;
import com.community.portal.household.FamilyPermission.UtilityKind;
import com.community.portal.identity.Actor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class HouseholdController {
  private final HouseholdService households;

  public HouseholdController(HouseholdService households) {
    this.households = households;
  }

  @GetMapping("/resident/households")
  String list(@ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("households", households.list(actor));
    return "household/list";
  }

  @PostMapping("/resident/households")
  String create(@RequestParam String name, @ModelAttribute("currentActor") Actor actor) {
    return detailUrl(households.create(name, actor));
  }

  @GetMapping("/resident/households/{id}")
  String detail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    var home = households.accessible(id, actor);
    model.addAttribute("home", home);
    model.addAttribute("owner", home.ownedBy(actor));
    model.addAttribute("items", households.items(home, actor));
    model.addAttribute("utilities", households.utilities(home, actor));
    model.addAttribute("grants", households.grants(home, actor));
    if (home.ownedBy(actor)) {
      model.addAttribute("links", households.links(home));
      model.addAttribute("kinds", ObjectKind.values());
      model.addAttribute("areas", Area.values());
      model.addAttribute("serviceActions", Action.services());
      model.addAttribute("utilityActions", Action.utilities());
    }
    return "household/detail";
  }

  @PostMapping("/resident/households/{id}/items")
  String saveItem(
      @PathVariable long id,
      @RequestParam(required = false) Long itemId,
      HouseholdService.ItemForm item,
      @ModelAttribute("currentActor") Actor actor) {
    households.saveItem(id, itemId, item, actor);
    return detailUrl(id);
  }

  @PostMapping("/resident/households/{id}/links")
  String link(
      @PathVariable long id,
      @RequestParam String username,
      @RequestParam String relationship,
      @ModelAttribute("currentActor") Actor actor) {
    households.linkResident(id, username, relationship, actor);
    return detailUrl(id);
  }

  @PostMapping("/resident/households/{id}/grants")
  String grant(
      @PathVariable long id,
      @RequestParam long accountId,
      @RequestParam long targetId,
      @RequestParam Area area,
      @RequestParam Action action,
      @ModelAttribute("currentActor") Actor actor) {
    households.grant(id, accountId, targetId, area, action, actor);
    return detailUrl(id);
  }

  @PostMapping("/resident/households/{id}/grants/{grantId}/revoke")
  String revoke(
      @PathVariable long id,
      @PathVariable long grantId,
      @ModelAttribute("currentActor") Actor actor) {
    households.revoke(id, grantId, actor);
    return detailUrl(id);
  }

  @GetMapping("/admin/utility-links")
  String utilityLinks(@ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("households", households.adminList(actor));
    model.addAttribute("kinds", UtilityKind.values());
    return "household/utility-links";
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
