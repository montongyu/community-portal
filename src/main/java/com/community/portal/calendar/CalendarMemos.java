package com.community.portal.calendar;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.FormText;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
class CalendarMemos implements CalendarSource {
  private static final CalendarEntry.Subject SELF = new CalendarEntry.Subject("self", "我本人");

  private final JdbcClient jdbc;

  CalendarMemos(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public record Memo(long id, LocalDate date, String title, String body) {}

  @Override
  public List<CalendarEntry> calendarEntries(CalendarMonth month, Actor resident) {
    return forResident(
            """
            SELECT id, memo_date, title FROM calendar_memo
            WHERE account_id = :account AND memo_date >= :start AND memo_date < :end
            """,
            resident)
        .param("start", month.firstDay())
        .param("end", month.nextMonthFirstDay())
        .query(
            (row, index) ->
                new CalendarEntry(
                    CalendarEntry.Category.MEMO,
                    row.getLong("id"),
                    row.getString("title"),
                    SELF,
                    "",
                    "",
                    row.getObject("memo_date", LocalDate.class).atStartOfDay(),
                    null))
        .list();
  }

  Memo get(long id, Actor resident) {
    return forResident(
            "SELECT id, memo_date AS date, title, body FROM calendar_memo WHERE id = :id AND account_id = :account",
            resident)
        .param("id", id)
        .query(Memo.class)
        .optional()
        .orElseThrow(CalendarMemos::notFound);
  }

  long create(LocalDate date, String title, String body, Actor resident) {
    var insert =
        forResident(
            "INSERT INTO calendar_memo (account_id, memo_date, title, body) VALUES (:account, :date, :title, :body) RETURNING id",
            resident);
    return withInput(insert, date, title, body).query(Long.class).single();
  }

  void update(long id, LocalDate date, String title, String body, Actor resident) {
    var update =
        forResident(
                "UPDATE calendar_memo SET memo_date = :date, title = :title, body = :body WHERE id = :id AND account_id = :account",
                resident)
            .param("id", id);
    if (withInput(update, date, title, body).update() == 0) {
      throw notFound();
    }
  }

  LocalDate delete(long id, Actor resident) {
    return forResident(
            "DELETE FROM calendar_memo WHERE id = :id AND account_id = :account RETURNING memo_date",
            resident)
        .param("id", id)
        .query(LocalDate.class)
        .optional()
        .orElseThrow(CalendarMemos::notFound);
  }

  private JdbcClient.StatementSpec forResident(String sql, Actor resident) {
    resident.requireRole(Role.RESIDENT);
    return jdbc.sql(sql).param("account", resident.accountId());
  }

  private static JdbcClient.StatementSpec withInput(
      JdbcClient.StatementSpec query, LocalDate date, String title, String body) {
    return query
        .param("date", validDate(date))
        .param("title", FormText.required(FormText.trimWhitespace(title), "标题", 100))
        .param("body", FormText.optional(body, "内容", 2000));
  }

  static LocalDate validDate(LocalDate date) {
    if (date == null || date.getYear() < 1 || date.getYear() > 9999) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择有效的备忘录日期。");
    }
    return date;
  }

  private static ResponseStatusException notFound() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到备忘录。");
  }
}
