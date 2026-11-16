package com.community.portal.recurring;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.community.portal.recurring.PlanTypes.Version;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class RecurringPlansTest {
  private static final LocalDate MONDAY = LocalDate.parse("2026-11-23");

  @Test
  void repeatsOnlySelectedWeekdaysWithinInclusiveDateRange() {
    Version week = version(1, MONDAY, MONDAY.plusDays(7), DayOfWeek.MONDAY);
    assertTrue(week.includes(MONDAY));
    assertFalse(week.includes(MONDAY.plusDays(1)));
    assertTrue(week.includes(MONDAY.plusDays(7)));
    assertFalse(week.includes(MONDAY.plusDays(14)));
  }

  @Test
  void newerVersionOverridesOnlyFromItsEffectiveDateWithoutResurrectingOlderDates() {
    Version original = version(1, MONDAY, MONDAY.plusDays(20), DayOfWeek.MONDAY);
    Version future = version(2, MONDAY.plusDays(7), MONDAY.plusDays(20), DayOfWeek.WEDNESDAY);
    var revisions = List.of(future, original);
    assertSame(original, RecurringPlans.scheduled(revisions, MONDAY));
    assertNull(RecurringPlans.scheduled(revisions, MONDAY.plusDays(7)));
    assertSame(future, RecurringPlans.scheduled(revisions, MONDAY.plusDays(9)));
  }

  private static Version version(long id, LocalDate effective, LocalDate end, DayOfWeek day) {
    return new Version(
        id,
        effective,
        MONDAY,
        end,
        PlanTypes.bit(day),
        LocalTime.of(11, 30),
        LocalTime.of(12, 30),
        "{}");
  }
}
