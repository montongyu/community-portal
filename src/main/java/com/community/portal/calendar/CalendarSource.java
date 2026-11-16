package com.community.portal.calendar;

import com.community.portal.identity.Actor;
import java.util.List;

public interface CalendarSource {
  List<CalendarEntry> calendarEntries(CalendarMonth month, Actor resident);
}
