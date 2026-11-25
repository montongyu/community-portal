package com.community.portal.web;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.List;
import java.util.Set;
import org.springframework.web.util.UriComponentsBuilder;

public record ListContext(String root, String current, String back) {
  private static final List<String> ROOTS =
      List.of(
          "/resident/meals/orders",
          "/staff/restaurant/meals/orders",
          "/staff/courier/meals/orders",
          "/resident/pets",
          "/staff/carer/pets",
          "/resident/repairs",
          "/admin/repairs",
          "/partner/repairs",
          "/resident/bills",
          "/admin/bills",
          "/messages",
          "/resident/messages",
          "/admin/registrations",
          "/admin/square/reviews",
          "/admin/community-catalog",
          "/admin/repair-partners");
  private static final Set<String> FILTERS =
      Set.of(
          "q",
          "state",
          "from",
          "to",
          "sort",
          "page",
          "size",
          "stage",
          "date",
          "restaurantId",
          "mode",
          "kind",
          "accountId",
          "month",
          "category",
          "subject",
          "status",
          "filter",
          "tab",
          "archived",
          "work",
          "focus",
          "confirmOnly",
          "feedbackOnly",
          "substitutionOnly");

  static ListContext capture(HttpServletRequest request) {
    String path = request.getServletPath();
    String root =
        ROOTS.stream()
            .filter(base -> path.equals(base) || path.startsWith(base + "/"))
            .findFirst()
            .orElse(null);
    if (root == null) return null;
    if (path.equals(root)) {
      var url = UriComponentsBuilder.fromPath(root);
      request
          .getParameterMap()
          .forEach(
              (key, values) -> {
                if (FILTERS.contains(key) && values.length == 1 && !values[0].isBlank()) {
                  url.queryParam(key, values[0]);
                }
              });
      return new ListContext(root, url.build().encode().toUriString(), root);
    }
    return new ListContext(root, root, validated(root, request.getParameter("returnTo")));
  }

  private static String validated(String root, String value) {
    if (value == null || value.length() > 2000) return root;
    try {
      URI uri = URI.create(value);
      if (!root.equals(uri.getRawPath())
          || uri.getScheme() != null
          || uri.getRawAuthority() != null
          || uri.getRawFragment() != null) return root;
      if (uri.getRawQuery() == null) return root;
      for (String part : uri.getRawQuery().split("&")) {
        if (!FILTERS.contains(part.split("=", 2)[0])) return root;
      }
      return uri.toASCIIString();
    } catch (IllegalArgumentException invalid) {
      return root;
    }
  }

  public static String restaurantListBack(String value) {
    return validated("/staff/restaurant/meals/orders", value);
  }

  public static String messageListBack(String value) {
    return validated("/messages", value);
  }

  static String calendarBack(String value) {
    String root = "/resident/calendar";
    String safe = validated(root, value);
    return safe.equals(root) && !root.equals(value) ? null : safe;
  }

  public String reset() {
    var query = UriComponentsBuilder.fromUriString(current).build(true).getQueryParams();
    var url = UriComponentsBuilder.fromPath(root);
    for (String scope :
        List.of(
            "tab",
            "filter",
            "archived",
            "restaurantId",
            "feedbackOnly",
            "substitutionOnly",
            "work",
            "confirmOnly")) {
      if (query.containsKey(scope)) url.queryParam(scope, query.getFirst(scope));
    }
    return url.build(true).toUriString();
  }

  public String withMessageFilter(String filter) {
    return UriComponentsBuilder.fromUriString(current)
        .replaceQueryParam("filter", filter)
        .replaceQueryParam("page")
        .build(true)
        .toUriString();
  }

  public String page(int number) {
    return UriComponentsBuilder.fromUriString(current)
        .replaceQueryParam("page", number)
        .build(true)
        .toUriString();
  }
}
