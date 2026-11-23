package com.community.portal.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.support.RequestContextUtils;

@Configuration
class OperationFeedback implements WebMvcConfigurer {
  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry.addInterceptor(
        new HandlerInterceptor() {
          @Override
          public void postHandle(
              HttpServletRequest request,
              HttpServletResponse response,
              Object handler,
              ModelAndView page) {
            if (!"POST".equals(request.getMethod())
                || request.getUserPrincipal() == null
                || !"navigate".equals(request.getHeader("Sec-Fetch-Mode"))
                || page == null
                || page.getViewName() == null
                || !page.getViewName().startsWith("redirect:/")
                || page.getViewName().startsWith("redirect:/login")
                || response.getStatus() >= 400) {
              return;
            }
            // A specialized success, error, or next-step message takes precedence.
            var flash = RequestContextUtils.getOutputFlashMap(request);
            if (flash != null && flash.isEmpty()) {
              flash.put("operationSaved", "操作已保存。");
            }
          }
        });
  }
}
