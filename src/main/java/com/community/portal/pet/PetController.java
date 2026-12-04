package com.community.portal.pet;

import com.community.portal.bill.WorkflowNotices;
import com.community.portal.identity.AccountProfiles;
import com.community.portal.identity.Actor;
import com.community.portal.web.BusinessList;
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
  private final com.community.portal.careproof.CareProofs proofs;

  PetController(
      PetCare pets,
      PetDossier dossier,
      PetReplacements replacements,
      PetRescheduling rescheduling,
      PetRefusals refusals,
      AccountProfiles profiles,
      com.community.portal.careproof.CareProofs proofs) {
    this.pets = pets;
    this.dossier = dossier;
    this.replacements = replacements;
    this.rescheduling = rescheduling;
    this.refusals = refusals;
    this.profiles = profiles;
    this.proofs = proofs;
  }

  public record Audit(PetDossier.Qualification qualification, List<PetDossier.Review> reviews) {}

  @GetMapping({"/resident/pets", "/staff/carer/pets"})
  String list(
      @ModelAttribute BusinessList.Request browse,
      @RequestParam(required = false) String work,
      @RequestParam(required = false) String tab,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    var page = pets.list(browse, actor, work);
    if (actor.role() == com.community.portal.identity.Role.CARER) {
      model.addAttribute(
          "carerStatuses",
          pets.carerStatuses(page.entries().stream().map(PetCare.Summary::id).toList(), actor));
    }
    boolean verify = "verify".equals(tab);
    model.addAttribute("petListTab", verify ? "verify" : "care");
    if (verify) {
      boolean carer = actor.role() == com.community.portal.identity.Role.CARER;
      model.addAttribute("verifyTasks", carer ? proofs.carerTasks(actor) : proofs.residentTasks(actor));
      model.addAttribute(
          "verifyBase",
          carer
              ? "/staff/carer/care-visits"
              : "/resident/care-visits");
      model.addAttribute("verifyRole", carer ? "CARER" : "RESIDENT");
    }
    model.addAttribute("workFilter", work);
    model.addAttribute("businessPage", page);
    model.addAttribute("entries", page.entries());
    model.addAttribute("petBase", base(actor));
    return "pet/list";
  }

  @GetMapping("/resident/pets/new")
  String form(@ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("pets", pets.pets(actor));
    model.addAttribute("verified", dossier.verifiedResident(actor));
    model.addAttribute("verificationRequest", dossier.latestResidentVerificationRequest(actor));
    model.addAttribute("kinds", PetTypes.Kind.values());
    model.addAttribute("items", PetTypes.Item.values());
    model.addAttribute("fees", PetTypes.FeeBasis.values());
    model.addAttribute("profilePhone", profiles.profile(actor).phone());
    return "pet/publish";
  }

  @PostMapping("/resident/pets/verification-request")
  String applyResidentVerification(
      @RequestParam(defaultValue = "") String note,
      @ModelAttribute("currentActor") Actor actor,
      org.springframework.web.servlet.mvc.support.RedirectAttributes redirect) {
    dossier.applyResidentVerification(note, actor);
    redirect.addFlashAttribute("notice", "住户核验申请已提交，请等待社区管理员根据住户资料审核。");
    return "redirect:/resident/pets/new";
  }

  @PostMapping("/resident/pets")
  String publish(PetCare.PublishForm form, @ModelAttribute("currentActor") Actor actor) {
    return redirect(pets.publish(form, actor), actor);
  }

  @GetMapping({"/resident/pets/{id}", "/staff/carer/pets/{id}"})
  String detail(
      @PathVariable long id,
      @RequestParam(required = false) String tab,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    var detail = pets.detail(id, actor);
    model.addAttribute("detail", detail);
    model.addAttribute(
        "workflowTone",
        com.community.portal.web.PortalView.classify("pet", detail.task().state().name()).css());
    var refusalsForTask = refusals.history(detail, actor);
    var reschedulingForTask = rescheduling.panel(detail, actor);
    model.addAttribute("refusals", refusalsForTask);
    model.addAttribute("rescheduling", reschedulingForTask);
    var changes = replacements.visible(detail, actor);
    model.addAttribute("replacements", changes);
    var replacementBlocks = new java.util.HashMap<Long, String>();
    for (var history : changes) {
      var proposal = history.proposal();
      if (proposal.pending()
          && (detail.canManage() || actor.accountId() == proposal.candidateAccount())) {
        String block = replacements.confirmationBlock(detail, history, actor);
        if (block != null) replacementBlocks.put(proposal.id(), block);
      }
    }
    model.addAttribute("replacementBlocks", replacementBlocks);
    model.addAttribute(
        "progress",
        PetProgress.detail(
            detail,
            pets.progressFacts(id, actor),
            actor,
            reschedulingForTask,
            changes,
            refusalsForTask,
            replacementBlocks));
    if (model.getAttribute("workflowSource") instanceof WorkflowNotices.Source source) {
      if (source.matches("pet:application:")) {
        model.addAttribute("workflowProcessed", detail.task().state() != PetTypes.State.OPEN);
        if (!detail.entries().isEmpty())
          model.addAttribute("workflowReference", "#pet-applications");
      }
      Long refusalId = source.item("pet:refusal:");
      if (refusalId == null) refusalId = source.item("pet:refusal-result:");
      for (var entry : refusalsForTask) {
        if (refusalId != null && entry.id() == refusalId) {
          model.addAttribute("workflowProcessed", entry.decision() != null);
          model.addAttribute("workflowReference", "#dispatch-refusal");
        }
      }
      Long rescheduleId = source.item("PET_RESCHEDULE:");
      for (var entry : reschedulingForTask.history()) {
        if (rescheduleId != null && entry.id() == rescheduleId) {
          model.addAttribute("workflowProcessed", entry.decision() != null);
          model.addAttribute("workflowReference", "#pet-reschedule-" + entry.id());
        }
      }
      if (source.matches("pet:state:" + id + ":LEFT")) {
        model.addAttribute("workflowProcessed", detail.task().state() != PetTypes.State.LEFT);
      }
    }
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
    String focus = (String) model.getAttribute("workflowReference");
    if (actor.role() == com.community.portal.identity.Role.CARER) {
      if (focus == null
          && model.getAttribute("workflowSource") instanceof WorkflowNotices.Source source) {
        Long accepted = source.item("pet:accepted:");
        if (accepted != null
            && detail.entries().stream().anyMatch(entry -> entry.application().id() == accepted)) {
          focus = "#pet-my-application";
          model.addAttribute("workflowReference", focus);
          model.addAttribute("workflowProcessed", true);
        } else if (source.matches("pet:state:" + id + ":VERIFIED")) {
          focus = "#pet-visit";
          model.addAttribute("workflowReference", focus);
          model.addAttribute("workflowProcessed", true);
        }
      }
    }
    model.addAttribute("petFocus", focus);
    String selectedTab = PetDetailTab.select(tab, focus);
    if (actor.role() == com.community.portal.identity.Role.CARER && "applications".equals(selectedTab)) {
      selectedTab = "basic";
    }
    model.addAttribute("petTab", selectedTab);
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

  record ScheduleWarning(String message) {}

  @GetMapping("/staff/carer/pets/{id}/apply-check")
  @org.springframework.web.bind.annotation.ResponseBody
  ScheduleWarning applyCheck(
      @PathVariable long id,
      @RequestParam java.time.LocalTime startTime,
      @ModelAttribute("currentActor") Actor actor) {
    return warning(() -> pets.applicationWarning(id, startTime, actor));
  }

  @GetMapping({"/resident/pets/{id}/reschedule-check", "/staff/carer/pets/{id}/reschedule-check"})
  @org.springframework.web.bind.annotation.ResponseBody
  ScheduleWarning changeCheck(
      @PathVariable long id,
      PetRescheduling.Form form,
      @ModelAttribute("currentActor") Actor actor) {
    return warning(() -> rescheduling.warning(id, form, actor));
  }

  private static ScheduleWarning warning(java.util.function.Supplier<String> check) {
    try {
      return new ScheduleWarning(check.get());
    } catch (org.springframework.web.server.ResponseStatusException failure) {
      int code = failure.getStatusCode().value();
      if (code != 400 && code != 409) throw failure;
      return new ScheduleWarning(failure.getReason());
    }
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

  @PostMapping("/resident/pets/{id}/applications/{candidate}/decline")
  String decline(
      @PathVariable long id,
      @PathVariable long candidate,
      @ModelAttribute("currentActor") Actor actor) {
    pets.decline(id, candidate, actor);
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
  String pendingRefusals(
      @RequestParam(defaultValue = "false") boolean pending,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    model.addAttribute(
        "refs",
        refusals.managed(actor).stream()
            .filter(entry -> !pending || entry.decision() == null)
            .toList());
    return "pet/refusals-admin";
  }

  @GetMapping("/admin/pet-refusals/{id}")
  String refusalDetail(
      @PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    var entry = refusals.managedEntry(id, actor);
    model.addAttribute("entry", entry);
    model.addAttribute(
        "progress", PetProgress.administrative(pets.progressFacts(entry.taskId(), actor), entry));
    model.addAttribute("workflowProcessed", entry.decision() != null);
    return "pet/refusal-admin-detail";
  }

  @PostMapping("/admin/pet-refusals/{id}")
  String reviewRefusal(
      @PathVariable long id,
      @RequestParam PetRefusals.Decision decision,
      @RequestParam String note,
      @RequestParam(defaultValue = "false") boolean detailView,
      @ModelAttribute("currentActor") Actor actor,
      org.springframework.web.servlet.mvc.support.RedirectAttributes redirect) {
    refusals.recordDecision(id, decision, note, actor);
    redirect.addFlashAttribute("notice", "拒绝派单申请的处理结果已登记。");
    if (detailView) return "redirect:/admin/pet-refusals/" + id;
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
  String reviews(
      @RequestParam(defaultValue = "false") boolean pending,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    model.addAttribute(
        "residentRequests",
        dossier.managedResidentVerifications(actor).stream()
            .filter(req -> !pending || "PENDING".equals(req.status()))
            .toList());
    model.addAttribute(
        "audits",
        dossier.managed(actor).stream()
            .filter(qualification -> !pending || "PENDING".equals(qualification.status()))
            .map(
                qualification ->
                    new Audit(
                        qualification,
                        dossier.reviews(qualification.accountId(), qualification.petType(), actor)))
            .toList());
    return "pet/qualification-admin";
  }

  @PostMapping("/admin/pet-qualifications/resident-requests/{id}")
  String reviewResidentRequest(
      @PathVariable long id,
      @RequestParam PetTypes.QualificationDecision decision,
      @RequestParam(defaultValue = "") String note,
      @ModelAttribute("currentActor") Actor actor,
      org.springframework.web.servlet.mvc.support.RedirectAttributes redirect) {
    dossier.reviewResidentVerification(id, decision, note, actor);
    redirect.addFlashAttribute(
        "notice",
        decision == PetTypes.QualificationDecision.APPROVED ? "已通过居民住户核验申请。" : "已驳回居民住户核验申请。");
    return "redirect:/admin/pet-qualifications";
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
