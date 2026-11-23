package com.community.portal.web;

import java.time.LocalDate;
import java.util.List;
import java.util.function.Function;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.server.ResponseStatusException;

public final class BusinessList {
  private BusinessList() {}

  public enum Sort {
    DEFAULT,
    NEWEST,
    OLDEST
  }

  public record Option(String value, String label) {}

  public record Request(
      String q,
      String state,
      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
      Sort sort,
      Integer page,
      Integer size) {
    public Request {
      q = q == null ? "" : q.strip();
      state = state == null ? "" : state.strip();
      sort = sort == null ? Sort.DEFAULT : sort;
      page = page == null ? 1 : Math.max(1, page);
      size = size == null ? 20 : Math.max(1, Math.min(100, size));
    }
  }

  public record Fields(
      String text,
      String date,
      String dateLabel,
      String state,
      List<Option> states,
      String todo,
      String defaultOrder,
      String searchHint) {}

  public record Page<T>(
      List<T> entries,
      long total,
      long matches,
      Long pending,
      int page,
      int size,
      int lastPage,
      Request request,
      Fields fields) {
    public boolean hasPrevious() {
      return page > 1;
    }

    public boolean hasNext() {
      return page < lastPage;
    }
  }

  private record Counts(long total, long matches, long pending) {}

  // Only callers' fixed SQL expressions reach here. All submitted values are bound parameters.
  public static <T> Page<T> read(
      Function<String, JdbcClient.StatementSpec> query,
      String scoped,
      String additionalFilter,
      Fields fields,
      Request request,
      Class<T> rowType) {
    FormText.optional(request.q(), "关键词", 100);
    if (request.from() != null && request.to() != null && request.from().isAfter(request.to())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "筛选起始日期不能晚于截止日期。");
    }
    if (!request.state().isEmpty()
        && fields.state() != null
        && fields.states().stream().noneMatch(s -> s.value().equals(request.state()))) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择有效状态。");
    }
    String predicate = predicate(fields, request, additionalFilter);
    String source = " FROM (" + scoped + ") scoped_list";
    var counts =
        bind(
                query.apply(
                    "SELECT count(*) AS total, count(*) FILTER (WHERE "
                        + predicate
                        + ") AS matches,count(*) FILTER (WHERE "
                        + (fields.todo() == null ? "false" : fields.todo())
                        + ") AS pending"
                        + source),
                fields,
                request)
            .query(Counts.class)
            .single();
    int last =
        (int)
            Math.max(
                1,
                Math.min(
                    Integer.MAX_VALUE, (counts.matches() + request.size() - 1) / request.size()));
    int page = Math.min(request.page(), last);
    List<T> entries =
        counts.matches() == 0
            ? List.of()
            : bind(
                    query.apply(
                        "SELECT *"
                            + source
                            + " WHERE "
                            + predicate
                            + " ORDER BY "
                            + order(fields, request)
                            + " LIMIT :browseLimit OFFSET :browseOffset"),
                    fields,
                    request)
                .param("browseLimit", request.size())
                .param("browseOffset", ((long) page - 1) * request.size())
                .query(rowType)
                .list();
    return new Page<>(
        entries,
        counts.total(),
        counts.matches(),
        fields.todo() == null ? null : counts.pending(),
        page,
        request.size(),
        last,
        request,
        fields);
  }

  private static String predicate(Fields fields, Request request, String extra) {
    StringBuilder sql = new StringBuilder(extra == null ? "true" : "(" + extra + ")");
    if (search(fields, request))
      sql.append(" AND position(lower(:browseQuery) in lower(")
          .append(fields.text())
          .append("))>0");
    if (state(fields, request)) sql.append(" AND ").append(fields.state()).append("=:browseState");
    if (fields.date() != null && request.from() != null)
      sql.append(" AND ").append(fields.date()).append(">=:browseFrom");
    if (fields.date() != null && request.to() != null)
      sql.append(" AND ").append(fields.date()).append("<=:browseTo");
    return sql.toString();
  }

  private static JdbcClient.StatementSpec bind(
      JdbcClient.StatementSpec statement, Fields fields, Request request) {
    if (search(fields, request)) statement.param("browseQuery", request.q());
    if (state(fields, request)) statement.param("browseState", request.state());
    if (fields.date() != null && request.from() != null)
      statement.param("browseFrom", request.from());
    if (fields.date() != null && request.to() != null) statement.param("browseTo", request.to());
    return statement;
  }

  private static boolean search(Fields fields, Request request) {
    return fields.text() != null && !request.q().isEmpty();
  }

  private static boolean state(Fields fields, Request request) {
    return fields.state() != null && !request.state().isEmpty();
  }

  private static String order(Fields fields, Request request) {
    return switch (request.sort()) {
      case DEFAULT -> fields.defaultOrder();
      case NEWEST -> fields.date() == null ? "id DESC" : fields.date() + " DESC,id DESC";
      case OLDEST -> fields.date() == null ? "id ASC" : fields.date() + " ASC,id ASC";
    };
  }
}
