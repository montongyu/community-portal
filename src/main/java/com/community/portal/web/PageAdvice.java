package com.community.portal.web;

import com.community.portal.identity.Actor;
import com.community.portal.identity.IdentityService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ModelAttribute;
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

  @ExceptionHandler(ResponseStatusException.class)
  ModelAndView problem(ResponseStatusException exception) {
    return new ModelAndView("problem", exception.getStatusCode())
        .addObject("message", exception.getReason());
  }

  @ExceptionHandler(MaxUploadSizeExceededException.class)
  ModelAndView oversized() {
    return new ModelAndView("problem", HttpStatus.BAD_REQUEST)
        .addObject("message", "照片大小须在 5 MB 以内。");
  }
}
