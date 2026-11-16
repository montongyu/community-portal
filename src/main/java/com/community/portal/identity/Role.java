package com.community.portal.identity;

public enum Role {
  RESIDENT("居民服务区", "/resident"),
  ADMIN("社区管理后台", "/admin"),
  PARTNER("合作人员工作台", "/partner"),
  RESTAURANT("餐厅工作台", "/staff/restaurant"),
  COURIER("配送工作台", "/staff/courier"),
  CARER("照护者工作台", "/staff/carer");

  private final String label;
  private final String path;

  Role(String label, String path) {
    this.label = label;
    this.path = path;
  }

  public String getLabel() {
    return label;
  }

  public String getPath() {
    return path;
  }
}
