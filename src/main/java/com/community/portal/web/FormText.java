package com.community.portal.web;

import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public final class FormText {
  private static final Pattern PADDING = Pattern.compile("(?U)^[\\s\\uFEFF]+|[\\s\\uFEFF]+$");

  private FormText() {}

  public static String trimWhitespace(String value) {
    return value == null ? "" : PADDING.matcher(value).replaceAll("");
  }

  public static String required(String value, String label, int length) {
    String text = optional(value, label, length);
    if (text.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写" + label + "。");
    }
    return text;
  }

  public static String optional(String value, String label, int length) {
    String text = value == null ? "" : value.strip();
    if (text.length() > length || text.indexOf(0) >= 0) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, label + "内容无效，最多 " + length + " 字。");
    }
    return text;
  }
}
