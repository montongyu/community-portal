package com.community.portal.identity;

import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
public class IdentityService implements UserDetailsService {
  private static final String ENABLED_ACCOUNTS =
      """
      SELECT r.id AS membership_id, a.id AS account_id, a.display_name,
        c.id AS community_id, c.name AS community_name, r.role,
        a.appearance_mode, a.theme_hue,
        COALESCE('upload-' || av.storage_key, a.avatar_id) AS avatar_id
      FROM portal_account a JOIN community_role r ON r.account_id = a.id
      JOIN community c ON c.id = r.community_id
      LEFT JOIN account_avatar_image av ON av.account_id = a.id
      WHERE a.account_status = 'ENABLED' AND
      """;
  private final JdbcClient jdbc;

  public IdentityService(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  record Login(String passwordHash, Role role, String accountStatus) {}

  @Override
  public UserDetails loadUserByUsername(String username) {
    return jdbc.sql(
            """
        SELECT a.password_hash, a.account_status, r.role
        FROM portal_account a JOIN community_role r ON r.account_id = a.id
        WHERE a.username = :username
        """)
        .param("username", username)
        .query(Login.class)
        .optional()
        .map(
            login ->
                User.withUsername(username)
                    .password(login.passwordHash())
                    .authorities(login.role().name())
                    .disabled(!login.accountStatus().equals("ENABLED"))
                    .build())
        .orElseThrow(() -> new UsernameNotFoundException("Unknown account"));
  }

  public Optional<Actor> active(Authentication authentication) {
    if (authentication == null
        || !authentication.isAuthenticated()
        || authentication
            instanceof org.springframework.security.authentication.AnonymousAuthenticationToken) {
      return Optional.empty();
    }
    return jdbc.sql(ENABLED_ACCOUNTS + " a.username = :username")
        .param("username", authentication.getName())
        .query(Actor.class)
        .optional()
        .filter(
            actor ->
                authentication.getAuthorities().stream()
                    .anyMatch(authority -> authority.getAuthority().equals(actor.role().name())));
  }

  public Optional<Actor> activeAccount(long accountId) {
    return jdbc.sql(ENABLED_ACCOUNTS + " a.id = :account")
        .param("account", accountId)
        .query(Actor.class)
        .optional();
  }
}
