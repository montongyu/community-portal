package com.community.portal.bill;

import com.community.portal.household.FamilyPermission.UtilityKind;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;

final class BillTypes {
  private BillTypes() {}

  public enum Status {
    WAITING("待反馈"),
    PENDING("居民反馈已缴／待核对"),
    CONFIRMED("管理员已核对"),
    RETURNED("退回补充"),
    RECHECK("账单已更正／待复核");

    public final String label;

    Status(String label) {
      this.label = label;
    }
  }

  public enum Decision {
    CONFIRMED("核对确认"),
    RETURNED("退回补充");

    public final String label;

    Decision(String label) {
      this.label = label;
    }
  }

  public record Filter(UtilityKind kind, Long accountId, YearMonth month, Status status) {}

  public record NewBill(
      long accountId,
      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodStart,
      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodEnd,
      BigDecimal amount,
      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dueDate,
      String source) {}

  public record Correction(
      int version,
      BigDecimal amount,
      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dueDate,
      String source,
      String reason) {}

  public record FeedbackForm(
      int version,
      long previousFeedback,
      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime paidAt,
      BigDecimal amount,
      String note) {}

  public record Summary(
      long id,
      UtilityKind kind,
      String accountNumber,
      String address,
      LocalDate periodStart,
      LocalDate periodEnd,
      int versionNo,
      LocalDate dueDate,
      BigDecimal amountDue,
      boolean sample,
      Status status,
      Long latestFeedback,
      OffsetDateTime updatedAt,
      boolean feedbackAllowed) {
    public com.community.portal.web.WorkflowProgress rowProgress(
        com.community.portal.identity.Role role) {
      return BillProgress.forRow(this, role, feedbackAllowed);
    }

    public boolean acceptsPaymentFeedback() {
      return status == Status.WAITING || status == Status.RETURNED || status == Status.RECHECK;
    }

    public long previousFeedback() {
      return latestFeedback == null ? 0 : latestFeedback;
    }

    public boolean overdue(LocalDate today) {
      return status != Status.CONFIRMED && dueDate != null && dueDate.isBefore(today);
    }
  }

  public record Version(
      int versionNo,
      BigDecimal amountDue,
      LocalDate dueDate,
      String source,
      boolean sample,
      String correctionReason,
      String recorder,
      OffsetDateTime recordedAt) {}

  public record Feedback(
      long id,
      int versionNo,
      OffsetDateTime paidAt,
      BigDecimal reportedAmount,
      String note,
      UUID receiptKey,
      String submitter,
      OffsetDateTime submittedAt,
      Decision decision,
      String reviewBasis,
      String reviewer,
      OffsetDateTime reviewedAt) {
    public boolean hasReceipt() {
      return receiptKey != null;
    }
  }

  public record Issue(
      long id,
      int versionNo,
      String note,
      String reporter,
      OffsetDateTime reportedAt,
      Long incidentId) {}

  public record History(Version version, List<Feedback> feedback, List<Issue> issues) {}

  public record Detail(Summary bill, List<History> history, boolean canFeedback) {}

  record Receipt(UUID key, String mediaType) {}
}
