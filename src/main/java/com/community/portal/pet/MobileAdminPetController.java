package com.community.portal.pet;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/admin/pets")
public class MobileAdminPetController {
  private static final DateTimeFormatter DATE_TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

  private final PetDossier dossier;
  private final PetRefusals refusals;
  private final ZoneId zone;

  MobileAdminPetController(PetDossier dossier, PetRefusals refusals, ZoneId zone) {
    this.dossier = dossier;
    this.refusals = refusals;
    this.zone = zone;
  }

  record QualificationView(
      long accountId,
      String displayName,
      String username,
      String petType,
      String petTypeLabel,
      String experience,
      String status,
      String submittedAt) {}

  record ResidentVerificationView(
      long id,
      long accountId,
      String displayName,
      String username,
      String phone,
      String households,
      String note,
      String status,
      String submittedAt,
      String reviewer,
      String reviewNote,
      String reviewedAt) {}

  record QualificationList(
      List<QualificationView> entries, List<ResidentVerificationView> residentRequests) {}

  record QualificationDecisionInput(PetTypes.QualificationDecision decision, String note) {}

  record RefusalView(
      long id,
      long taskId,
      String carer,
      String reason,
      String submittedAt,
      String status,
      boolean pending,
      String reviewNote,
      String reviewer) {}

  record RefusalList(List<RefusalView> entries) {}

  record RefusalDecisionInput(PetRefusals.Decision decision, String note) {}

  @GetMapping("/qualifications")
  QualificationList qualifications(@ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    return new QualificationList(
        dossier.managed(actor).stream()
            .map(
                q ->
                    new QualificationView(
                        q.accountId(),
                        q.displayName(),
                        q.username(),
                        q.petType().name(),
                        q.petType().label,
                        q.experience(),
                        q.status(),
                        format(q.submittedAt())))
            .toList(),
        dossier.managedResidentVerifications(actor).stream()
            .map(
                r ->
                    new ResidentVerificationView(
                        r.id(),
                        r.accountId(),
                        r.displayName(),
                        r.username(),
                        r.phone(),
                        r.households(),
                        r.note(),
                        r.status(),
                        format(r.submittedAt()),
                        r.reviewer(),
                        r.reviewNote(),
                        format(r.reviewedAt())))
            .toList());
  }

  @PostMapping("/resident-verifications/{id}")
  QualificationList reviewResidentVerification(
      @PathVariable long id,
      @RequestBody QualificationDecisionInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    if (input == null || input.decision() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择审核结论。");
    }
    dossier.reviewResidentVerification(
        id, input.decision(), input.note() == null ? "" : input.note(), actor);
    return qualifications(actor);
  }

  @PostMapping("/qualifications/{accountId}/{kind}")
  QualificationList reviewQualification(
      @PathVariable long accountId,
      @PathVariable PetTypes.Kind kind,
      @RequestBody QualificationDecisionInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    if (input == null || input.decision() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择审核结论。");
    }
    dossier.review(
        accountId, kind, input.decision(), input.note() == null ? "" : input.note(), actor);
    return qualifications(actor);
  }

  @GetMapping("/refusals")
  RefusalList refusals(@ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    return new RefusalList(
        refusals.managed(actor).stream()
            .map(
                r ->
                    new RefusalView(
                        r.id(),
                        r.taskId(),
                        r.carer(),
                        r.reason(),
                        format(r.submittedAt()),
                        r.status(),
                        r.decision() == null,
                        r.reviewNote(),
                        r.reviewer()))
            .toList());
  }

  @PostMapping("/refusals/{id}")
  RefusalList decideRefusal(
      @PathVariable long id,
      @RequestBody RefusalDecisionInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    if (input == null || input.decision() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择处理结论。");
    }
    refusals.recordDecision(id, input.decision(), input.note() == null ? "" : input.note(), actor);
    return refusals(actor);
  }

  record VerifyResidentInput(String username, String evidence) {}

  @PostMapping("/verify-resident")
  QualificationList verifyResident(
      @RequestBody VerifyResidentInput input, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    dossier.verify(
        input == null || input.username() == null ? "" : input.username(),
        input == null || input.evidence() == null ? "" : input.evidence(),
        actor);
    return qualifications(actor);
  }

  private String format(OffsetDateTime time) {
    return time == null ? "" : time.atZoneSameInstant(zone).format(DATE_TIME);
  }
}
