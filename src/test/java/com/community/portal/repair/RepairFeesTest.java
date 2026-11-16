package com.community.portal.repair;

import static com.community.portal.repair.RepairFees.Decision.APPROVED;
import static com.community.portal.repair.RepairFees.Decision.REJECTED;
import static com.community.portal.repair.RepairFees.Kind.CHECK;
import static com.community.portal.repair.RepairFees.Kind.EXTRA;
import static com.community.portal.repair.RepairFees.Kind.ONSITE;
import static com.community.portal.repair.RepairFees.Kind.PUBLIC;
import static com.community.portal.repair.RepairFees.Kind.WATER;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class RepairFeesTest {
  @Test
  void drainageChecksOnsiteAndAdditionalFeesInOrder() {
    var category = RepairCategory.PRIVATE_DRAINAGE;
    assertThat(RepairFees.nextQuote(category, List.of(quote(CHECK, null)))).isNull();
    assertThat(RepairFees.nextQuote(category, List.of(quote(CHECK, APPROVED)))).isEqualTo(ONSITE);
    var confirmed = List.of(quote(CHECK, APPROVED), quote(ONSITE, APPROVED));
    assertThat(RepairFees.ready(category, confirmed)).isTrue();
    assertThat(RepairFees.nextQuote(category, confirmed)).isEqualTo(EXTRA);
    assertThat(
            RepairFees.ready(
                category,
                List.of(quote(CHECK, APPROVED), quote(ONSITE, APPROVED), quote(EXTRA, null))))
        .isFalse();
  }

  @Test
  void waterRequiresApprovalAndUnpricedPublicRepairStillWorks() {
    assertThat(RepairFees.ready(RepairCategory.WATER_DELIVERY, List.of(quote(WATER, REJECTED))))
        .isFalse();
    assertThat(RepairFees.ready(RepairCategory.WATER_DELIVERY, List.of(quote(WATER, APPROVED))))
        .isTrue();
    assertThat(RepairFees.ready(RepairCategory.DRAINAGE, List.of())).isTrue();
    assertThat(RepairFees.ready(RepairCategory.DRAINAGE, List.of(quote(PUBLIC, null)))).isFalse();
  }

  private RepairFees.Quote quote(RepairFees.Kind kind, RepairFees.Decision decision) {
    return new RepairFees.Quote(1, 1, kind, BigDecimal.ONE, "", null, null, decision, null, null);
  }
}
