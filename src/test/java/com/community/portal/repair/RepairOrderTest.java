package com.community.portal.repair;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class RepairOrderTest {
  private final Instant opened = Instant.parse("2026-11-16T02:00:00Z");
  private final RepairOrder order = new RepairOrder(1, 3, 8L, "LIGHTING", "", "楼道灯熄灭", opened);

  @Test
  void followsSubmissionThroughInspection() {
    assertThat(order.getStatus()).isEqualTo(RepairStatus.SUBMITTED);
    order.moveTo(RepairStatus.ACCEPTED, opened.plusSeconds(1));
    order.assignTo(5, opened.plusSeconds(2));
    order.moveTo(RepairStatus.AWAITING_INSPECTION, opened.plusSeconds(3));
    order.moveTo(RepairStatus.COMPLETED, opened.plusSeconds(4));

    assertThat(order.getAssigneeAccountId()).isEqualTo(5L);
    assertThat(order.getStatus()).isEqualTo(RepairStatus.COMPLETED);
    assertThat(order.getUpdatedAt()).isEqualTo(opened.plusSeconds(4));
  }

  @Test
  void cannotSkipAcceptanceOrReplaceAssignmentByResubmitting() {
    assertThatThrownBy(() -> order.assignTo(5, opened))
        .isInstanceOfSatisfying(
            ResponseStatusException.class,
            error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    assertThat(order.getAssigneeAccountId()).isNull();
    order.moveTo(RepairStatus.ACCEPTED, opened);
    order.assignTo(5, opened);
    assertThatThrownBy(() -> order.assignTo(6, opened)).isInstanceOf(ResponseStatusException.class);
    assertThat(order.getAssigneeAccountId()).isEqualTo(5L);
  }
}
