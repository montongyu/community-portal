package com.community.portal.health;

import com.community.portal.calendar.CalendarEntry;
import com.community.portal.calendar.CalendarMonth;
import com.community.portal.calendar.CalendarSource;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.PortalView;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class HealthCare implements CalendarSource {
  private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("MM-dd");
  private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

  public enum VitalKind {
    BLOOD_PRESSURE("血压"),
    BLOOD_GLUCOSE("血糖");

    public final String label;

    VitalKind(String label) {
      this.label = label;
    }
  }

  public enum GlucoseTiming {
    FASTING("空腹"),
    POST_MEAL("餐后2小时"),
    RANDOM("随机");

    public final String label;

    GlucoseTiming(String label) {
      this.label = label;
    }
  }

  public enum StatusLevel {
    NORMAL("正常"),
    ELEVATED("正常高值"),
    HIGH("偏高"),
    VERY_HIGH("明显偏高"),
    LOW("偏低");

    public final String label;

    StatusLevel(String label) {
      this.label = label;
    }
  }

  public enum MealTiming {
    BEFORE_MEAL("餐前服用"),
    AFTER_MEAL("餐后服用"),
    BEDTIME("睡前服用"),
    ANYTIME("随时服用");

    public final String label;

    MealTiming(String label) {
      this.label = label;
    }
  }

  public record MemberOption(Long itemId, long ownerAccountId, String label, Long householdId) {}

  public record VitalLog(
      long id,
      VitalKind kind,
      Integer systolic,
      Integer diastolic,
      Integer heartRate,
      BigDecimal glucoseMmol,
      GlucoseTiming glucoseTiming,
      StatusLevel level,
      String note,
      OffsetDateTime measuredAt,
      String summaryText,
      String adviceText) {}

  public record ChartPoint(String label, Double value1, Double value2, String level) {}

  public record MedicationPlan(
      long id,
      Long memberItemId,
      long ownerAccountId,
      String medicineName,
      String dosage,
      MealTiming mealTiming,
      String remindTime,
      LocalDate startDate,
      LocalDate endDate,
      boolean active,
      String note) {}

  public record DoseItem(
      long planId,
      String medicineName,
      String dosage,
      MealTiming mealTiming,
      String periodLabel,
      String remindTime,
      String note,
      boolean taken,
      OffsetDateTime takenAt) {}

  public record Board(
      List<MemberOption> members,
      Long selectedMemberId,
      String selectedMemberName,
      List<DoseItem> todayDoses,
      int takenToday,
      int totalToday,
      int adherenceTaken7d,
      int adherenceTotal7d,
      VitalLog latestBp,
      VitalLog latestGlucose,
      List<ChartPoint> bpSeries,
      List<ChartPoint> glucoseSeries,
      List<VitalLog> vitals,
      List<MedicationPlan> plans) {}

  public record PlanForm(
      Long memberItemId,
      String medicineName,
      String dosage,
      MealTiming mealTiming,
      String remindTime,
      LocalDate endDate,
      String note) {}

  private record TargetMember(
      Long itemId, long ownerAccountId, String displayName, Long householdId) {}

  private final JdbcClient jdbc;
  private final ZoneId portalZone;

  HealthCare(JdbcClient jdbc, ZoneId portalZone) {
    this.jdbc = jdbc;
    this.portalZone = portalZone;
  }

  public static StatusLevel evaluateBloodPressure(int systolic, int diastolic) {
    if (systolic < 90 || diastolic < 60) {
      return StatusLevel.LOW;
    }
    if (systolic >= 160 || diastolic >= 100) {
      return StatusLevel.VERY_HIGH;
    }
    if (systolic >= 140 || diastolic >= 90) {
      return StatusLevel.HIGH;
    }
    if (systolic >= 120 || diastolic >= 80) {
      return StatusLevel.ELEVATED;
    }
    return StatusLevel.NORMAL;
  }

  public static StatusLevel evaluateBloodGlucose(BigDecimal mmol, GlucoseTiming timing) {
    if (mmol.compareTo(new BigDecimal("3.9")) < 0) {
      return StatusLevel.LOW;
    }
    if (timing == GlucoseTiming.FASTING) {
      if (mmol.compareTo(new BigDecimal("6.1")) <= 0) {
        return StatusLevel.NORMAL;
      }
      if (mmol.compareTo(new BigDecimal("6.9")) <= 0) {
        return StatusLevel.ELEVATED;
      }
      if (mmol.compareTo(new BigDecimal("11.1")) < 0) {
        return StatusLevel.HIGH;
      }
      return StatusLevel.VERY_HIGH;
    }
    if (mmol.compareTo(new BigDecimal("7.8")) < 0) {
      return StatusLevel.NORMAL;
    }
    if (mmol.compareTo(new BigDecimal("11.1")) < 0) {
      return StatusLevel.HIGH;
    }
    return StatusLevel.VERY_HIGH;
  }

  public static String adviceFor(VitalKind kind, StatusLevel level) {
    if (kind == VitalKind.BLOOD_PRESSURE) {
      return switch (level) {
        case NORMAL -> "本次血压在参考范围内，请保持规律作息与按时用药。";
        case ELEVATED -> "血压处于正常高值，建议清淡饮食、注意休息后适时复测。";
        case HIGH -> "血压偏高，建议静坐休息 15 分钟后复测，并按医嘱按时服药。";
        case VERY_HIGH -> "血压明显偏高，请立即静坐休息并联系家属，必要时及时就医。";
        case LOW -> "血压偏低，起身请放慢动作防止头晕，如有不适请及时联系家属或就医。";
      };
    }
    return switch (level) {
      case LOW -> "血糖偏低，请注意低血糖风险，可适当补充糖分并及时告知家属。";
      case NORMAL -> "本次血糖在参考范围内，请继续保持均衡饮食。";
      case ELEVATED -> "空腹血糖处于偏高边缘，建议控制精制主食并加强监测。";
      case HIGH -> "血糖偏高，建议注意饮食搭配并在两小时后或次日空腹复测。";
      case VERY_HIGH -> "血糖明显偏高，已同步提醒家人关注，如有口渴乏力等不适请及时就医。";
    };
  }

  @Transactional(readOnly = true)
  public Board board(Actor actor, Long memberItemId) {
    actor.requireRole(Role.RESIDENT);
    List<MemberOption> members = accessibleMembers(actor);
    TargetMember target = resolveTarget(actor, memberItemId, members);
    LocalDate today = LocalDate.now(portalZone);

    List<MedicationPlan> allPlans = loadPlansForTarget(actor.communityId(), target);
    List<MedicationPlan> activeToday =
        allPlans.stream().filter(p -> isDueOn(p, today)).toList();

    Map<Long, OffsetDateTime> todayTaken = loadDoseDates(activeToday, today, today).getOrDefault(today, Map.of());
    List<DoseItem> todayDoses =
        activeToday.stream()
            .sorted(Comparator.comparing(MedicationPlan::remindTime).thenComparingLong(MedicationPlan::id))
            .map(
                p ->
                    new DoseItem(
                        p.id(),
                        p.medicineName(),
                        p.dosage(),
                        p.mealTiming(),
                        periodLabel(p.remindTime(), p.mealTiming()),
                        p.remindTime(),
                        p.note(),
                        todayTaken.containsKey(p.id()),
                        todayTaken.get(p.id())))
            .toList();
    int takenToday = (int) todayDoses.stream().filter(DoseItem::taken).count();

    int total7d = 0;
    int taken7d = 0;
    if (!allPlans.isEmpty()) {
      LocalDate weekStart = today.minusDays(6);
      Map<LocalDate, Map<Long, OffsetDateTime>> weekLogs = loadDoseDates(allPlans, weekStart, today);
      for (LocalDate day = weekStart; !day.isAfter(today); day = day.plusDays(1)) {
        final LocalDate cursor = day;
        Map<Long, OffsetDateTime> dayLog = weekLogs.getOrDefault(cursor, Map.of());
        for (MedicationPlan plan : allPlans) {
          if (plan.active() && isDueOn(plan, cursor)) {
            total7d++;
            if (dayLog.containsKey(plan.id())) {
              taken7d++;
            }
          }
        }
      }
    }

    List<VitalLog> vitals = loadVitalsForTarget(actor.communityId(), target, 30);
    VitalLog latestBp =
        vitals.stream().filter(v -> v.kind() == VitalKind.BLOOD_PRESSURE).findFirst().orElse(null);
    VitalLog latestGlucose =
        vitals.stream().filter(v -> v.kind() == VitalKind.BLOOD_GLUCOSE).findFirst().orElse(null);

    List<ChartPoint> bpSeries =
        vitals.stream()
            .filter(v -> v.kind() == VitalKind.BLOOD_PRESSURE)
            .limit(14)
            .sorted(Comparator.comparing(VitalLog::measuredAt).thenComparingLong(VitalLog::id))
            .map(
                v ->
                    new ChartPoint(
                        SHORT_DATE.format(v.measuredAt().atZoneSameInstant(portalZone)),
                        v.systolic().doubleValue(),
                        v.diastolic().doubleValue(),
                        v.level().name()))
            .toList();
    List<ChartPoint> glucoseSeries =
        vitals.stream()
            .filter(v -> v.kind() == VitalKind.BLOOD_GLUCOSE)
            .limit(14)
            .sorted(Comparator.comparing(VitalLog::measuredAt).thenComparingLong(VitalLog::id))
            .map(
                v ->
                    new ChartPoint(
                        SHORT_DATE.format(v.measuredAt().atZoneSameInstant(portalZone)),
                        v.glucoseMmol().doubleValue(),
                        null,
                        v.level().name()))
            .toList();

    return new Board(
        members,
        target.itemId(),
        target.displayName(),
        todayDoses,
        takenToday,
        todayDoses.size(),
        taken7d,
        total7d,
        latestBp,
        latestGlucose,
        bpSeries,
        glucoseSeries,
        vitals,
        allPlans);
  }

  @Transactional
  public VitalLog recordBloodPressure(
      Long memberItemId, int systolic, int diastolic, Integer heartRate, String note, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (systolic < 40 || systolic > 260 || diastolic < 30 || diastolic > 180 || systolic <= diastolic) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "请核对收缩压（40–260）与舒张压（30–180），且高压须大于低压。");
    }
    if (heartRate != null && (heartRate < 30 || heartRate > 220)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "心率数值需在 30 至 220 次/分之间。");
    }
    TargetMember target = resolveTarget(actor, memberItemId, accessibleMembers(actor));
    StatusLevel level = evaluateBloodPressure(systolic, diastolic);
    String cleanNote = note == null ? "" : note.strip();
    if (cleanNote.length() > 300) {
      cleanNote = cleanNote.substring(0, 300);
    }
    OffsetDateTime now = OffsetDateTime.now(portalZone);
    long id =
        jdbc.sql(
                """
                INSERT INTO health_vital_log
                  (community_id, member_item_id, owner_account_id, recorder_account_id, kind,
                   systolic, diastolic, heart_rate, status_level, note, measured_at)
                VALUES (:community, :memberItemId, :owner, :recorder, 'BLOOD_PRESSURE',
                        :sys, :dia, :hr, :level, :note, :measured)
                RETURNING id
                """)
            .param("community", actor.communityId())
            .param("memberItemId", target.itemId())
            .param("owner", target.ownerAccountId())
            .param("recorder", actor.accountId())
            .param("sys", systolic)
            .param("dia", diastolic)
            .param("hr", heartRate)
            .param("level", level.name())
            .param("note", cleanNote)
            .param("measured", now)
            .query(Long.class)
            .single();

    if (level == StatusLevel.VERY_HIGH || level == StatusLevel.LOW) {
      notifyHouseholdMembers(
          actor.communityId(),
          target,
          actor.accountId(),
          "health:bp:" + id,
          target.displayName() + " 刚记录一次" + level.label + "血压（" + systolic + "/" + diastolic + " mmHg），请关注",
          "/resident/health?tab=vitals");
    }
    return new VitalLog(
        id,
        VitalKind.BLOOD_PRESSURE,
        systolic,
        diastolic,
        heartRate,
        null,
        GlucoseTiming.FASTING,
        level,
        cleanNote,
        now,
        systolic + "/" + diastolic + " mmHg" + (heartRate == null ? "" : " · 心率 " + heartRate),
        adviceFor(VitalKind.BLOOD_PRESSURE, level));
  }

  @Transactional
  public VitalLog recordBloodGlucose(
      Long memberItemId, BigDecimal rawMmol, GlucoseTiming timing, String note, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (rawMmol == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写血糖数值。");
    }
    BigDecimal mmol = rawMmol.setScale(1, RoundingMode.HALF_UP);
    if (mmol.compareTo(new BigDecimal("1.0")) < 0 || mmol.compareTo(new BigDecimal("35.0")) > 0) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "血糖数值需在 1.0 至 35.0 mmol/L 之间。");
    }
    GlucoseTiming effectiveTiming = timing == null ? GlucoseTiming.FASTING : timing;
    TargetMember target = resolveTarget(actor, memberItemId, accessibleMembers(actor));
    StatusLevel level = evaluateBloodGlucose(mmol, effectiveTiming);
    String cleanNote = note == null ? "" : note.strip();
    if (cleanNote.length() > 300) {
      cleanNote = cleanNote.substring(0, 300);
    }
    OffsetDateTime now = OffsetDateTime.now(portalZone);
    long id =
        jdbc.sql(
                """
                INSERT INTO health_vital_log
                  (community_id, member_item_id, owner_account_id, recorder_account_id, kind,
                   glucose_mmol, glucose_timing, status_level, note, measured_at)
                VALUES (:community, :memberItemId, :owner, :recorder, 'BLOOD_GLUCOSE',
                        :mmol, :timing, :level, :note, :measured)
                RETURNING id
                """)
            .param("community", actor.communityId())
            .param("memberItemId", target.itemId())
            .param("owner", target.ownerAccountId())
            .param("recorder", actor.accountId())
            .param("mmol", mmol)
            .param("timing", effectiveTiming.name())
            .param("level", level.name())
            .param("note", cleanNote)
            .param("measured", now)
            .query(Long.class)
            .single();

    if (level == StatusLevel.VERY_HIGH || level == StatusLevel.LOW) {
      notifyHouseholdMembers(
          actor.communityId(),
          target,
          actor.accountId(),
          "health:glucose:" + id,
          target.displayName()
              + " 刚记录一次"
              + level.label
              + "血糖（"
              + effectiveTiming.label
              + " "
              + mmol
              + " mmol/L），请关注",
          "/resident/health?tab=vitals");
    }
    return new VitalLog(
        id,
        VitalKind.BLOOD_GLUCOSE,
        null,
        null,
        null,
        mmol,
        effectiveTiming,
        level,
        cleanNote,
        now,
        effectiveTiming.label + " " + mmol + " mmol/L",
        adviceFor(VitalKind.BLOOD_GLUCOSE, level));
  }

  @Transactional
  public long createPlan(PlanForm form, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (form.medicineName() == null || form.medicineName().isBlank() || form.medicineName().strip().length() > 80) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写药品名称（不超过 80 字）。");
    }
    if (form.dosage() == null || form.dosage().isBlank() || form.dosage().strip().length() > 60) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写每次用量（例如：1片）。");
    }
    String timeStr = normalizeTime(form.remindTime());
    LocalDate today = LocalDate.now(portalZone);
    if (form.endDate() != null && form.endDate().isBefore(today)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "结束日期不能早于今天。");
    }
    TargetMember target = resolveTarget(actor, form.memberItemId(), accessibleMembers(actor));
    MealTiming timing = form.mealTiming() == null ? MealTiming.AFTER_MEAL : form.mealTiming();
    String note = form.note() == null ? "" : form.note().strip();
    if (note.length() > 200) {
      note = note.substring(0, 200);
    }
    return jdbc.sql(
            """
            INSERT INTO medication_plan
              (community_id, member_item_id, owner_account_id, created_by, medicine_name,
               dosage, meal_timing, remind_time, start_date, end_date, note)
            VALUES (:community, :memberItemId, :owner, :creator, :med, :dosage, :timing,
                    :remind, :startDate, :endDate, :note)
            RETURNING id
            """)
        .param("community", actor.communityId())
        .param("memberItemId", target.itemId())
        .param("owner", target.ownerAccountId())
        .param("creator", actor.accountId())
        .param("med", form.medicineName().strip())
        .param("dosage", form.dosage().strip())
        .param("timing", timing.name())
        .param("remind", timeStr)
        .param("startDate", today)
        .param("endDate", form.endDate())
        .param("note", note)
        .query(Long.class)
        .single();
  }

  @Transactional
  public void togglePlan(long planId, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    MedicationPlan plan = requireAccessiblePlan(planId, actor);
    jdbc.sql("UPDATE medication_plan SET active = :active WHERE id = :id AND community_id = :community")
        .param("active", !plan.active())
        .param("id", planId)
        .param("community", actor.communityId())
        .update();
  }

  @Transactional
  public void deletePlan(long planId, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    requireAccessiblePlan(planId, actor);
    jdbc.sql("DELETE FROM medication_plan WHERE id = :id AND community_id = :community")
        .param("id", planId)
        .param("community", actor.communityId())
        .update();
  }

  @Transactional
  public void markDose(long planId, boolean taken, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    requireAccessiblePlan(planId, actor);
    LocalDate today = LocalDate.now(portalZone);
    if (taken) {
      jdbc.sql(
              """
              INSERT INTO medication_dose_log (community_id, plan_id, dose_date, status, taken_at, marked_by)
              VALUES (:community, :plan, :day, 'TAKEN', clock_timestamp(), :actor)
              ON CONFLICT (plan_id, dose_date) DO UPDATE
                SET status = 'TAKEN', taken_at = clock_timestamp(), marked_by = EXCLUDED.marked_by
              """)
          .param("community", actor.communityId())
          .param("plan", planId)
          .param("day", today)
          .param("actor", actor.accountId())
          .update();
    } else {
      jdbc.sql("DELETE FROM medication_dose_log WHERE plan_id = :plan AND dose_date = :day AND community_id = :community")
          .param("plan", planId)
          .param("day", today)
          .param("community", actor.communityId())
          .update();
    }
  }

  @Transactional(readOnly = true)
  public long pendingDoseCountToday(Actor actor) {
    actor.requireRole(Role.RESIDENT);
    LocalDate today = LocalDate.now(portalZone);
    TargetMember self = new TargetMember(null, actor.accountId(), actor.displayName(), null);
    List<MedicationPlan> activeToday =
        loadPlansForTarget(actor.communityId(), self).stream()
            .filter(p -> isDueOn(p, today))
            .toList();
    if (activeToday.isEmpty()) {
      return 0L;
    }
    Map<Long, OffsetDateTime> taken =
        loadDoseDates(activeToday, today, today).getOrDefault(today, Map.of());
    return activeToday.stream().filter(p -> !taken.containsKey(p.id())).count();
  }

  @Override
  @Transactional(readOnly = true)
  public List<CalendarEntry> calendarEntries(CalendarMonth month, Actor resident) {
    resident.requireRole(Role.RESIDENT);
    LocalDate today = LocalDate.now(portalZone);
    LocalDate horizonEnd = today.plusDays(6);
    LocalDate rangeStart =
        month.firstDay().isAfter(today) ? month.firstDay() : today;
    LocalDate monthLast = month.month().atEndOfMonth();
    LocalDate rangeEnd = monthLast.isBefore(horizonEnd) ? monthLast : horizonEnd;
    if (rangeStart.isAfter(rangeEnd)) {
      return List.of();
    }

    TargetMember self = new TargetMember(null, resident.accountId(), resident.displayName(), null);
    List<MedicationPlan> plans =
        loadPlansForTarget(resident.communityId(), self).stream()
            .filter(MedicationPlan::active)
            .toList();
    if (plans.isEmpty()) {
      return List.of();
    }

    Map<Long, OffsetDateTime> todayLogs =
        loadDoseDates(plans, today, today).getOrDefault(today, Map.of());
    CalendarEntry.Subject subject = new CalendarEntry.Subject("health-self", "健康与用药");
    List<CalendarEntry> entries = new ArrayList<>();
    for (LocalDate day = rangeStart; !day.isAfter(rangeEnd); day = day.plusDays(1)) {
      for (MedicationPlan plan : plans) {
        if (!isDueOn(plan, day)) {
          continue;
        }
        LocalTime remind = LocalTime.parse(plan.remindTime());
        LocalDateTime starts = LocalDateTime.of(day, remind);
        boolean isToday = day.equals(today);
        boolean taken = isToday && todayLogs.containsKey(plan.id());
        entries.add(
            new CalendarEntry(
                CalendarEntry.Category.HEALTH,
                plan.id(),
                plan.medicineName() + " · " + plan.dosage(),
                subject,
                isToday ? (taken ? "已服药" : "待服药") : "用药计划",
                taken ? PortalView.Tone.DONE : PortalView.Tone.PENDING,
                plan.mealTiming().label,
                starts,
                starts.plusMinutes(15)));
      }
    }
    return entries;
  }

  @Transactional
  public void dispatchDueReminders() {
    LocalDate today = LocalDate.now(portalZone);
    LocalTime now = LocalTime.now(portalZone);
    record DuePlan(
        long id,
        long communityId,
        Long memberItemId,
        long ownerAccountId,
        String medicineName,
        String dosage,
        String remindTime,
        String ownerName) {}
    List<DuePlan> pendingPlans =
        jdbc.sql(
                """
                SELECT p.id, p.community_id, p.member_item_id, p.owner_account_id,
                  p.medicine_name, p.dosage, p.remind_time,
                  COALESCE(hi.name, a.display_name) AS owner_name
                FROM medication_plan p
                JOIN portal_account a ON a.id = p.owner_account_id
                LEFT JOIN household_item hi ON hi.id = p.member_item_id
                WHERE p.active = true
                  AND p.start_date <= :today
                  AND (p.end_date IS NULL OR p.end_date >= :today)
                  AND NOT EXISTS (
                    SELECT 1 FROM medication_dose_log d
                    WHERE d.plan_id = p.id AND d.dose_date = :today AND d.status = 'TAKEN'
                  )
                """)
            .param("today", today)
            .query(
                (rs, rowNum) ->
                    new DuePlan(
                        rs.getLong("id"),
                        rs.getLong("community_id"),
                        rs.getObject("member_item_id", Long.class),
                        rs.getLong("owner_account_id"),
                        rs.getString("medicine_name"),
                        rs.getString("dosage"),
                        rs.getString("remind_time"),
                        rs.getString("owner_name")))
            .list();

    for (DuePlan plan : pendingPlans) {
      LocalTime remindAt;
      try {
        remindAt = LocalTime.parse(plan.remindTime());
      } catch (DateTimeParseException ignored) {
        continue;
      }
      if (!now.isBefore(remindAt)) {
        sendNotify(
            plan.communityId(),
            "health:med:due:" + plan.id() + ":" + today,
            "服药时间到：" + plan.medicineName() + "（" + plan.dosage() + "），请记得按时服用",
            "/resident/health?tab=today",
            plan.ownerAccountId());
      }
      if (!now.isBefore(remindAt.plusMinutes(60))) {
        Long householdId = resolveHouseholdId(plan.communityId(), plan.memberItemId(), plan.ownerAccountId());
        if (householdId != null) {
          TargetMember target =
              new TargetMember(plan.memberItemId(), plan.ownerAccountId(), plan.ownerName(), householdId);
          notifyHouseholdMembers(
              plan.communityId(),
              target,
              plan.ownerAccountId(),
              "health:med:missed:" + plan.id() + ":" + today,
              "关怀提醒：" + plan.ownerName() + " 今日 " + plan.remindTime() + "「" + plan.medicineName() + "」尚未标记服用",
              "/resident/health?tab=today");
        }
      }
    }
  }

  public List<MemberOption> accessibleMembers(Actor actor) {
    actor.requireRole(Role.RESIDENT);
    List<MemberOption> out = new ArrayList<>();
    out.add(new MemberOption(null, actor.accountId(), "我本人（" + actor.displayName() + "）", null));
    List<MemberOption> family =
        jdbc.sql(
                """
                SELECT DISTINCT hi.id AS item_id,
                  COALESCE(hi.member_account_id, h.owner_account_id) AS owner_id,
                  hi.name, h.id AS household_id
                FROM household_item hi
                JOIN household h ON h.id = hi.household_id
                WHERE h.community_id = :community
                  AND hi.kind = 'MEMBER'
                  AND (hi.member_account_id IS NULL OR hi.member_account_id <> :account)
                  AND (
                    h.owner_account_id = :account
                    OR EXISTS (
                      SELECT 1 FROM household_link hl
                      WHERE hl.household_id = h.id AND hl.account_id = :account
                    )
                  )
                ORDER BY hi.id
                """)
            .param("community", actor.communityId())
            .param("account", actor.accountId())
            .query(
                (rs, rowNum) ->
                    new MemberOption(
                        rs.getLong("item_id"),
                        rs.getLong("owner_id"),
                        rs.getString("name"),
                        rs.getLong("household_id")))
            .list();
    out.addAll(family);
    return out;
  }

  private TargetMember resolveTarget(
      Actor actor, Long memberItemId, List<MemberOption> members) {
    if (memberItemId == null) {
      return new TargetMember(null, actor.accountId(), actor.displayName(), null);
    }
    return members.stream()
        .filter(m -> memberItemId.equals(m.itemId()))
        .findFirst()
        .map(m -> new TargetMember(m.itemId(), m.ownerAccountId(), m.label(), m.householdId()))
        .orElseThrow(() -> new AccessDeniedException("无权查看或记录该家庭成员的健康数据。"));
  }

  private MedicationPlan requireAccessiblePlan(long planId, Actor actor) {
    MedicationPlan plan =
        jdbc.sql(
                """
                SELECT id, member_item_id, owner_account_id, medicine_name, dosage, meal_timing,
                  remind_time, start_date, end_date, active, note
                FROM medication_plan
                WHERE id = :id AND community_id = :community
                """)
            .param("id", planId)
            .param("community", actor.communityId())
            .query(this::mapPlan)
            .optional()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "用药计划不存在。"));
    boolean allowed =
        plan.ownerAccountId() == actor.accountId()
            || accessibleMembers(actor).stream()
                .anyMatch(
                    m ->
                        (plan.memberItemId() != null && plan.memberItemId().equals(m.itemId()))
                            || (plan.memberItemId() == null && m.ownerAccountId() == plan.ownerAccountId()));
    if (!allowed) {
      throw new AccessDeniedException("无权操作该用药计划。");
    }
    return plan;
  }

  private List<MedicationPlan> loadPlansForTarget(long communityId, TargetMember target) {
    if (target.itemId() == null) {
      return jdbc.sql(
              """
              SELECT p.id, p.member_item_id, p.owner_account_id, p.medicine_name, p.dosage,
                p.meal_timing, p.remind_time, p.start_date, p.end_date, p.active, p.note
              FROM medication_plan p
              WHERE p.community_id = :community
                AND (
                  (p.member_item_id IS NULL AND p.owner_account_id = :owner)
                  OR p.member_item_id IN (
                    SELECT hi.id FROM household_item hi
                    WHERE hi.member_account_id = :owner
                  )
                )
              ORDER BY p.active DESC, p.remind_time, p.id DESC
              """)
          .param("community", communityId)
          .param("owner", target.ownerAccountId())
          .query(this::mapPlan)
          .list();
    }
    return jdbc.sql(
            """
            SELECT p.id, p.member_item_id, p.owner_account_id, p.medicine_name, p.dosage,
              p.meal_timing, p.remind_time, p.start_date, p.end_date, p.active, p.note
            FROM medication_plan p
            WHERE p.community_id = :community
              AND (
                p.member_item_id = :item
                OR (p.member_item_id IS NULL AND p.owner_account_id = :owner)
              )
            ORDER BY p.active DESC, p.remind_time, p.id DESC
            """)
        .param("community", communityId)
        .param("item", target.itemId())
        .param("owner", target.ownerAccountId())
        .query(this::mapPlan)
        .list();
  }

  private List<VitalLog> loadVitalsForTarget(long communityId, TargetMember target, int limit) {
    if (target.itemId() == null) {
      return jdbc.sql(
              """
              SELECT v.id, v.kind, v.systolic, v.diastolic, v.heart_rate, v.glucose_mmol,
                v.glucose_timing, v.status_level, v.note, v.measured_at
              FROM health_vital_log v
              WHERE v.community_id = :community
                AND (
                  (v.member_item_id IS NULL AND v.owner_account_id = :owner)
                  OR v.member_item_id IN (
                    SELECT hi.id FROM household_item hi
                    WHERE hi.member_account_id = :owner
                  )
                )
              ORDER BY v.measured_at DESC, v.id DESC
              LIMIT :limit
              """)
          .param("community", communityId)
          .param("owner", target.ownerAccountId())
          .param("limit", limit)
          .query(this::mapVital)
          .list();
    }
    return jdbc.sql(
            """
            SELECT v.id, v.kind, v.systolic, v.diastolic, v.heart_rate, v.glucose_mmol,
              v.glucose_timing, v.status_level, v.note, v.measured_at
            FROM health_vital_log v
            WHERE v.community_id = :community
              AND (
                v.member_item_id = :item
                OR (v.member_item_id IS NULL AND v.owner_account_id = :owner)
              )
            ORDER BY v.measured_at DESC, v.id DESC
            LIMIT :limit
            """)
        .param("community", communityId)
        .param("item", target.itemId())
        .param("owner", target.ownerAccountId())
        .param("limit", limit)
        .query(this::mapVital)
        .list();
  }

  private Map<LocalDate, Map<Long, OffsetDateTime>> loadDoseDates(
      List<MedicationPlan> plans, LocalDate from, LocalDate to) {
    if (plans.isEmpty()) {
      return Map.of();
    }
    List<Long> ids = plans.stream().map(MedicationPlan::id).toList();
    Map<LocalDate, Map<Long, OffsetDateTime>> byDate = new HashMap<>();
    jdbc.sql(
            """
            SELECT plan_id, dose_date, taken_at
            FROM medication_dose_log
            WHERE plan_id IN (:ids)
              AND dose_date >= :from AND dose_date <= :to
              AND status = 'TAKEN'
            """)
        .param("ids", ids)
        .param("from", from)
        .param("to", to)
        .query(
            (rs, rowNum) -> {
              LocalDate d = rs.getObject("dose_date", LocalDate.class);
              long pid = rs.getLong("plan_id");
              OffsetDateTime takenAt = rs.getObject("taken_at", OffsetDateTime.class);
              byDate.computeIfAbsent(d, k -> new HashMap<>()).put(pid, takenAt);
              return pid;
            })
        .list();
    return byDate;
  }

  private void notifyHouseholdMembers(
      long communityId,
      TargetMember target,
      long excludeAccountId,
      String eventKeyPrefix,
      String title,
      String url) {
    Long householdId =
        target.householdId() != null
            ? target.householdId()
            : resolveHouseholdId(communityId, target.itemId(), target.ownerAccountId());
    if (householdId == null) {
      return;
    }
    List<Long> accounts =
        jdbc.sql(
                """
                SELECT owner_account_id AS account_id FROM household WHERE id = :hid
                UNION
                SELECT account_id FROM household_link WHERE household_id = :hid
                """)
            .param("hid", householdId)
            .query(Long.class)
            .list();
    Set<Long> seen = new HashSet<>();
    for (Long recipient : accounts) {
      if (recipient != null && recipient != excludeAccountId && seen.add(recipient)) {
        sendNotify(communityId, eventKeyPrefix + ":" + recipient, title, url, recipient);
      }
    }
  }

  private Long resolveHouseholdId(long communityId, Long memberItemId, long ownerAccountId) {
    if (memberItemId != null) {
      return jdbc.sql("SELECT household_id FROM household_item WHERE id = :id")
          .param("id", memberItemId)
          .query(Long.class)
          .optional()
          .orElse(null);
    }
    return jdbc.sql(
            """
            SELECT h.id FROM household h
            WHERE h.community_id = :community
              AND (
                h.owner_account_id = :account
                OR EXISTS (
                  SELECT 1 FROM household_link hl
                  WHERE hl.household_id = h.id AND hl.account_id = :account
                )
              )
            ORDER BY CASE WHEN h.owner_account_id = :account THEN 0 ELSE 1 END, h.id
            LIMIT 1
            """)
        .param("community", communityId)
        .param("account", ownerAccountId)
        .query(Long.class)
        .optional()
        .orElse(null);
  }

  private void sendNotify(
      long communityId, String key, String title, String url, long accountId) {
    jdbc.sql("SELECT portal_notify(:community, :key, :title, :url, 'RESIDENT', :account)")
        .param("community", communityId)
        .param("key", key)
        .param("title", title)
        .param("url", url)
        .param("account", accountId)
        .query((rs, rowNum) -> 1)
        .list();
  }

  private VitalLog mapVital(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
    VitalKind kind = VitalKind.valueOf(rs.getString("kind"));
    Integer sys = rs.getObject("systolic", Integer.class);
    Integer dia = rs.getObject("diastolic", Integer.class);
    Integer hr = rs.getObject("heart_rate", Integer.class);
    BigDecimal mmol = rs.getBigDecimal("glucose_mmol");
    GlucoseTiming gTiming = GlucoseTiming.valueOf(rs.getString("glucose_timing"));
    StatusLevel level = StatusLevel.valueOf(rs.getString("status_level"));
    String summary =
        kind == VitalKind.BLOOD_PRESSURE
            ? sys + "/" + dia + " mmHg" + (hr == null ? "" : " · 心率 " + hr)
            : gTiming.label + " " + mmol + " mmol/L";
    return new VitalLog(
        rs.getLong("id"),
        kind,
        sys,
        dia,
        hr,
        mmol,
        gTiming,
        level,
        rs.getString("note") == null ? "" : rs.getString("note"),
        rs.getObject("measured_at", OffsetDateTime.class),
        summary,
        adviceFor(kind, level));
  }

  private MedicationPlan mapPlan(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
    return new MedicationPlan(
        rs.getLong("id"),
        rs.getObject("member_item_id", Long.class),
        rs.getLong("owner_account_id"),
        rs.getString("medicine_name"),
        rs.getString("dosage"),
        MealTiming.valueOf(rs.getString("meal_timing")),
        rs.getString("remind_time"),
        rs.getObject("start_date", LocalDate.class),
        rs.getObject("end_date", LocalDate.class),
        rs.getBoolean("active"),
        rs.getString("note") == null ? "" : rs.getString("note"));
  }

  private static boolean isDueOn(MedicationPlan p, LocalDate day) {
    return p.active()
        && !day.isBefore(p.startDate())
        && (p.endDate() == null || !day.isAfter(p.endDate()));
  }

  private static String normalizeTime(String raw) {
    if (raw == null || raw.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请设置每日提醒时间（例如 08:00）。");
    }
    try {
      LocalTime t = LocalTime.parse(raw.strip());
      return String.format("%02d:%02d", t.getHour(), t.getMinute());
    } catch (DateTimeParseException invalid) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "提醒时间格式应为 HH:mm（例如 08:00）。");
    }
  }

  private static String periodLabel(String hhmm, MealTiming timing) {
    if (timing == MealTiming.BEDTIME) {
      return "睡前";
    }
    int hour = Integer.parseInt(hhmm.substring(0, 2));
    if (hour < 11) {
      return "上午";
    }
    if (hour < 14) {
      return "中午";
    }
    if (hour < 19) {
      return "下午";
    }
    return "晚间";
  }

  public String formatDateTime(OffsetDateTime time) {
    return time == null ? "" : DATE_TIME.format(time.atZoneSameInstant(portalZone));
  }
}
