package com.community.portal.identity;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
public class SecurityConfig {
  public static final String MOBILE = "/api/mobile/v1";

  @Bean
  @Order(1)
  SecurityFilterChain mobileSecurity(
      HttpSecurity http, IdentityService identities, PasswordEncoder encoder) throws Exception {
    return http.securityMatcher(MOBILE + "/**")
        .authorizeHttpRequests(
            rules ->
                rules
                    .requestMatchers(
                        MOBILE + "/csrf",
                        MOBILE + "/login",
                        MOBILE + "/registration/options",
                        MOBILE + "/register")
                    .permitAll()
                    .anyRequest()
                    .authenticated())
        .addFilterBefore(new CurrentCredentialFilter(identities), AuthorizationFilter.class)
        .authenticationManager(mobileProvider(identities, encoder))
        .requestCache(cache -> cache.disable())
        .formLogin(
            login ->
                login
                    .loginPage(MOBILE + "/login")
                    .loginProcessingUrl(MOBILE + "/login")
                    .successHandler((request, response, authentication) -> response.setStatus(204))
                    .failureHandler(
                        (request, response, failure) -> {
                          if (failure instanceof DisabledException) {
                            mobileError(
                                response, 403, "ACCOUNT_UNAVAILABLE", "账号尚未启用。工作人员请向所属社区查询审核结果。");
                          } else {
                            mobileError(response, 401, "BAD_CREDENTIALS", "账号或密码不正确。");
                          }
                        }))
        .logout(
            logout ->
                logout
                    .logoutUrl(MOBILE + "/logout")
                    .deleteCookies("JSESSIONID")
                    .logoutSuccessHandler(
                        (request, response, authentication) -> response.setStatus(204)))
        .exceptionHandling(
            errors ->
                errors
                    .authenticationEntryPoint(
                        (request, response, failure) ->
                            mobileError(response, 401, "SESSION_EXPIRED", "请登录或重新登录。"))
                    .accessDeniedHandler(
                        (request, response, failure) ->
                            mobileError(
                                response,
                                403,
                                failure instanceof CsrfException ? "CSRF" : "FORBIDDEN",
                                failure instanceof CsrfException ? "安全校验已失效，请重试。" : "当前账号无权访问。")))
        .build();
  }

  private static ProviderManager mobileProvider(
      IdentityService identities, PasswordEncoder encoder) {
    var provider = new DaoAuthenticationProvider(identities);
    provider.setPasswordEncoder(encoder);
    // Report a disabled account only after its password has been verified.
    provider.setPreAuthenticationChecks(user -> {});
    provider.setPostAuthenticationChecks(
        user -> {
          if (!user.isEnabled()) {
            throw new DisabledException("Account unavailable");
          }
        });
    return new ProviderManager(provider);
  }

  private static ProviderManager provider(IdentityService identities, PasswordEncoder encoder) {
    var provider = new DaoAuthenticationProvider(identities);
    provider.setPasswordEncoder(encoder);
    return new ProviderManager(provider);
  }

  private static void mobileError(
      HttpServletResponse response, int status, String code, String message) throws IOException {
    response.setStatus(status);
    response.setContentType("application/json;charset=UTF-8");
    response
        .getWriter()
        .write(
            """
        {"code":"%s","message":"%s"}
        """
                .formatted(code, message));
  }

  @Bean
  SecurityFilterChain webSecurity(
      HttpSecurity http, IdentityService identities, PasswordEncoder encoder) throws Exception {
    return http.authorizeHttpRequests(
            rules ->
                rules
                    .dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.FORWARD)
                    .permitAll()
                    .requestMatchers("/login", "/register", "/health", "/assets/**")
                    .permitAll()
                    .requestMatchers("/roles", "/roles/**")
                    .denyAll()
                    .requestMatchers("/resident", "/resident/**")
                    .access(role(identities, Role.RESIDENT))
                    .requestMatchers("/admin", "/admin/**")
                    .access(role(identities, Role.ADMIN))
                    .requestMatchers("/partner", "/partner/**")
                    .access(role(identities, Role.PARTNER))
                    .requestMatchers("/staff/restaurant/**")
                    .access(role(identities, Role.RESTAURANT))
                    .requestMatchers("/staff/courier/**")
                    .access(role(identities, Role.COURIER))
                    .requestMatchers("/staff/carer/**")
                    .access(role(identities, Role.CARER))
                    .anyRequest()
                    .authenticated())
        .addFilterBefore(new CurrentCredentialFilter(identities), AuthorizationFilter.class)
        .authenticationManager(provider(identities, encoder))
        .formLogin(login -> login.loginPage("/login").defaultSuccessUrl("/", false))
        .logout(logout -> logout.logoutSuccessUrl("/login?logout"))
        .exceptionHandling(errors -> errors.accessDeniedPage("/access-denied"))
        .build();
  }

  private static final class CurrentCredentialFilter extends OncePerRequestFilter {
    private final IdentityService identities;

    CurrentCredentialFilter(IdentityService identities) {
      this.identities = identities;
    }

    @Override
    protected void doFilterInternal(
        HttpServletRequest request, HttpServletResponse response, FilterChain chain)
        throws ServletException, IOException {
      var auth = SecurityContextHolder.getContext().getAuthentication();
      if (auth != null
          && auth.isAuthenticated()
          && !(auth instanceof AnonymousAuthenticationToken)
          && !request.getServletPath().startsWith("/assets/")
          && !request.getServletPath().equals("/health")
          && !identities.validSession(auth)) {
        new SecurityContextLogoutHandler().logout(request, response, auth);
        if (request.getServletPath().startsWith(MOBILE + "/")) {
          mobileError(response, 401, "SESSION_EXPIRED", "会话已失效，请重新登录。");
        } else {
          response.sendRedirect(request.getContextPath() + "/login?reauth");
        }
        return;
      }
      chain.doFilter(request, response);
    }
  }

  @Bean
  PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();
  }

  private AuthorizationManager<RequestAuthorizationContext> role(
      IdentityService identities, Role expected) {
    return (authentication, context) ->
        new AuthorizationDecision(
            identities
                .active(authentication.get())
                .filter(actor -> actor.role() == expected)
                .isPresent());
  }
}
