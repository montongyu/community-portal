package com.community.portal.calendar;

import com.community.portal.calendar.CalendarEntry.Category;
import com.community.portal.calendar.CalendarEntry.Subject;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ResidentCalendar {
  private final List<CalendarSource> sources;

  ResidentCalendar(List<CalendarSource> sources) {
    this.sources = sources;
  }

  public record Filters(Category category, String subject, String status) {
    boolean matches(CalendarEntry entry) {
      return (category == null || category == entry.category())
          && (subject == null || subject.equals(entry.subject().key()))
          && (status == null || status.equals(entry.status()));
    }
  }

  public record CellPreview(String categoryClass, String timeLabel, String title, String tooltip) {}

  public record Day(LocalDate date, boolean inMonth, List<CalendarEntry> entries) {
    public List<CellPreview> previews() {
      if (entries == null || entries.isEmpty()) {
        return List.of();
      }
      List<CellPreview> out = new ArrayList<>();
      List<CalendarEntry> health = new ArrayList<>();
      for (CalendarEntry entry : entries) {
        if (entry.category() == Category.HEALTH) {
          health.add(entry);
        } else {
          out.add(
              new CellPreview(
                  entry.category().name().toLowerCase(),
                  entry.cellTime(),
                  entry.title(),
                  entry.category().label + " · " + entry.cellTime() + " " + entry.title()));
        }
      }
      if (!health.isEmpty()) {
        String tooltip =
            health.stream()
                .map(e -> e.cellTime() + " " + e.title() + "（" + e.status() + "）")
                .collect(Collectors.joining("；"));
        boolean hasTodayStatus =
            health.stream().anyMatch(e -> "已服药".equals(e.status()) || "待服药".equals(e.status()));
        if (hasTodayStatus) {
          long taken = health.stream().filter(e -> "已服药".equals(e.status())).count();
          out.add(new CellPreview("health", "", "用药 " + taken + "/" + health.size(), tooltip));
        } else if (health.size() > 1) {
          out.add(new CellPreview("health", "", "用药 · " + health.size() + " 项", tooltip));
        } else {
          CalendarEntry sole = health.getFirst();
          out.add(new CellPreview("health", sole.cellTime(), sole.title(), tooltip));
        }
      }
      return out;
    }
  }

  public record MonthView(
      List<Day> days,
      List<Category> categories,
      List<Subject> subjects,
      List<String> statuses,
      int count) {}

  @Transactional(readOnly = true)
  public List<CalendarEntry> upcoming(LocalDate today, java.time.ZoneId zone, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    var end = today.plusDays(14);
    var first = java.time.YearMonth.from(today);
    var months = java.util.stream.Stream.of(first, java.time.YearMonth.from(end)).distinct();
    return months
        .flatMap(
            month ->
                sources.stream()
                    .flatMap(
                        source ->
                            source.calendarEntries(new CalendarMonth(month, zone), actor).stream()))
        .filter(entry -> entry.category() != Category.MEMO)
        .filter(
            entry ->
                !entry.startsAt().toLocalDate().isBefore(today)
                    && !entry.startsAt().toLocalDate().isAfter(end))
        .sorted(
            Comparator.comparing(CalendarEntry::startsAt).thenComparing(CalendarEntry::category))
        .limit(8)
        .toList();
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public MonthView load(CalendarMonth month, Filters filters, Actor resident) {
    resident.requireRole(Role.RESIDENT);
    var visible =
        sources.stream()
            .flatMap(source -> source.calendarEntries(month, resident).stream())
            .sorted(
                Comparator.comparing(CalendarEntry::startsAt)
                    .thenComparing(CalendarEntry::category)
                    .thenComparingLong(CalendarEntry::id))
            .toList();
    var filtered = visible.stream().filter(filters::matches).toList();
    var byDay = filtered.stream().collect(Collectors.groupingBy(entry -> entry.dayIn(month)));
    var subjects = new TreeMap<String, Subject>();
    visible.forEach(entry -> subjects.putIfAbsent(entry.subject().key(), entry.subject()));
    var first = month.firstDay();
    var last = month.month().atEndOfMonth();
    var gridStart = first.minusDays(first.getDayOfWeek().getValue() - 1L);
    var gridEnd = last.plusDays(8L - last.getDayOfWeek().getValue());
    var days =
        gridStart
            .datesUntil(gridEnd)
            .map(
                date ->
                    new Day(
                        date,
                        !date.isBefore(first) && !date.isAfter(last),
                        byDay.getOrDefault(date, List.of())))
            .toList();
    return new MonthView(
        days,
        Stream.concat(visible.stream().map(CalendarEntry::category), Stream.of(Category.MEMO))
            .distinct()
            .sorted()
            .toList(),
        subjects.values().stream().sorted(Comparator.comparing(Subject::label)).toList(),
        visible.stream()
            .map(CalendarEntry::status)
            .filter(s -> !s.isEmpty())
            .distinct()
            .sorted()
            .toList(),
        filtered.size());
  }
}
