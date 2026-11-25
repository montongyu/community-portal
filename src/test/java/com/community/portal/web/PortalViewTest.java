package com.community.portal.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.community.portal.web.PortalView.Tone;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class PortalViewTest {
  @Test
  void statusCodesUseBusinessMeaning() {
    assertEquals(Tone.DONE, PortalView.classify("bill", "CONFIRMED"));
    assertEquals(Tone.ACTIVE, PortalView.classify("pet", "CONFIRMED"));
    assertEquals(Tone.PENDING, PortalView.classify("repair", "ACCEPTED"));
    assertEquals(Tone.ACTIVE, PortalView.classify("meal", "ACCEPTED"));
    assertEquals(Tone.CLOSED, PortalView.classify("repair", "MERGED"));
    assertEquals(Tone.NEUTRAL, PortalView.classify("meal", "unused"));
  }

  @Test
  void compactTimeUsesBusinessZoneAndIncludesOtherYears() {
    var formatter = new PortalView(ZoneId.of("Asia/Shanghai"));
    var today = LocalDate.parse("2027-01-02");
    assertEquals("今天01:13", formatter.compact(OffsetDateTime.parse("2027-01-01T17:13:15Z"), today));
    assertEquals("昨天17:13", formatter.compact(OffsetDateTime.parse("2027-01-01T09:13:52Z"), today));
    assertEquals(
        "2026-12-30 17:13", formatter.compact(OffsetDateTime.parse("2026-12-30T09:13:52Z"), today));
    assertEquals(
        "2026-12-30 17:13:52", formatter.full(OffsetDateTime.parse("2026-12-30T09:13:52Z")));
  }

  @Test
  void calendarBackAcceptsOnlyTheCalendarAndKnownFilters() {
    assertEquals(
        "/resident/calendar?month=2027-01&date=2027-01-02&category=MEMO",
        ListContext.calendarBack("/resident/calendar?month=2027-01&date=2027-01-02&category=MEMO"));
    assertNull(ListContext.calendarBack("//example.org/resident/calendar?date=2027-01-02"));
    assertNull(ListContext.calendarBack("/resident/calendar?returnTo=example.org"));
  }
}
