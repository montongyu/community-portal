package com.community.portal.identity;

import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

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
