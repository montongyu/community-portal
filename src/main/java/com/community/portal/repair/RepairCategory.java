package com.community.portal.repair;

public enum RepairCategory {
  LIGHTING("公共照明维修", false),
  DRAINAGE("公共排水疏通", false),
  WATER_DELIVERY("送桶装水", true),
  PRIVATE_DRAINAGE("住户下水疏通", true);

  public final String label;
  public final boolean privateService;

  RepairCategory(String label, boolean privateService) {
    this.label = label;
    this.privateService = privateService;
  }
}
