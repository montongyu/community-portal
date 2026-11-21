package com.community.portal.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.community.portal.calendar.CalendarEntry.Category;
import com.community.portal.calendar.CalendarEntry.Subject;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;

class ResidentCalendarTest {
  private static final ZoneId ZONE = ZoneId.of("Asia/Singapore");
  private static final CalendarMonth JANUARY = new CalendarMonth(YearMonth.of(2027, 1), ZONE);
  private static final Actor RESIDENT =
      new Actor(1, 1, "居民", 1, "社区", Role.RESIDENT, "LIGHT", null, "initial");

  @Test
  void monthBoundariesUsePortalTimeZone() {
    assertEquals(OffsetDateTime.parse("2027-01-01T00:00+08:00"), JANUARY.startsAt());
    assertEquals(OffsetDateTime.parse("2027-02-01T00:00+08:00"), JANUARY.endsAt());
  }

  @Test
  void overlappingEntryAppearsOnceOnFirstInMonthDay() {
    var entry =
        new CalendarEntry(
            Category.REPAIR,
            1,
            "送桶装水",
            new Subject("self", "我本人"),
            "已派单",
            "",
            LocalDateTime.parse("2026-12-31T23:30"),
            LocalDateTime.parse("2027-01-01T00:30"));
    var bill =
        new CalendarEntry(
            Category.BILL,
            1,
            "水费截止",
            new Subject("utility-1", "样例户号"),
            "待反馈",
            "",
            LocalDateTime.parse("2027-01-31T00:00"),
            null);
    var calendar = new ResidentCalendar(List.of((month, resident) -> List.of(entry, bill)));
    var filtered =
        calendar.load(
            JANUARY, new ResidentCalendar.Filters(Category.REPAIR, "self", "已派单"), RESIDENT);

    assertEquals(List.of(Category.REPAIR, Category.BILL, Category.MEMO), filtered.categories());
    assertEquals(1, filtered.count());
    var populatedDays = filtered.days().stream().filter(day -> !day.entries().isEmpty()).toList();
    assertEquals(1, populatedDays.size());
    assertEquals(LocalDate.of(2027, 1, 1), populatedDays.getFirst().date());
    assertEquals(List.of(entry), populatedDays.getFirst().entries());
    assertEquals("12-31 23:30 至 01-01 00:30", entry.timeLabel());
    assertEquals("全天", bill.timeLabel());
  }

  @Test
  void memoFilterKeepsAllDatesVisibleEvenWhenEmpty() {
    var memo =
        new CalendarEntry(
            Category.MEMO,
            1,
            "个人备忘",
            new Subject("self", "我本人"),
            "",
            "",
            LocalDateTime.parse("2027-01-31T00:00"),
            null);
    var calendar = new ResidentCalendar(List.of((month, resident) -> List.of(memo)));
    var visible =
        calendar.load(JANUARY, new ResidentCalendar.Filters(Category.MEMO, null, null), RESIDENT);
    var empty =
        calendar.load(
            JANUARY, new ResidentCalendar.Filters(Category.MEMO, "utility-1", null), RESIDENT);

    assertEquals(1, visible.count());
    assertEquals(List.of(), visible.statuses());
    assertEquals(0, empty.count());
    assertEquals(List.of(Category.MEMO), empty.categories());
    assertEquals(31, empty.days().stream().filter(ResidentCalendar.Day::inMonth).count());
    assertEquals(0, empty.days().size() % 7);
  }
}
