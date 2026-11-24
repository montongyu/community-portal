package com.community.portal.pet;

import java.util.Set;

final class PetDetailTab {
  private static final Set<String> TABS =
      Set.of("care", "applications", "reschedule", "refusal", "visit");

  private PetDetailTab() {}

  static String select(String requested, String anchor) {
    if (requested != null && TABS.contains(requested)) return requested;
    if (anchor == null) return "care";
    if (anchor.startsWith("#pet-reschedule")) return "reschedule";
    if (anchor.equals("#dispatch-refusal")) return "refusal";
    if (anchor.startsWith("#pet-apply") || anchor.startsWith("#pet-application"))
      return "applications";
    if (anchor.equals("#pet-visit") || anchor.equals("#pet-leave")) return "visit";
    return "care";
  }
}
