package com.community.portal.bill;

final class ServiceNoticePolicy {
  private ServiceNoticePolicy() {}

  enum Kind {
    PET_RESCHEDULE("宠物照护改约已生效"),
    RECURRING_CHANGE("周期预约已更新"),
    PET_CANCEL("宠物照护已取消"),
    REPAIR_QUOTE("便民服务费用待确认"),
    FOLLOW_UP("服务异常待跟进");
    final String label;

    Kind(String label) {
      this.label = label;
    }
  }

  static String visible(String notice, String resident) {
    return scope(notice, resident, true);
  }

  static String viewScope(String notice, String resident) {
    return scope(notice, resident, false);
  }

  private static String scope(String notice, String resident, boolean allowAlerts) {
    return """
        (%1$s.household_id IS NULL AND %1$s.creator_id = %2$s OR EXISTS (
          SELECT 1 FROM household h WHERE h.id = %1$s.household_id AND h.community_id = %1$s.community_id
            AND h.archived_at IS NULL
            AND (h.owner_account_id = %2$s OR EXISTS (
              SELECT 1 FROM family_grant g WHERE g.household_id = h.id AND g.item_id = %1$s.item_id
              AND g.grantee_account_id = %2$s AND g.area = %1$s.area AND g.revoked_at IS NULL
              AND ((%1$s.kind = 'REPAIR_QUOTE' AND g.action = 'CONFIRM')
                OR (%1$s.kind <> 'REPAIR_QUOTE' AND
                  (g.action = 'VIEW_RECORD' %3$s
                     OR (%1$s.area = 'PET_CARE' AND (g.action = 'CONFIRM' OR
                       (g.action = 'CREATE_SERVICE' AND %1$s.creator_id = %2$s))))))))))
        """
        .formatted(
            notice,
            resident,
            allowAlerts
                ? "OR (" + notice + ".kind = 'FOLLOW_UP' AND g.action = 'RECEIVE_ALERT')"
                : "");
  }
}
