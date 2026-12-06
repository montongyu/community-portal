package com.community.portal.health;

import com.community.portal.identity.Actor;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
class HealthController {
  private final HealthCare health;
  private final ObjectMapper json;
  private final ZoneId portalZone;

  HealthController(HealthCare health, ObjectMapper json, ZoneId portalZone) {
    this.health = health;
    this.json = json;
    this.portalZone = portalZone;
  }

  record ReminderDoseJson(
      long planId,
      String medicineName,
      String dosage,
      String mealTimingLabel,
      String periodLabel,
      String remindTime,
      String note,
      boolean taken) {}

  record DueRemindersResponse(String today, String serverTime, List<ReminderDoseJson> items) {}

  record DoseToggleJson(boolean ok, long planId, boolean taken, String message) {}

  @GetMapping("/resident/health")
  String board(
      @RequestParam(defaultValue = "today") String tab,
      @RequestParam(required = false) Long member,
      @ModelAttribute("currentActor") Actor actor,
      Model model)
      throws JsonProcessingException {
    String healthTab =
        switch (tab) {
          case "plan", "vitals", "history" -> tab;
          default -> "today";
        };
    var board = health.board(actor, member);
    model.addAttribute("healthTab", healthTab);
    model.addAttribute("board", board);
    model.addAttribute("glucoseTimings", HealthCare.GlucoseTiming.values());
    model.addAttribute("mealTimings", HealthCare.MealTiming.values());
    model.addAttribute("bpSeriesJson", json.writeValueAsString(board.bpSeries()));
    model.addAttribute("glucoseSeriesJson", json.writeValueAsString(board.glucoseSeries()));
    return "health/board";
  }

  @PostMapping("/resident/health/vitals")
  String recordVital(
      @RequestParam(required = false) Long memberItemId,
      @RequestParam HealthCare.VitalKind kind,
      @RequestParam(required = false) Integer systolic,
      @RequestParam(required = false) Integer diastolic,
      @RequestParam(required = false) Integer heartRate,
      @RequestParam(required = false) BigDecimal glucoseMmol,
      @RequestParam(required = false) HealthCare.GlucoseTiming glucoseTiming,
      @RequestParam(required = false) String note,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    HealthCare.VitalLog saved;
    if (kind == HealthCare.VitalKind.BLOOD_PRESSURE) {
      if (systolic == null || diastolic == null) {
        throw new org.springframework.web.server.ResponseStatusException(
            org.springframework.http.HttpStatus.BAD_REQUEST, "请填写收缩压和舒张压。");
      }
      saved = health.recordBloodPressure(memberItemId, systolic, diastolic, heartRate, note, actor);
    } else {
      saved = health.recordBloodGlucose(memberItemId, glucoseMmol, glucoseTiming, note, actor);
    }
    redirect.addFlashAttribute(
        "operationSaved",
        "已记录" + kind.label + "（" + saved.level().label + "）：" + saved.adviceText());
    return "redirect:/resident/health?tab=vitals" + memberSuffix(memberItemId);
  }

  @PostMapping("/resident/health/medications")
  String addPlan(
      @RequestParam(required = false) Long memberItemId,
      @RequestParam String medicineName,
      @RequestParam String dosage,
      @RequestParam(required = false) HealthCare.MealTiming mealTiming,
      @RequestParam String remindTime,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
      @RequestParam(required = false) String note,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    health.createPlan(
        new HealthCare.PlanForm(
            memberItemId, medicineName, dosage, mealTiming, remindTime, endDate, note),
        actor);
    redirect.addFlashAttribute("operationSaved", "已添加每日服药提醒计划。");
    return "redirect:/resident/health?tab=plan" + memberSuffix(memberItemId);
  }

  @PostMapping("/resident/health/medications/{id}/toggle-active")
  String togglePlan(
      @PathVariable long id,
      @RequestParam(required = false) Long memberItemId,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    health.togglePlan(id, actor);
    redirect.addFlashAttribute("operationSaved", "已更新用药计划状态。");
    return "redirect:/resident/health?tab=plan" + memberSuffix(memberItemId);
  }

  @PostMapping("/resident/health/medications/{id}/delete")
  String deletePlan(
      @PathVariable long id,
      @RequestParam(required = false) Long memberItemId,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    health.deletePlan(id, actor);
    redirect.addFlashAttribute("operationSaved", "已删除该用药计划。");
    return "redirect:/resident/health?tab=plan" + memberSuffix(memberItemId);
  }

  @PostMapping("/resident/health/medications/{id}/dose")
  String markDose(
      @PathVariable long id,
      @RequestParam(defaultValue = "true") boolean taken,
      @RequestParam(required = false) Long memberItemId,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    health.markDose(id, taken, actor);
    redirect.addFlashAttribute("operationSaved", taken ? "已标记今日服药完成。" : "已撤销今日服药打卡。");
    return "redirect:/resident/health?tab=today" + memberSuffix(memberItemId);
  }

  @GetMapping("/resident/health/due-reminders")
  @ResponseBody
  DueRemindersResponse dueReminders(@ModelAttribute("currentActor") Actor actor) {
    var board = health.board(actor, null);
    var items =
        board.todayDoses().stream()
            .map(
                d ->
                    new ReminderDoseJson(
                        d.planId(),
                        d.medicineName(),
                        d.dosage(),
                        d.mealTiming().label,
                        d.periodLabel(),
                        d.remindTime(),
                        d.note(),
                        d.taken()))
            .toList();
    return new DueRemindersResponse(
        LocalDate.now(portalZone).toString(),
        LocalTime.now(portalZone).format(DateTimeFormatter.ofPattern("HH:mm")),
        items);
  }

  @PostMapping("/resident/health/medications/{id}/dose-json")
  @ResponseBody
  DoseToggleJson markDoseJson(
      @PathVariable long id,
      @RequestParam(defaultValue = "true") boolean taken,
      @ModelAttribute("currentActor") Actor actor) {
    health.markDose(id, taken, actor);
    String msg = taken ? "已标记今日服药完成。" : "已撤销今日服药打卡。";
    return new DoseToggleJson(true, id, taken, msg);
  }

  private static String memberSuffix(Long memberItemId) {
    return memberItemId == null ? "" : "&member=" + memberItemId;
  }
}
