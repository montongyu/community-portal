package com.community.portal.recurring;

import com.community.portal.household.FamilyPermission.Area;
import com.community.portal.meal.MealCheckout.PlanSetup;
import com.community.portal.meal.MealMode;
import com.community.portal.pet.PetCare.PublishForm;
import com.community.portal.pet.PetTypes.FeeBasis;
import com.community.portal.pet.PetTypes.Item;
import com.community.portal.pet.PetTypes.Kind;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;

public final class PlanTypes {
  public enum Business {
    MEAL("社区助餐", Area.MEAL),
    PET("宠物照护", Area.PET_CARE);

    public final String label;
    final Area area;

    Business(String label, Area area) {
      this.label = label;
      this.area = area;
    }
  }

  public enum State {
    PLANNED("待生成"),
    FAILED("生成失败／可重试"),
    GENERATED("已生成"),
    PAUSED("已暂停"),
    CANCELLED("已取消");
    public final String label;

    State(String label) {
      this.label = label;
    }
  }

  public enum ChangeKind {
    PAUSE("暂停本次"),
    CANCEL("取消本次"),
    RESCHEDULE("改约本次");
    public final String label;

    ChangeKind(String label) {
      this.label = label;
    }
  }

  public enum Decision {
    PENDING("待业务确认"),
    APPLIED("已生效"),
    REJECTED("未同意");
    public final String label;

    Decision(String label) {
      this.label = label;
    }
  }

  public record Target(
      long id, long householdId, String householdName, String name, Business kind) {}

  public record Plan(long id, long communityId, long itemId, String name, Business kind) {}

  public record Schedule(LocalDate day, LocalTime start, LocalTime end) {}

  public record Version(
      long id,
      LocalDate effectiveOn,
      LocalDate startsOn,
      LocalDate endsOn,
      int weekdays,
      LocalTime startTime,
      LocalTime endTime,
      String setup) {
    public boolean includes(LocalDate date) {
      return !date.isBefore(startsOn) && !date.isAfter(endsOn) && repeats(date.getDayOfWeek());
    }

    public boolean repeats(DayOfWeek day) {
      return (weekdays & bit(day)) != 0;
    }

    Schedule on(LocalDate date) {
      return new Schedule(date, startTime, endTime);
    }
  }

  public record Occurrence(
      long id,
      long planId,
      LocalDate originalDate,
      LocalDate serviceDate,
      LocalTime startTime,
      LocalTime endTime,
      State state,
      boolean customTime,
      Long mealOrderId,
      Long petTaskId,
      String failure,
      String mealStatus,
      String petState,
      OffsetDateTime agreedStart,
      OffsetDateTime agreedEnd) {
    public Schedule schedule() {
      return new Schedule(serviceDate, startTime, endTime);
    }

    public boolean linked() {
      return mealOrderId != null || petTaskId != null;
    }

    public String href() {
      return mealOrderId != null
          ? "/resident/meals/orders/" + mealOrderId
          : petTaskId != null ? "/resident/pets/" + petTaskId : null;
    }

    public String businessState() {
      if (mealStatus != null) {
        return com.community.portal.meal.MealStatus.valueOf(mealStatus).label;
      }
      return petState == null
          ? null
          : com.community.portal.pet.PetTypes.State.valueOf(petState).label;
    }

    public boolean closed() {
      return state == State.PAUSED || state == State.CANCELLED;
    }
  }

  public record ChangeForm(
      ChangeKind kind,
      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate serviceDate,
      @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) LocalTime startTime,
      @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) LocalTime endTime,
      String reason) {
    Schedule proposed() {
      return new Schedule(serviceDate, startTime, endTime);
    }
  }

  public record Change(
      long id,
      long occurrenceId,
      LocalDate originalDate,
      ChangeKind kind,
      Decision decision,
      LocalDate oldDate,
      LocalTime oldStart,
      LocalTime oldEnd,
      LocalDate newDate,
      LocalTime newStart,
      LocalTime newEnd,
      long requestedBy,
      String reason,
      OffsetDateTime requestedAt,
      OffsetDateTime decidedAt,
      String requesterName,
      String deciderName) {
    ChangeForm form() {
      return new ChangeForm(kind, newDate, newStart, newEnd, reason);
    }
  }

  public record StaffChange(
      long id,
      long planId,
      ChangeKind kind,
      LocalDate oldDate,
      LocalTime oldStart,
      LocalTime oldEnd,
      LocalDate newDate,
      LocalTime newStart,
      LocalTime newEnd,
      String reason,
      Long mealOrderId,
      Long petTaskId) {
    public String href() {
      return mealOrderId != null
          ? "/staff/restaurant/meals/orders/" + mealOrderId
          : "/staff/carer/pets/" + petTaskId;
    }
  }

  public record Form(
      Business business,
      Long itemId,
      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate effectiveOn,
      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startsOn,
      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endsOn,
      List<DayOfWeek> weekdays,
      @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) LocalTime startTime,
      @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) LocalTime endTime,
      Long restaurantId,
      MealMode mode,
      String contactName,
      String contactPhone,
      Kind petType,
      Integer durationMinutes,
      List<Item> items,
      BigDecimal fee,
      FeeBasis feeBasis,
      String careCard,
      String address,
      String contact,
      String handover) {
    PlanSetup meal(Map<Long, Integer> quantities) {
      return new PlanSetup(
          restaurantId == null ? 0 : restaurantId, mode, quantities, contactName, contactPhone);
    }

    PetSetup pet() {
      return new PetSetup(
          petType,
          durationMinutes == null ? 0 : durationMinutes,
          items,
          fee,
          feeBasis,
          careCard,
          address,
          contact,
          handover);
    }
  }

  public record PetSetup(
      Kind petType,
      int durationMinutes,
      List<Item> items,
      BigDecimal fee,
      FeeBasis feeBasis,
      String careCard,
      String address,
      String contact,
      String handover) {
    PublishForm publish(long id, Schedule time) {
      return new PublishForm(
          id,
          petType,
          time.day(),
          time.start(),
          time.end(),
          durationMinutes,
          items,
          fee,
          feeBasis,
          careCard,
          address,
          contact,
          handover);
    }
  }

  public record Day(
      LocalDate date, Schedule schedule, Occurrence occurrence, Change pending, boolean eligible) {}

  public record Detail(
      Plan plan,
      List<Version> versions,
      List<Day> days,
      List<Change> history,
      boolean canCreate,
      boolean canReschedule,
      boolean canCancel) {}

  static int bit(DayOfWeek day) {
    return 1 << (day.getValue() - 1);
  }

  private PlanTypes() {}
}
