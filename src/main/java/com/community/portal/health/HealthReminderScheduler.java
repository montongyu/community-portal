package com.community.portal.health;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class HealthReminderScheduler {
  private static final Logger log = LoggerFactory.getLogger(HealthReminderScheduler.class);
  private final HealthCare health;

  HealthReminderScheduler(HealthCare health) {
    this.health = health;
  }

  @Scheduled(fixedDelay = 300_000L, initialDelay = 60_000L)
  void scanMedicationReminders() {
    try {
      health.dispatchDueReminders();
    } catch (RuntimeException failure) {
      log.warn("Failed to dispatch medication reminders", failure);
    }
  }
}
