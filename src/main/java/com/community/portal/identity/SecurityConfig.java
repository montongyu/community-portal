package com.community.portal.identity;

import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

@Configuration
public class SecurityConfig {
  @Bean
  SecurityFilterChain webSecurity(HttpSecurity http, IdentityService identities) throws Exception {
    return http.authorizeHttpRequests(
            rules ->
                rules
                    .dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.FORWARD)
                    .permitAll()
                    .requestMatchers("/login", "/health", "/assets/**")
                    .permitAll()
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
        .formLogin(login -> login.loginPage("/login").defaultSuccessUrl("/", true))
        .logout(logout -> logout.logoutSuccessUrl("/login?logout"))
        .exceptionHandling(errors -> errors.accessDeniedPage("/access-denied"))
        .build();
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
                .active(authentication.get(), context.getRequest().getSession(false))
                .filter(actor -> actor.role() == expected)
                .isPresent());
  }
}
