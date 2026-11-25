package com.community.portal.web;

import com.community.portal.identity.Actor;
import com.community.portal.identity.IdentityService;
import com.community.portal.identity.SecurityConfig;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.validation.BindException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;

@ControllerAdvice
public class PageAdvice {
  private final IdentityService identities;

  public PageAdvice(IdentityService identities) {
    this.identities = identities;
  }

  @ModelAttribute("currentActor")
  Actor currentActor(Authentication authentication) {
    return identities.active(authentication).orElse(null);
  }

  @ModelAttribute("portalPath")
  String portalPath(HttpServletRequest request) {
    return request.getServletPath();
  }

  @ModelAttribute("listContext")
  ListContext listContext(HttpServletRequest request) {
    return "GET".equals(request.getMethod()) ? ListContext.capture(request) : null;
  }

  @ModelAttribute("calendarBack")
  String calendarBack(HttpServletRequest request) {
    return ListContext.calendarBack(request.getParameter("calendarBack"));
  }

  @ExceptionHandler(ResponseStatusException.class)
  ModelAndView problem(ResponseStatusException exception) {
    return new ModelAndView("problem", exception.getStatusCode())
        .addObject("message", exception.getReason());
  }

  @ExceptionHandler(MaxUploadSizeExceededException.class)
  ModelAndView oversized(HttpServletRequest request, HttpServletResponse response)
      throws IOException {
    String message = "照片大小须在 5 MB 以内。";
    // Multipart parsing can fail before Spring resolves the target controller.
    if (request.getServletPath().startsWith(SecurityConfig.MOBILE + "/")) {
      response.setStatus(HttpStatus.BAD_REQUEST.value());
      response.setContentType("application/json;charset=UTF-8");
      response.getWriter().write("{\"code\":\"VALIDATION\",\"message\":\"" + message + "\"}");
      return null;
    }
    return new ModelAndView("problem", HttpStatus.BAD_REQUEST).addObject("message", message);
  }

  @ExceptionHandler(BindException.class)
  ModelAndView binding(BindException failure) {
    var error = failure.getFieldError();
    return error == null ? invalidField(null, "请核对表单填写内容。") : invalidField(error.getField(), null);
  }

  @ExceptionHandler(MethodArgumentTypeMismatchException.class)
  ModelAndView invalidParameter(MethodArgumentTypeMismatchException failure) {
    return invalidField(failure.getName(), null);
  }

  @ExceptionHandler(MissingServletRequestParameterException.class)
  ModelAndView missingParameter(MissingServletRequestParameterException failure) {
    return invalidField(failure.getParameterName(), "请填写此项。");
  }

  private ModelAndView invalidField(String field, String message) {
    if (message == null) {
      message =
          switch (field) {
            case "from", "to", "date", "month" -> "日期或月份格式无效，请重新选择。";
            case "size", "page" -> "页码和每页数量须为整数。";
            case "state", "status", "category", "decision", "sort" -> "请选择有效的选项。";
            default -> "填写格式无效，请核对后重试。";
          };
    }
    return new ModelAndView("problem", HttpStatus.BAD_REQUEST)
        .addObject("message", message)
        .addObject("field", field);
  }
}
