package com.community.portal.repair;

import com.community.portal.identity.Actor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

@Controller
@RequestMapping("/admin/repair-partners")
class PartnerController {
  private final PartnerDirectory directory;

  PartnerController(PartnerDirectory directory) {
    this.directory = directory;
  }

  @GetMapping
  String list(@ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("partners", directory.list(actor));
    return "repair/partners";
  }

  @GetMapping("/{id}")
  String edit(@PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("partner", directory.get(id, actor));
    model.addAttribute("selectedCategories", directory.categories(id, actor));
    model.addAttribute("categories", RepairCategory.values());
    model.addAttribute("statuses", PartnerDirectory.Status.values());
    model.addAttribute("changes", directory.changes(id, actor));
    return "repair/partner-edit";
  }

  @PostMapping("/{id}")
  String save(
      @PathVariable long id,
      PartnerDirectory.Form form,
      @ModelAttribute("currentActor") Actor actor) {
    directory.save(id, form, actor);
    return "redirect:/admin/repair-partners/" + id;
  }
}
