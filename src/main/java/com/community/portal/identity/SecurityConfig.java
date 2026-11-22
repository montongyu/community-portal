package com.community.portal.identity;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
public class SecurityConfig {
  @Bean
  SecurityFilterChain webSecurity(
      HttpSecurity http, IdentityService identities, PasswordEncoder encoder) throws Exception {
    var provider =
        new DaoAuthenticationProvider(identities) {
          @Override
          protected void additionalAuthenticationChecks(
              UserDetails user, UsernamePasswordAuthenticationToken request) {
            super.additionalAuthenticationChecks(user, request);
            if (!(request.getDetails() instanceof String selected)
                || user.getAuthorities().stream()
                    .noneMatch(authority -> authority.getAuthority().equals(selected))) {
              throw new BadCredentialsException("Login details did not match");
            }
          }
        };
    provider.setPasswordEncoder(encoder);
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
        .authenticationManager(new ProviderManager(provider))
        .formLogin(
            login ->
                login
                    .loginPage("/login")
                    .defaultSuccessUrl("/", true)
                    .authenticationDetailsSource(request -> request.getParameter("identity")))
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
        response.sendRedirect(request.getContextPath() + "/login?reauth");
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
