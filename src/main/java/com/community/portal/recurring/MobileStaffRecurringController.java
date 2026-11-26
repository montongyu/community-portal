package com.community.portal.recurring;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/staff/plan-changes")
public class MobileStaffRecurringController {
  private final RecurringPlans plans;
  private final PlanRepository repository;

  MobileStaffRecurringController(RecurringPlans plans, PlanRepository repository) {
    this.plans = plans;
    this.repository = repository;
  }

  record ChangeEntry(
      long id,
      long planId,
      String kind,
      String kindLabel,
      LocalDate oldDate,
      LocalTime oldStart,
      LocalTime oldEnd,
      LocalDate newDate,
      LocalTime newStart,
      LocalTime newEnd,
      String reason,
      Long mealOrderId,
      Long petTaskId) {}

  record ChangeList(List<ChangeEntry> requests) {}

  record DecideInput(boolean approve) {}

  @GetMapping
  ChangeList list(@ModelAttribute("currentActor") Actor actor) {
    requirePlanStaff(actor);
    return load(actor);
  }

  @PostMapping("/{id}")
  ChangeList decide(
      @PathVariable long id,
      @RequestBody DecideInput input,
      @ModelAttribute("currentActor") Actor actor) {
    requirePlanStaff(actor);
    plans.decide(id, input != null && input.approve(), actor);
    return load(actor);
  }

  private void requirePlanStaff(Actor actor) {
    if (actor.role() != Role.RESTAURANT && actor.role() != Role.CARER) {
      throw new AccessDeniedException("仅餐厅或照护者可审核周期计划变更");
    }
  }

  private ChangeList load(Actor actor) {
    var rows =
        repository.staffChanges(actor).stream()
            .map(
                c ->
                    new ChangeEntry(
                        c.id(),
                        c.planId(),
                        c.kind().name(),
                        c.kind().label,
                        c.oldDate(),
                        c.oldStart(),
                        c.oldEnd(),
                        c.newDate(),
                        c.newStart(),
                        c.newEnd(),
                        c.reason(),
                        c.mealOrderId(),
                        c.petTaskId()))
            .toList();
    return new ChangeList(rows);
  }
}
