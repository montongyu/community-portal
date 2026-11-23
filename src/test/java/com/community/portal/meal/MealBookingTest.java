package com.community.portal.meal;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import org.junit.jupiter.api.Test;

class MealBookingTest {
  @Test
  void immediateAndScheduledUseDifferentWindowBoundaries() {
    var day = LocalDate.of(2031, 5, 5);
    var slot = new MealCatalog.Slot(1, day, LocalTime.of(12, 0), LocalTime.of(13, 0), true);
    var start = LocalDateTime.of(day, slot.startTime());

    assertThat(slot.bookable(start.minusSeconds(1))).isTrue();
    assertThat(slot.serving(start.minusSeconds(1))).isFalse();
    assertThat(slot.bookable(start)).isFalse();
    assertThat(slot.serving(start)).isTrue();
    assertThat(slot.serving(start.plusHours(1))).isFalse();
    assertThat(new MealCatalog.Slot(2, day, slot.startTime(), slot.endTime(), false).serving(start))
        .isFalse();
  }

  @Test
  void bookingKindUsesExistingFulfillmentTransitions() {
    assertThat(MealStatus.READY.next(MealBooking.PICKUP_IMMEDIATE.mode))
        .isEqualTo(MealStatus.ARRIVED);
    assertThat(MealStatus.READY.next(MealBooking.DELIVERY_SCHEDULED.mode))
        .isEqualTo(MealStatus.PICKED_UP);
  }
}
