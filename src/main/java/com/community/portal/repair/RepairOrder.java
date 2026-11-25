package com.community.portal.repair;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Entity
@Table(name = "repair_order")
public class RepairOrder {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false, updatable = false)
  private long communityId;

  @Column(nullable = false, updatable = false)
  private long reporterAccountId;

  @Column(updatable = false)
  private Long facilityId;

  @Column(updatable = false, length = 40)
  private String facilityCodeSnapshot;

  @Column(updatable = false, length = 120)
  private String facilityNameSnapshot;

  @Column(updatable = false, length = 160)
  private String facilityLocationSnapshot;

  @Column(nullable = false, updatable = false, length = 40)
  private String serviceCategory;

  @Column(nullable = false, updatable = false, length = 160)
  private String locationDetails;

  @Column(nullable = false, updatable = false, length = 250)
  private String impactScope = "";

  @Column(nullable = false, updatable = false, length = 1200)
  private String description;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 32)
  private RepairStatus status;

  private Long assigneeAccountId;

  @Column(nullable = false, updatable = false)
  private Instant createdAt;

  @Column(nullable = false)
  private Instant updatedAt;

  @Version private long version;

  @Column(nullable = false)
  private int roundNo = 1;

  protected RepairOrder() {}

  RepairOrder(
      long communityId,
      long reporterAccountId,
      Long facilityId,
      String serviceCategory,
      String locationDetails,
      String description,
      Instant now) {
    this.communityId = communityId;
    this.reporterAccountId = reporterAccountId;
    this.facilityId = facilityId;
    this.serviceCategory = serviceCategory;
    this.locationDetails = locationDetails;
    this.description = description;
    status = RepairStatus.SUBMITTED;
    createdAt = now;
    updatedAt = now;
  }

  void moveTo(RepairStatus next, Instant now) {
    if (!status.canMoveTo(next)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "工单状态已变化，请刷新后重试。");
    }
    status = next;
    updatedAt = now;
  }

  void assignTo(long accountId, Instant now) {
    moveTo(RepairStatus.ASSIGNED, now);
    assigneeAccountId = accountId;
  }

  void handoff(long account, Instant now) {
    if (status == RepairStatus.AWAITING_INSPECTION) {
      roundNo++;
    } else {
      requireStatus(RepairStatus.ASSIGNED);
    }
    status = RepairStatus.ASSIGNED;
    assigneeAccountId = account;
    touch(now);
  }

  void reopen(Instant now) {
    requireStatus(RepairStatus.COMPLETED);
    status = RepairStatus.ACCEPTED;
    assigneeAccountId = null;
    roundNo++;
    touch(now);
  }

  void touch(Instant now) {
    updatedAt = now;
  }

  void requireStatus(RepairStatus expected) {
    if (status != expected) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "工单状态已变化，请刷新后重试。");
    }
  }

  public Long getId() {
    return id;
  }

  public long getReporterAccountId() {
    return reporterAccountId;
  }

  public Long getFacilityId() {
    return facilityId;
  }

  void snapshotFacility(RepairService.Facility facility) {
    facilityCodeSnapshot = facility.code();
    facilityNameSnapshot = facility.name();
    facilityLocationSnapshot = facility.location();
  }

  RepairService.Facility facilitySnapshot() {
    return facilityId == null
        ? null
        : new RepairService.Facility(
            facilityId,
            facilityCodeSnapshot,
            facilityNameSnapshot,
            facilityLocationSnapshot,
            getCategory());
  }

  public String getServiceCategory() {
    return serviceCategory;
  }

  public RepairCategory getCategory() {
    return RepairCategory.valueOf(serviceCategory);
  }

  public int getRoundNo() {
    return roundNo;
  }

  public String getLocationDetails() {
    return locationDetails;
  }

  void recordImpact(String impactScope) {
    this.impactScope = impactScope;
  }

  public String getImpactScope() {
    return impactScope;
  }

  public String getDescription() {
    return description;
  }

  public RepairStatus getStatus() {
    return status;
  }

  public Long getAssigneeAccountId() {
    return assigneeAccountId;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  long version() {
    return version;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }
}
