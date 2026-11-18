package com.community.portal.identity;

import org.springframework.security.access.AccessDeniedException;

public record Actor(
    long membershipId,
    long accountId,
    String displayName,
    long communityId,
    String communityName,
    Role role,
    String appearanceMode,
    Integer themeHue,
    String avatarId) {
  public String initial() {
    return displayName.isEmpty()
        ? "邻"
        : displayName.substring(0, displayName.offsetByCodePoints(0, 1));
  }

  public void requireRole(Role required) {
    if (role != required) {
      throw new AccessDeniedException("当前身份无权进行该操作。");
    }
  }
}
