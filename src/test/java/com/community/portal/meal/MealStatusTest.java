package com.community.portal.meal;

import static org.assertj.core.api.Assertions.assertThat;

import com.community.portal.identity.Role;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class MealStatusTest {
  @Test
  void restaurantArrivalCompletesDineIn() {
    assertThat(labels(MealMode.DINE_IN)).containsExactly("已预约", "餐厅已接单", "制作中", "制作完成／待到店", "到店确认");
    assertThat(MealStatus.ARRIVED.operator).isEqualTo(Role.RESTAURANT);
    assertThat(MealStatus.ARRIVED.next(MealMode.DINE_IN)).isNull();
    assertThat(MealStatus.DINED.next(MealMode.DINE_IN)).isNull();
  }

  @Test
  void deliverySeparatesCourierDeliveryAndResidentConfirmation() {
    assertThat(labels(MealMode.DELIVERY))
        .containsExactly("已预约", "餐厅已接单", "制作中", "制作完成", "配送员已取餐", "配送中", "已送达", "用户确认");
    assertThat(MealStatus.DELIVERED.operator).isEqualTo(Role.COURIER);
    assertThat(MealStatus.CONFIRMED.operator).isEqualTo(Role.RESIDENT);
  }

  @Test
  void onlyOpenFutureSlotsAcceptBookings() {
    LocalDate day = LocalDate.of(2026, 11, 20);
    LocalTime lunch = LocalTime.of(11, 30);
    var open = new MealCatalog.Slot(1, day, lunch, LocalTime.NOON, true);
    var closed = new MealCatalog.Slot(2, day, lunch, LocalTime.NOON, false);
    assertThat(open.bookable(day.atTime(11, 29))).isTrue();
    assertThat(open.bookable(day.atTime(lunch))).isFalse();
    assertThat(closed.bookable(day.atTime(11, 29))).isFalse();
  }

  private List<String> labels(MealMode mode) {
    List<String> labels = new ArrayList<>();
    for (var status = MealStatus.RESERVED; status != null; status = status.next(mode)) {
      labels.add(status.labelFor(mode));
    }
    return labels;
  }
}
