package com.community.portal.pet;

import com.community.portal.identity.AccountProfiles;
import com.community.portal.identity.Actor;
import java.time.LocalTime;
import java.util.List;
import org.springframework.core.io.Resource;
import org.springframework.format.annotation.DateTimeFormat;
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
class PetController {
  private final PetCare pets;
  private final PetDossier dossier;
  private final PetReplacements replacements;
  private final PetRescheduling rescheduling;
  private final PetRefusals refusals;
  private final AccountProfiles profiles;

  PetController(
      PetCare pets,
      PetDossier dossier,
      PetReplacements replacements,
      PetRescheduling rescheduling,
      PetRefusals refusals,
      AccountProfiles profiles) {
    this.pets = pets;
    this.dossier = dossier;
    this.replacements = replacements;
    this.rescheduling = rescheduling;
    this.refusals = refusals;
    this.profiles = profiles;
  }

  public record Audit(PetDossier.Qualification qualification, List<PetDossier.Review> reviews) {}

  @GetMapping({"/resident/pets", "/staff/carer/pets"})
  String list(@ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("entries", pets.list(actor));
    model.addAttribute("petBase", base(actor));
    return "pet/list";
  }

  @GetMapping("/resident/pets/new")
  String form(@ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("pets", pets.pets(actor));
    model.addAttribute("verified", dossier.verifiedResident(actor));
    model.addAttribute("kinds", PetTypes.Kind.values());
    model.addAttribute("items", PetTypes.Item.values());
    model.addAttribute("fees", PetTypes.FeeBasis.values());
    model.addAttribute("profilePhone", profiles.profile(actor).phone());
    return "pet/publish";
  }

  @PostMapping("/resident/pets")
  String publish(PetCare.PublishForm form, @ModelAttribute("currentActor") Actor actor) {
    return redirect(pets.publish(form, actor), actor);
  }

  @GetMapping({"/resident/pets/{id}", "/staff/carer/pets/{id}"})
  String detail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    var detail = pets.detail(id, actor);
    model.addAttribute("detail", detail);
    model.addAttribute("refusals", refusals.history(detail, actor));
    model.addAttribute("rescheduling", rescheduling.panel(detail, actor));
    var changes = replacements.visible(detail, actor);
    model.addAttribute("replacements", changes);
    model.addAttribute(
        "pendingReplacement",
        changes.stream()
            .map(PetReplacements.History::proposal)
            .filter(PetReplacements.Proposal::pending)
            .findFirst()
            .orElse(null));
    model.addAttribute("replacementCandidates", replacements.candidates(detail, actor));
    model.addAttribute("petBase", base(actor));
    model.addAttribute("keySteps", PetTypes.KeyStep.values());
    return "pet/detail";
  }

  @PostMapping({"/resident/pets/{id}/reschedule", "/staff/carer/pets/{id}/reschedule"})
  String proposeReschedule(
      @PathVariable long id,
      PetRescheduling.Form form,
      @ModelAttribute("currentActor") Actor actor) {
    rescheduling.propose(id, form, actor);
    return redirect(id, actor);
  }

  @PostMapping({
    "/resident/pets/{id}/reschedule/{change}",
    "/staff/carer/pets/{id}/reschedule/{change}"
  })
  String decideReschedule(
      @PathVariable long id,
      @PathVariable long change,
      @RequestParam PetRescheduling.Decision decision,
      @RequestParam String note,
      @ModelAttribute("currentActor") Actor actor) {
    rescheduling.decide(id, change, decision, note, actor);
    return redirect(id, actor);
  }

  @PostMapping("/resident/pets/{id}/replacements")
  String replace(
      @PathVariable long id,
      PetReplacements.Form form,
      @ModelAttribute("currentActor") Actor actor) {
    replacements.propose(id, form, actor);
    return redirect(id, actor);
  }

  @PostMapping({
    "/resident/pets/{id}/replacements/{replacement}/confirm",
    "/staff/carer/pets/{id}/replacements/{replacement}/confirm"
  })
  String confirmReplacement(
      @PathVariable long id,
      @PathVariable long replacement,
      @ModelAttribute("currentActor") Actor actor) {
    replacements.confirm(id, replacement, actor);
    return redirect(id, actor);
  }

  @PostMapping("/resident/pets/{id}/replacements/{replacement}/withdraw")
  String withdrawReplacement(
      @PathVariable long id,
      @PathVariable long replacement,
      @ModelAttribute("currentActor") Actor actor) {
    replacements.withdraw(id, replacement, actor);
    return redirect(id, actor);
  }

  @PostMapping("/resident/pets/{id}/replacements/{replacement}/handover")
  String replacementHandover(
      @PathVariable long id,
      @PathVariable long replacement,
      @RequestParam String note,
      @ModelAttribute("currentActor") Actor actor) {
    replacements.recordHandover(id, replacement, note, actor);
    return redirect(id, actor);
  }

  @PostMapping("/staff/carer/pets/{id}/apply")
  String apply(
      @PathVariable long id,
      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) LocalTime startTime,
      @RequestParam String note,
      @ModelAttribute("currentActor") Actor actor) {
    pets.apply(id, startTime, note, actor);
    return redirect(id, actor);
  }

  @PostMapping({
    "/resident/pets/{id}/applications/{candidate}/message",
    "/staff/carer/pets/{id}/applications/{candidate}/message"
  })
  String message(
      @PathVariable long id,
      @PathVariable long candidate,
      @RequestParam String note,
      @ModelAttribute("currentActor") Actor actor) {
    pets.message(id, candidate, note, actor);
    return redirect(id, actor);
  }

  @PostMapping("/resident/pets/{id}/applications/{candidate}/select")
  String select(
      @PathVariable long id,
      @PathVariable long candidate,
      @ModelAttribute("currentActor") Actor actor) {
    pets.select(id, candidate, actor);
    return redirect(id, actor);
  }

  @PostMapping("/staff/carer/pets/{id}/refusals")
  String refuse(
      @PathVariable long id,
      @RequestParam String reason,
      @ModelAttribute("currentActor") Actor actor) {
    refusals.submit(id, reason, actor);
    return redirect(id, actor) + "#dispatch-refusal";
  }

  @GetMapping("/admin/pet-refusals")
  String pendingRefusals(@ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("refs", refusals.managed(actor));
    return "pet/refusals-admin";
  }

  @PostMapping("/admin/pet-refusals/{id}")
  String reviewRefusal(
      @PathVariable long id,
      @RequestParam PetRefusals.Decision decision,
      @RequestParam String note,
      @ModelAttribute("currentActor") Actor actor) {
    refusals.recordDecision(id, decision, note, actor);
    return "redirect:/admin/pet-refusals#refusal-" + id;
  }

  @PostMapping("/staff/carer/pets/{id}/arrive")
  String arrive(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    pets.arrive(id, actor);
    return redirect(id, actor);
  }

  @PostMapping("/staff/carer/pets/{id}/items")
  String item(
      @PathVariable long id,
      @RequestParam PetTypes.Item item,
      @ModelAttribute("currentActor") Actor actor) {
    pets.complete(id, item, actor);
    return redirect(id, actor);
  }

  @PostMapping("/staff/carer/pets/{id}/leave")
  String leave(
      @PathVariable long id,
      @RequestParam(defaultValue = "false") boolean doors,
      @RequestParam(defaultValue = "false") boolean petSafe,
      @RequestParam String note,
      @RequestParam(required = false) MultipartFile photo,
      @ModelAttribute("currentActor") Actor actor) {
    pets.leave(id, doors, petSafe, note, photo, actor);
    return redirect(id, actor);
  }

  @PostMapping({"/resident/pets/{id}/keys", "/staff/carer/pets/{id}/keys"})
  String key(
      @PathVariable long id,
      @RequestParam PetTypes.KeyStep step,
      @ModelAttribute("currentActor") Actor actor) {
    pets.key(id, step, actor);
    return redirect(id, actor);
  }

  @PostMapping("/resident/pets/{id}/verify")
  String verify(
      @PathVariable long id,
      @RequestParam String note,
      @ModelAttribute("currentActor") Actor actor) {
    pets.verify(id, note, actor);
    return redirect(id, actor);
  }

  @PostMapping({"/resident/pets/{id}/cancel", "/resident/pets/{id}/terminate"})
  String terminate(
      @PathVariable long id,
      @RequestParam String note,
      @RequestParam(defaultValue = "false") boolean confirmed,
      @ModelAttribute("currentActor") Actor actor) {
    if (!confirmed)
      throw new org.springframework.web.server.ResponseStatusException(
          org.springframework.http.HttpStatus.BAD_REQUEST, "请核对取消原因并确认。");
    pets.terminate(id, note, actor);
    return redirect(id, actor);
  }

  @GetMapping({"/resident/pets/{id}/photo", "/staff/carer/pets/{id}/photo"})
  ResponseEntity<Resource> photo(
      @PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    var attachment = pets.photo(id, actor);
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(attachment.mediaType()))
        .body(attachment.resource());
  }

  @GetMapping("/staff/carer/qualification")
  String qualification(@ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("kinds", PetTypes.Kind.values());
    model.addAttribute(
        "profiles",
        java.util.Arrays.stream(PetTypes.Kind.values())
            .collect(
                java.util.stream.Collectors.toMap(
                    kind -> kind,
                    kind ->
                        java.util.Optional.ofNullable(
                            dossier.qualification(actor.accountId(), actor.communityId(), kind)))));
    model.addAttribute(
        "histories",
        java.util.Arrays.stream(PetTypes.Kind.values())
            .collect(
                java.util.stream.Collectors.toMap(
                    kind -> kind, kind -> dossier.reviews(actor.accountId(), kind, actor))));
    return "pet/qualification";
  }

  @PostMapping("/staff/carer/qualification")
  String applyQualification(
      @RequestParam PetTypes.Kind kind,
      @RequestParam String experience,
      @ModelAttribute("currentActor") Actor actor) {
    dossier.apply(kind, experience, actor);
    return "redirect:/staff/carer/qualification";
  }

  @GetMapping("/admin/pet-qualifications")
  String reviews(@ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute(
        "audits",
        dossier.managed(actor).stream()
            .map(
                qualification ->
                    new Audit(
                        qualification,
                        dossier.reviews(qualification.accountId(), qualification.petType(), actor)))
            .toList());
    return "pet/qualification-admin";
  }

  @PostMapping("/admin/pet-qualifications/{id}")
  String review(
      @PathVariable long id,
      @RequestParam PetTypes.Kind kind,
      @RequestParam PetTypes.QualificationDecision decision,
      @RequestParam String note,
      @ModelAttribute("currentActor") Actor actor) {
    dossier.review(id, kind, decision, note, actor);
    return "redirect:/admin/pet-qualifications";
  }

  @PostMapping("/admin/pet-qualifications/verify-resident")
  String verifyResident(
      @RequestParam String username,
      @RequestParam String evidence,
      @ModelAttribute("currentActor") Actor actor) {
    dossier.verify(username, evidence, actor);
    return "redirect:/admin/pet-qualifications";
  }

  private String base(Actor actor) {
    return actor.role().getPath() + "/pets";
  }

  private String redirect(long id, Actor actor) {
    return "redirect:" + base(actor) + "/" + id;
  }
}
