package com.community.portal.health;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class HealthCareTest {
  @Test
  void evaluatesBloodPressureRanges() {
    assertEquals(HealthCare.StatusLevel.LOW, HealthCare.evaluateBloodPressure(85, 58));
    assertEquals(HealthCare.StatusLevel.NORMAL, HealthCare.evaluateBloodPressure(116, 76));
    assertEquals(HealthCare.StatusLevel.ELEVATED, HealthCare.evaluateBloodPressure(128, 78));
    assertEquals(HealthCare.StatusLevel.HIGH, HealthCare.evaluateBloodPressure(146, 92));
    assertEquals(HealthCare.StatusLevel.VERY_HIGH, HealthCare.evaluateBloodPressure(166, 96));
    assertEquals(HealthCare.StatusLevel.VERY_HIGH, HealthCare.evaluateBloodPressure(145, 102));
  }

  @Test
  void evaluatesBloodGlucoseRangesAcrossTimings() {
    assertEquals(
        HealthCare.StatusLevel.LOW,
        HealthCare.evaluateBloodGlucose(new BigDecimal("3.6"), HealthCare.GlucoseTiming.FASTING));
    assertEquals(
        HealthCare.StatusLevel.NORMAL,
        HealthCare.evaluateBloodGlucose(new BigDecimal("5.6"), HealthCare.GlucoseTiming.FASTING));
    assertEquals(
        HealthCare.StatusLevel.ELEVATED,
        HealthCare.evaluateBloodGlucose(new BigDecimal("6.5"), HealthCare.GlucoseTiming.FASTING));
    assertEquals(
        HealthCare.StatusLevel.HIGH,
        HealthCare.evaluateBloodGlucose(new BigDecimal("8.2"), HealthCare.GlucoseTiming.FASTING));
    assertEquals(
        HealthCare.StatusLevel.VERY_HIGH,
        HealthCare.evaluateBloodGlucose(new BigDecimal("11.4"), HealthCare.GlucoseTiming.FASTING));

    assertEquals(
        HealthCare.StatusLevel.NORMAL,
        HealthCare.evaluateBloodGlucose(new BigDecimal("7.4"), HealthCare.GlucoseTiming.POST_MEAL));
    assertEquals(
        HealthCare.StatusLevel.HIGH,
        HealthCare.evaluateBloodGlucose(new BigDecimal("9.5"), HealthCare.GlucoseTiming.POST_MEAL));
    assertEquals(
        HealthCare.StatusLevel.VERY_HIGH,
        HealthCare.evaluateBloodGlucose(new BigDecimal("12.0"), HealthCare.GlucoseTiming.POST_MEAL));
  }
}
