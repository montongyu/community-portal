package com.community.portal.identity;

import jakarta.servlet.http.HttpSession;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
public class IdentityService implements UserDetailsService {
  private static final String SELECTION = IdentityService.class.getName() + ".membership";
  private static final String MEMBERSHIPS =
      """
      SELECT r.id AS membership_id, a.id AS account_id, a.display_name,
        c.id AS community_id, c.name AS community_name, r.role
      FROM community_role r
      JOIN portal_account a ON a.id = r.account_id
      JOIN community c ON c.id = r.community_id
      WHERE a.username = :username
      """;

  private final JdbcClient jdbc;

  public IdentityService(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public UserDetails loadUserByUsername(String username) {
    return jdbc.sql("SELECT password_hash FROM portal_account WHERE username = :username")
        .param("username", username)
        .query(String.class)
        .optional()
        .map(hash -> User.withUsername(username).password(hash).authorities("ACCOUNT").build())
        .orElseThrow(() -> new UsernameNotFoundException("Unknown account"));
  }

  public List<Actor> choices(String username) {
    return jdbc.sql(MEMBERSHIPS + " ORDER BY c.name, r.role")
        .param("username", username)
        .query(Actor.class)
        .list();
  }

  public Optional<Actor> active(Authentication authentication, HttpSession session) {
    if (authentication == null
        || !authentication.isAuthenticated()
        || session == null
        || !(session.getAttribute(SELECTION) instanceof Long membership)) {
      return Optional.empty();
    }
    return find(authentication.getName(), membership);
  }

  public Actor requireActive(Authentication authentication, HttpSession session) {
    return active(authentication, session)
        .orElseThrow(() -> new AccessDeniedException("请先选择有效身份。"));
  }

  public Actor select(String username, long membershipId, HttpSession session) {
    Actor actor =
        find(username, membershipId).orElseThrow(() -> new AccessDeniedException("该身份未分配给当前账号。"));
    session.setAttribute(SELECTION, actor.membershipId());
    return actor;
  }

  private Optional<Actor> find(String username, long membershipId) {
    return jdbc.sql(MEMBERSHIPS + " AND r.id = :membership")
        .param("username", username)
        .param("membership", membershipId)
        .query(Actor.class)
        .optional();
  }
}
