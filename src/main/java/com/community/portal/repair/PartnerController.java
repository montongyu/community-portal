package com.community.portal.repair;

import com.community.portal.identity.Actor;
import com.community.portal.web.BusinessList;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin/repair-partners")
class PartnerController {
  private final PartnerDirectory directory;
  private final RepairQuality quality;

  PartnerController(PartnerDirectory directory, RepairQuality quality) {
    this.directory = directory;
    this.quality = quality;
  }

  @GetMapping
  String list(
      @ModelAttribute BusinessList.Request browse,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    var page = directory.list(browse, actor);
    model.addAttribute("businessPage", page);
    model.addAttribute("partners", page.entries());
    return "repair/partners";
  }

  @GetMapping("/{id}")
  String edit(@PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("partner", directory.get(id, actor));
    model.addAttribute("selectedCategories", directory.categories(id, actor));
    model.addAttribute("categories", RepairCategory.values());
    model.addAttribute("statuses", PartnerDirectory.Status.values());
    model.addAttribute("changes", directory.changes(id, actor));
    model.addAttribute("inProgress", directory.inProgress(id, actor));
    return "repair/partner-edit";
  }

  @GetMapping("/{id}/quality")
  String quality(@PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("partner", directory.get(id, actor));
    model.addAttribute("quality", quality.dashboard(id, actor));
    return "repair/quality";
  }

  @PostMapping("/{id}/quality/evaluate")
  String evaluate(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    quality.evaluate(id, actor);
    return "redirect:/admin/repair-partners/" + id + "/quality";
  }

  @GetMapping("/{id}/quality/{warning}")
  String warning(
      @PathVariable long id,
      @PathVariable long warning,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    model.addAttribute("partner", directory.get(id, actor));
    model.addAttribute("detail", quality.detail(id, warning, actor));
    return "repair/warning";
  }

  @PostMapping("/{id}/quality/{warning}")
  String handle(
      @PathVariable long id,
      @PathVariable long warning,
      @RequestParam int revision,
      @RequestParam RepairQuality.Action action,
      @RequestParam(required = false) Long handlerId,
      @RequestParam String note,
      @ModelAttribute("currentActor") Actor actor) {
    quality.handle(id, warning, revision, action, handlerId, note, actor);
    return "redirect:/admin/repair-partners/" + id + "/quality/" + warning;
  }

  @PostMapping("/{id}")
  String save(
      @PathVariable long id,
      PartnerDirectory.Form form,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    directory.save(id, form, actor);
    redirect.addFlashAttribute("notice", "合作档案已保存。");
    return "redirect:/admin/repair-partners/" + id;
  }

  @PostMapping("/{id}/delete")
  String delete(
      @PathVariable long id,
      @RequestParam int revision,
      @RequestParam(defaultValue = "false") boolean confirmed,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    if (!confirmed)
      throw new org.springframework.web.server.ResponseStatusException(
          org.springframework.http.HttpStatus.BAD_REQUEST, "请确认删除无引用的合作档案。");
    directory.deleteUnreferenced(id, revision, actor);
    redirect.addFlashAttribute("notice", "无引用档案已删除，合作人员登录账号已保留。");
    return "redirect:/admin/repair-partners";
  }
}
