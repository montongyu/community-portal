package com.community.portal.health;

import com.community.portal.identity.Actor;
import com.community.portal.identity.SecurityConfig;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/health")
public class MobileHealthController {
  private final HealthCare health;

  MobileHealthController(HealthCare health) {
    this.health = health;
  }

  record Option(String id, String label) {}

  record MemberView(Long itemId, String label) {}

  record DoseView(
      long planId,
      String medicineName,
      String dosage,
      String mealTiming,
      String mealTimingLabel,
      String periodLabel,
      String remindTime,
      String note,
      boolean taken,
      String takenAt) {}

  record VitalView(
      long id,
      String kind,
      String kindLabel,
      Integer systolic,
      Integer diastolic,
      Integer heartRate,
      BigDecimal glucoseMmol,
      String glucoseTimingLabel,
      String level,
      String levelLabel,
      String summary,
      String advice,
      String note,
      String measuredAt) {}

  record PlanView(
      long id,
      String medicineName,
      String dosage,
      String mealTimingLabel,
      String remindTime,
      String endDate,
      boolean active,
      String note) {}

  record BoardView(
      List<MemberView> members,
      Long selectedMemberId,
      String selectedMemberName,
      int takenToday,
      int totalToday,
      int adherenceTaken7d,
      int adherenceTotal7d,
      VitalView latestBp,
      VitalView latestGlucose,
      List<HealthCare.ChartPoint> bpSeries,
      List<HealthCare.ChartPoint> glucoseSeries,
      List<DoseView> todayDoses,
      List<VitalView> vitals,
      List<PlanView> plans,
      List<Option> glucoseTimings,
      List<Option> mealTimings,
      String message) {}

  record VitalInput(
      Long memberItemId,
      String kind,
      Integer systolic,
      Integer diastolic,
      Integer heartRate,
      BigDecimal glucoseMmol,
      String glucoseTiming,
      String note) {}

  record PlanInput(
      Long memberItemId,
      String medicineName,
      String dosage,
      String mealTiming,
      String remindTime,
      String endDate,
      String note) {}

  record DoseInput(Long memberItemId, Boolean taken) {}

  @GetMapping
  BoardView board(
      @RequestParam(required = false) Long member, @ModelAttribute("currentActor") Actor actor) {
    return toView(health.board(actor, member), null);
  }

  @PostMapping("/vitals")
  BoardView recordVital(
      @RequestBody(required = false) VitalInput input, @ModelAttribute("currentActor") Actor actor) {
    if (input == null || input.kind() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择记录类型并填写数值。");
    }
    HealthCare.VitalKind kind;
    try {
      kind = HealthCare.VitalKind.valueOf(input.kind().strip().toUpperCase());
    } catch (IllegalArgumentException invalid) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "体征类型无效。");
    }
    HealthCare.VitalLog saved;
    if (kind == HealthCare.VitalKind.BLOOD_PRESSURE) {
      if (input.systolic() == null || input.diastolic() == null) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写收缩压和舒张压。");
      }
      saved =
          health.recordBloodPressure(
              input.memberItemId(),
              input.systolic(),
              input.diastolic(),
              input.heartRate(),
              input.note(),
              actor);
    } else {
      HealthCare.GlucoseTiming timing = HealthCare.GlucoseTiming.FASTING;
      if (input.glucoseTiming() != null && !input.glucoseTiming().isBlank()) {
        try {
          timing = HealthCare.GlucoseTiming.valueOf(input.glucoseTiming().strip().toUpperCase());
        } catch (IllegalArgumentException invalid) {
          throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "血糖测量时段无效。");
        }
      }
      saved =
          health.recordBloodGlucose(
              input.memberItemId(), input.glucoseMmol(), timing, input.note(), actor);
    }
    return toView(
        health.board(actor, input.memberItemId()),
        "已记录（" + saved.level().label + "）：" + saved.adviceText());
  }

  @PostMapping("/medications")
  BoardView createPlan(
      @RequestBody(required = false) PlanInput input, @ModelAttribute("currentActor") Actor actor) {
    if (input == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写用药计划信息。");
    }
    HealthCare.MealTiming timing = HealthCare.MealTiming.AFTER_MEAL;
    if (input.mealTiming() != null && !input.mealTiming().isBlank()) {
      try {
        timing = HealthCare.MealTiming.valueOf(input.mealTiming().strip().toUpperCase());
      } catch (IllegalArgumentException invalid) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "服用时段无效。");
      }
    }
    LocalDate endDate = null;
    if (input.endDate() != null && !input.endDate().isBlank()) {
      try {
        endDate = LocalDate.parse(input.endDate().strip());
      } catch (DateTimeParseException invalid) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "结束日期格式不正确。");
      }
    }
    health.createPlan(
        new HealthCare.PlanForm(
            input.memberItemId(),
            input.medicineName(),
            input.dosage(),
            timing,
            input.remindTime(),
            endDate,
            input.note()),
        actor);
    return toView(health.board(actor, input.memberItemId()), "已添加每日服药提醒计划。");
  }

  @PostMapping("/medications/{id}/toggle-active")
  BoardView togglePlan(
      @PathVariable long id,
      @RequestParam(required = false) Long member,
      @ModelAttribute("currentActor") Actor actor) {
    health.togglePlan(id, actor);
    return toView(health.board(actor, member), "已更新用药计划状态。");
  }

  @PostMapping("/medications/{id}/delete")
  BoardView deletePlan(
      @PathVariable long id,
      @RequestParam(required = false) Long member,
      @ModelAttribute("currentActor") Actor actor) {
    health.deletePlan(id, actor);
    return toView(health.board(actor, member), "已删除该用药计划。");
  }

  @PostMapping("/medications/{id}/dose")
  BoardView markDose(
      @PathVariable long id,
      @RequestBody(required = false) DoseInput input,
      @ModelAttribute("currentActor") Actor actor) {
    boolean taken = input == null || input.taken() == null || input.taken();
    Long member = input == null ? null : input.memberItemId();
    health.markDose(id, taken, actor);
    return toView(
        health.board(actor, member), taken ? "已标记今日服药完成。" : "已撤销今日服药打卡。");
  }

  private BoardView toView(HealthCare.Board b, String message) {
    return new BoardView(
        b.members().stream().map(m -> new MemberView(m.itemId(), m.label())).toList(),
        b.selectedMemberId(),
        b.selectedMemberName(),
        b.takenToday(),
        b.totalToday(),
        b.adherenceTaken7d(),
        b.adherenceTotal7d(),
        b.latestBp() == null ? null : toVital(b.latestBp()),
        b.latestGlucose() == null ? null : toVital(b.latestGlucose()),
        b.bpSeries(),
        b.glucoseSeries(),
        b.todayDoses().stream()
            .map(
                d ->
                    new DoseView(
                        d.planId(),
                        d.medicineName(),
                        d.dosage(),
                        d.mealTiming().name(),
                        d.mealTiming().label,
                        d.periodLabel(),
                        d.remindTime(),
                        d.note(),
                        d.taken(),
                        health.formatDateTime(d.takenAt())))
            .toList(),
        b.vitals().stream().map(this::toVital).toList(),
        b.plans().stream()
            .map(
                p ->
                    new PlanView(
                        p.id(),
                        p.medicineName(),
                        p.dosage(),
                        p.mealTiming().label,
                        p.remindTime(),
                        p.endDate() == null ? "" : p.endDate().toString(),
                        p.active(),
                        p.note()))
            .toList(),
        Stream.of(HealthCare.GlucoseTiming.values())
            .map(t -> new Option(t.name(), t.label))
            .toList(),
        Stream.of(HealthCare.MealTiming.values())
            .map(t -> new Option(t.name(), t.label))
            .toList(),
        message);
  }

  private VitalView toVital(HealthCare.VitalLog v) {
    return new VitalView(
        v.id(),
        v.kind().name(),
        v.kind().label,
        v.systolic(),
        v.diastolic(),
        v.heartRate(),
        v.glucoseMmol(),
        v.glucoseTiming().label,
        v.level().name(),
        v.level().label,
        v.summaryText(),
        v.adviceText(),
        v.note(),
        health.formatDateTime(v.measuredAt()));
  }
}
