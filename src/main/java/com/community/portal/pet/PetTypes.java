package com.community.portal.pet;

public final class PetTypes {
  private PetTypes() {}

  public enum Kind {
    CAT("猫"),
    DOG("狗"),
    OTHER("其他");
    public final String label;

    Kind(String label) {
      this.label = label;
    }
  }

  public enum Item {
    FEED("添粮"),
    WATER("换水"),
    CLEAN("清洁");
    public final String label;

    Item(String label) {
      this.label = label;
    }
  }

  public enum State {
    OPEN("等待申请"),
    SELECTED("待双方确认"),
    CONFIRMED("已确认"),
    ARRIVED("已到达"),
    LEFT("待主人验收"),
    VERIFIED("已验收"),
    TERMINATED("已终止");
    public final String label;

    State(String label) {
      this.label = label;
    }

    boolean liveVisit() {
      return this == CONFIRMED || this == ARRIVED || this == LEFT;
    }

    boolean closed() {
      return this == VERIFIED || this == TERMINATED;
    }
  }

  public enum FeeBasis {
    VISIT("按次"),
    HOUR("按小时");
    public final String label;

    FeeBasis(String label) {
      this.label = label;
    }
  }

  public enum Meeting {
    MEET("首次见面"),
    TRIAL("试照护");
    public final String label;

    Meeting(String label) {
      this.label = label;
    }
  }

  public enum KeyStep {
    RECEIVE("领取"),
    RETURN("归还");
    public final String label;

    KeyStep(String label) {
      this.label = label;
    }
  }

  public enum QualificationDecision {
    APPROVED,
    REJECTED
  }
}
