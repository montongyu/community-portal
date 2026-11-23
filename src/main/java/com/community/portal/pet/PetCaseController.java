package com.community.portal.pet;

import com.community.portal.identity.Actor;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

@Controller
class PetCaseController {
  private final PetCaseRecords records;
  private final PetCare pets;

  PetCaseController(PetCaseRecords records, PetCare pets) {
    this.records = records;
    this.pets = pets;
  }

  @GetMapping({"/resident/pets/{id}/records", "/staff/carer/pets/{id}/records"})
  String page(@PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("recordPage", records.page(id, actor));
    model.addAttribute("recordBase", actor.role().getPath() + "/pets/" + id + "/records");
    model.addAttribute("returnUrl", actor.role().getPath() + "/pets/" + id);
    model.addAttribute("kinds", PetCaseRecords.Kind.values());
    return "pet/records";
  }

  @GetMapping("/admin/incidents/{id}/pet-records")
  String admin(@PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    var casePage = records.admin(id, actor);
    model.addAttribute("recordPage", casePage);
    model.addAttribute(
        "progress", PetProgress.administrative(pets.progressFacts(casePage.taskId(), actor), null));
    model.addAttribute("recordBase", "/admin/incidents/" + id + "/pet-records");
    model.addAttribute("returnUrl", "/admin/incidents/" + id);
    return "pet/records";
  }

  @PostMapping("/resident/pets/{id}/records/review")
  String review(
      @PathVariable long id,
      @RequestParam int rating,
      @RequestParam String note,
      @ModelAttribute("currentActor") Actor actor) {
    records.evaluate(id, rating, note, actor);
    return back(id, actor);
  }

  @PostMapping({"/resident/pets/{id}/records/report", "/staff/carer/pets/{id}/records/report"})
  String report(
      @PathVariable long id,
      @RequestParam PetCaseRecords.Kind kind,
      @RequestParam String note,
      @RequestParam(required = false) MultipartFile attachment,
      @ModelAttribute("currentActor") Actor actor) {
    records.report(id, kind, note, attachment, actor);
    return back(id, actor);
  }

  @PostMapping({"/resident/pets/{id}/records/{report}", "/staff/carer/pets/{id}/records/{report}"})
  String submit(
      @PathVariable long id,
      @PathVariable long report,
      @RequestParam PetCaseRecords.EntryKind kind,
      @RequestParam String note,
      @RequestParam(required = false) MultipartFile attachment,
      @ModelAttribute("currentActor") Actor actor) {
    records.submit(id, report, kind, note, attachment, actor);
    return back(id, actor);
  }

  @PostMapping("/admin/incidents/{id}/pet-records/{appeal}/review")
  String reconsider(
      @PathVariable long id,
      @PathVariable long appeal,
      @RequestParam String note,
      @ModelAttribute("currentActor") Actor actor) {
    records.reconsider(id, appeal, note, actor);
    return "redirect:/admin/incidents/" + id + "/pet-records";
  }

  @GetMapping({
    "/resident/pets/{id}/records/{entry}/photo",
    "/staff/carer/pets/{id}/records/{entry}/photo",
    "/admin/incidents/{id}/pet-records/{entry}/photo"
  })
  ResponseEntity<Resource> attachment(
      @PathVariable long id,
      @PathVariable long entry,
      @ModelAttribute("currentActor") Actor actor) {
    return image(records.attachment(id, entry, actor));
  }

  @GetMapping("/admin/incidents/{id}/pet-records/receipt")
  ResponseEntity<Resource> receipt(
      @PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    return image(records.receipt(id, actor));
  }

  private ResponseEntity<Resource> image(PetCare.Attachment item) {
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(item.mediaType()))
        .body(item.resource());
  }

  private String back(long id, Actor actor) {
    return "redirect:" + actor.role().getPath() + "/pets/" + id + "/records";
  }
}
