package com.community.portal.recurring;

import com.community.portal.household.FamilyPermission.Action;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.meal.MealCheckout;
import com.community.portal.meal.MealMode;
import com.community.portal.pet.PetTypes;
import com.community.portal.recurring.PlanTypes.Business;
import com.community.portal.recurring.PlanTypes.ChangeForm;
import com.community.portal.recurring.PlanTypes.Form;
import com.community.portal.recurring.PlanTypes.PetSetup;
import jakarta.servlet.http.HttpSession;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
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

@Controller
class RecurringController {
  private static final String DRAFT = "recurring-plan-change";
  private final RecurringPlans plans;
  private final PlanRepository repository;
  private final MealCheckout meals;

  RecurringController(RecurringPlans plans, PlanRepository repository, MealCheckout meals) {
    this.plans = plans;
    this.repository = repository;
    this.meals = meals;
  }

  @GetMapping("/resident/plans")
  String list(@ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("plans", repository.plans(actor));
    return "recurring/list";
  }

  @GetMapping("/resident/plans/new")
  String createForm(
      @RequestParam Business business, @ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute(
        "targets", repository.targets(actor).stream().filter(t -> t.kind() == business).toList());
    model.addAttribute("business", business);
    return form(business, actor, model);
  }

  @PostMapping("/resident/plans")
  String create(
      Form form,
      @RequestParam Map<String, String> fields,
      @ModelAttribute("currentActor") Actor actor) {
    return redirect(plans.create(form, quantities(fields), actor));
  }

  @GetMapping("/resident/plans/{id}")
  String detail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("detail", plans.detail(id, actor));
    model.addAttribute("today", plans.today());
    model.addAttribute("until", plans.today().plusDays(plans.days() - 1));
    return "recurring/detail";
  }

  @GetMapping("/resident/plans/{id}/edit")
  String edit(@PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    var plan = repository.plan(id, actor, false);
    if (!repository.can(plan.itemId(), Action.RESCHEDULE, actor, false)) {
      throw new AccessDeniedException("当前账号无权修改后续计划。");
    }
    var version = repository.versions(id).getFirst();
    model.addAttribute("plan", plan);
    model.addAttribute("business", plan.kind());
    model.addAttribute("version", version);
    if (plan.kind() == Business.MEAL) {
      model.addAttribute("meal", plans.read(version, MealCheckout.PlanSetup.class));
    } else {
      model.addAttribute("pet", plans.read(version, PetSetup.class));
      model.addAttribute(
          "hidePrivate", !repository.can(plan.itemId(), Action.CONFIRM, actor, false));
    }
    return form(plan.kind(), actor, model);
  }

  @PostMapping("/resident/plans/{id}/preview")
  String preview(
      @PathVariable long id,
      Form form,
      @RequestParam Map<String, String> fields,
      @ModelAttribute("currentActor") Actor actor,
      Model model,
      HttpSession session) {
    var draft = plans.preview(id, form, quantities(fields), actor);
    session.setAttribute(DRAFT, draft);
    model.addAttribute("draft", draft);
    return "recurring/preview";
  }

  @PostMapping("/resident/plans/{id}/revise")
  String revise(
      @PathVariable long id,
      @RequestParam UUID token,
      HttpSession session,
      @ModelAttribute("currentActor") Actor actor) {
    if (!(session.getAttribute(DRAFT) instanceof RecurringPlans.Draft draft)
        || draft.planId() != id
        || !draft.token().equals(token)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "预览已失效，请重新预览。");
    }
    plans.revise(draft, actor);
    session.removeAttribute(DRAFT);
    return redirect(id);
  }

  @PostMapping("/resident/plans/{id}/generate")
  String generate(
      @PathVariable long id,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
      @ModelAttribute("currentActor") Actor actor) {
    plans.generate(id, date, actor);
    return redirect(id);
  }

  @PostMapping("/resident/plans/{id}/days/{date}/change")
  String change(
      @PathVariable long id,
      @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
      ChangeForm change,
      @ModelAttribute("currentActor") Actor actor) {
    plans.change(id, date, change, actor);
    return redirect(id);
  }

  @GetMapping({"/staff/restaurant/plan-changes", "/staff/carer/plan-changes"})
  String staffQueue(
      @RequestParam(required = false) Long mealOrderId,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    model.addAttribute(
        "requests",
        repository.staffChanges(actor).stream()
            .filter(entry -> mealOrderId == null || mealOrderId.equals(entry.mealOrderId()))
            .toList());
    model.addAttribute("mealOrderId", mealOrderId);
    model.addAttribute("queue", queue(actor));
    return "recurring/staff";
  }

  @PostMapping({"/staff/restaurant/plan-changes/{id}", "/staff/carer/plan-changes/{id}"})
  String decide(
      @PathVariable long id,
      @RequestParam boolean approve,
      @RequestParam(required = false) Long mealOrderId,
      @ModelAttribute("currentActor") Actor actor) {
    plans.decide(id, approve, actor);
    return "redirect:"
        + queue(actor)
        + (mealOrderId != null && actor.role() == Role.RESTAURANT
            ? "?mealOrderId=" + mealOrderId
            : "");
  }

  private String form(Business business, Actor actor, Model model) {
    model.addAttribute("today", plans.today());
    model.addAttribute("weekdays", DayOfWeek.values());
    model.addAttribute("weekdayLabels", new String[] {"周一", "周二", "周三", "周四", "周五", "周六", "周日"});
    if (business == Business.MEAL) {
      var options = meals.planOptions(actor);
      Map<Long, String> restaurants = new LinkedHashMap<>();
      options.forEach(
          option -> restaurants.putIfAbsent(option.restaurantId(), option.restaurantName()));
      model.addAttribute("restaurants", restaurants);
      model.addAttribute("options", options);
      model.addAttribute("modes", MealMode.values());
    } else {
      model.addAttribute("petKinds", PetTypes.Kind.values());
      model.addAttribute("items", PetTypes.Item.values());
      model.addAttribute("feeBases", PetTypes.FeeBasis.values());
    }
    return "recurring/form";
  }

  private static Map<Long, Integer> quantities(Map<String, String> fields) {
    Map<Long, Integer> result = new LinkedHashMap<>();
    try {
      fields.forEach(
          (name, value) -> {
            if (name.startsWith("qty-") && !value.isBlank() && !value.equals("0")) {
              result.put(Long.parseLong(name.substring(4)), Integer.parseInt(value));
            }
          });
    } catch (NumberFormatException failure) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "菜品数量无效。");
    }
    return result;
  }

  private static String queue(Actor actor) {
    return actor.role().getPath() + "/plan-changes";
  }

  private static String redirect(long id) {
    return "redirect:/resident/plans/" + id;
  }
}
