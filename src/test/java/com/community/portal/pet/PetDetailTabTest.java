package com.community.portal.pet;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PetDetailTabTest {
  @Test
  void defaultsToCareAndKeepsAnExplicitValidTab() {
    assertThat(PetDetailTab.select(null, null)).isEqualTo("care");
    assertThat(PetDetailTab.select("missing", null)).isEqualTo("care");
    assertThat(PetDetailTab.select("visit", "#pet-reschedule-3")).isEqualTo("visit");
  }

  @Test
  void routesAuthorizedNotificationAnchorsToTheMatchingPanel() {
    assertThat(PetDetailTab.select(null, "#pet-applications")).isEqualTo("applications");
    assertThat(PetDetailTab.select(null, "#pet-reschedule-3")).isEqualTo("reschedule");
    assertThat(PetDetailTab.select(null, "#dispatch-refusal")).isEqualTo("refusal");
    assertThat(PetDetailTab.select(null, "#pet-visit")).isEqualTo("visit");
  }
}
