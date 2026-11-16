package com.community.portal.identity;

public enum Role {
  RESIDENT("居民服务区", "居民／家属", "/resident"),
  ADMIN("社区管理后台", "社区管理员", "/admin"),
  PARTNER("合作人员工作台", "社区合作人员", "/partner"),
  RESTAURANT("餐厅工作台", "餐厅人员", "/staff/restaurant"),
  COURIER("配送工作台", "配送人员", "/staff/courier"),
  CARER("照护者工作台", "宠物照护者", "/staff/carer");

  private final String label;
  private final String identityName;
  private final String path;

  Role(String label, String identityName, String path) {
    this.label = label;
    this.identityName = identityName;
    this.path = path;
  }

  public String getLabel() {
    return label;
  }

  public String getPath() {
    return path;
  }

  public String getIdentityName() {
    return identityName;
  }
}
