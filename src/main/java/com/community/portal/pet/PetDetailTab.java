package com.community.portal.pet;

import java.util.Map;
import java.util.Set;

final class PetDetailTab {
  private static final Set<String> TABS =
      Set.of("basic", "applications", "reschedule", "refusal", "records");

  /** 旧链接与通知锚点沿用的页签名，统一映射到新的四个分区。 */
  private static final Map<String, String> ALIASES =
      Map.of("care", "basic", "visit", "records");

  private PetDetailTab() {}

  static String select(String requested, String anchor) {
    if (requested != null) {
      String normalized = ALIASES.getOrDefault(requested, requested);
      if (TABS.contains(normalized)) return normalized;
    }
    if (anchor == null) return "basic";
    if (anchor.startsWith("#pet-reschedule")) return "reschedule";
    if (anchor.equals("#dispatch-refusal")) return "refusal";
    if (anchor.startsWith("#pet-apply") || anchor.startsWith("#pet-application")) return "applications";
    if (anchor.equals("#pet-visit") || anchor.equals("#pet-leave")) return "records";
    return "basic";
  }
}
