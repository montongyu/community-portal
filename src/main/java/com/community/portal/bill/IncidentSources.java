package com.community.portal.bill;

import com.community.portal.bill.IncidentTypes.Category;
import com.community.portal.bill.IncidentTypes.Source;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.meal.MealMode;
import com.community.portal.meal.MealOrders;
import com.community.portal.meal.MealStatus;
import com.community.portal.pet.PetCare;
import com.community.portal.pet.PetTypes;
import com.community.portal.recurring.PlanTypes;
import com.community.portal.recurring.RecurringPlans;
import com.community.portal.repair.RepairService;
import com.community.portal.repair.RepairStatus;
import java.time.LocalDate;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class IncidentSources {
  record BusinessRecord(
      long id,
      String status,
      String kind,
      Long itemId,
      Long planId,
      LocalDate originalDate,
      String failure,
      Long relatedAccountId) {}

  record BillIssue(
      long id,
      long billId,
      int versionNo,
      long accountId,
      String note,
      java.time.OffsetDateTime reportedAt) {}

  record Origin(
      Source source,
      long sourceId,
      String status,
      Long planId,
      LocalDate originalDate,
      String failure,
      String url,
      Long billId,
      Integer billVersion) {}

  private final JdbcClient jdbc;
  private final MealOrders meals;
  private final PetCare pets;
  private final RepairService repairs;
  private final RecurringPlans plans;
  private final BillQueries bills;

  IncidentSources(
      JdbcClient jdbc,
      MealOrders meals,
      PetCare pets,
      RepairService repairs,
      RecurringPlans plans,
      BillQueries bills) {
    this.jdbc = jdbc;
    this.meals = meals;
    this.pets = pets;
    this.repairs = repairs;
    this.plans = plans;
    this.bills = bills;
  }

  BusinessRecord record(Source source, long id, Actor actor, boolean lock) {
    if (source == Source.UTILITY_BILL) {
      var issue = billIssue(id, actor, lock);
      return new BusinessRecord(issue.id(), "已登记信息反馈", null, null, null, null, null, null);
    }
    String query =
        switch (source) {
          case MEAL ->
              """
          SELECT b.id, b.status, b.mode AS kind, b.diner_id AS item_id, NULL AS related_account_id,
                 NULL AS plan_id, NULL AS original_date, NULL AS failure
          FROM meal_order b WHERE b.community_id = :community AND b.id = :id
          """;
          case PET ->
              """
          SELECT b.id, b.state AS status, NULL AS kind, b.pet_id AS item_id, a.carer_id AS related_account_id,
                 NULL AS plan_id, NULL AS original_date, NULL AS failure
          FROM pet_task b LEFT JOIN pet_application a ON a.task_id = b.id AND a.id = b.selected_id
          WHERE b.community_id = :community AND b.id = :id
          """;
          case REPAIR ->
              """
          SELECT b.id, b.status, b.service_category AS kind, booking.item_id, NULL AS related_account_id,
                 NULL AS plan_id, NULL AS original_date, NULL AS failure
          FROM repair_order b LEFT JOIN repair_booking booking ON booking.order_id = b.id
          WHERE b.community_id = :community AND b.id = :id
          """;
          case RECURRING ->
              """
          SELECT b.id, b.state AS status, p.kind, p.item_id, NULL AS related_account_id, p.id AS plan_id,
                 b.original_date, b.failure
          FROM recurring_occurrence b JOIN recurring_plan p ON p.id = b.plan_id
          WHERE p.community_id = :community AND b.id = :id
          """;
          case UTILITY_MANUAL, UTILITY_BILL ->
              throw new IllegalArgumentException("Use the manual reminder source");
        };
    return jdbc.sql(query + (lock ? " FOR UPDATE OF b" : ""))
        .param("community", actor.communityId())
        .param("id", id)
        .query(BusinessRecord.class)
        .optional()
        .orElseThrow(IncidentCases::notFound);
  }

  boolean visible(Source source, long id, Actor actor) {
    try {
      return switch (source) {
        case MEAL -> meals.visible(id, actor);
        case UTILITY_BILL -> {
          bills.current(billIssue(id, actor, false).billId(), actor);
          yield true;
        }
        case PET -> pets.residentCanView(id, actor);
        case REPAIR -> {
          repairs.requireVisible(id, actor);
          yield true;
        }
        case RECURRING -> visiblePlan(record(source, id, actor, false).planId(), actor);
        case UTILITY_MANUAL -> throw new IllegalArgumentException("Use the manual reminder scope");
      };
    } catch (AccessDeniedException denied) {
      return false;
    } catch (ResponseStatusException failure) {
      if (failure.getStatusCode() == HttpStatus.NOT_FOUND) {
        return false;
      }
      throw failure;
    }
  }

  boolean petParticipant(long id, Actor actor) {
    return pets.caseParticipant(id, actor);
  }

  boolean visiblePlan(long planId, Actor actor) {
    if (actor.role() != Role.RESIDENT) {
      return false;
    }
    try {
      plans.requireVisible(planId, actor);
      return true;
    } catch (ResponseStatusException failure) {
      if (failure.getStatusCode() == HttpStatus.NOT_FOUND) {
        return false;
      }
      throw failure;
    }
  }

  BillIssue billIssue(long id, Actor actor, boolean lock) {
    return jdbc.sql(
            """
        SELECT i.id,i.bill_id,i.version_no,b.utility_account_id AS account_id,i.note,i.reported_at
        FROM utility_bill_issue i JOIN utility_bill b ON b.id = i.bill_id
        JOIN utility_account u ON u.id = b.utility_account_id
        WHERE u.community_id = :community AND i.id = :id
        """
                + (lock ? " FOR UPDATE OF i" : ""))
        .param("id", id)
        .param("community", actor.communityId())
        .query(BillIssue.class)
        .optional()
        .orElseThrow(IncidentCases::notFound);
  }

  boolean billFeedbackAllowed(long issueId, Actor actor) {
    return bills.canFeedback(billIssue(issueId, actor, false).billId(), actor);
  }

  void lockGrants(Source source, long id, Actor actor) {
    if (source == Source.UTILITY_BILL) {
      jdbc.sql(
              """
          SELECT g.id FROM family_grant g WHERE g.utility_account_id = :utility
            AND g.grantee_account_id = :actor AND g.area = 'UTILITY' AND g.revoked_at IS NULL FOR SHARE
          """)
          .param("utility", billIssue(id, actor, false).accountId())
          .param("actor", actor.accountId())
          .query(Long.class)
          .list();
      return;
    }
    Long item = record(source, id, actor, false).itemId();
    if (item != null) {
      jdbc.sql(
              """
          SELECT id FROM family_grant WHERE item_id = :item AND grantee_account_id = :actor
            AND revoked_at IS NULL FOR SHARE
          """)
          .param("item", item)
          .param("actor", actor.accountId())
          .query(Long.class)
          .list();
    }
  }

  void requireTransferable(Source source, BusinessRecord record) {
    if (!transferable(source, record)) {
      throw conflict(blockedReason(source));
    }
  }

  String blockedReason(Source source) {
    return source == Source.MEAL ? "请选择配送订单或已有售罄提案的助餐订单。" : "仅生成失败的周期发生记录可以转入异常中心。";
  }

  boolean transferable(Source source, BusinessRecord record) {
    return switch (source) {
      case MEAL -> true;
      case RECURRING -> "FAILED".equals(record.status());
      case PET, REPAIR, UTILITY_BILL -> true;
      case UTILITY_MANUAL -> false;
    };
  }

  void requireCategory(Source source, BusinessRecord record, Category category) {
    if (source == Source.MEAL) {
      if (category == Category.SOLD_OUT
          && !hasSubstitution(record.id())
          && !meals.stockIssue(record.id())) {
        throw conflict("订单当前无缺货规格或替换记录。");
      }
      if (category != Category.SOLD_OUT
          && category != Category.MEAL_LATE
          && !"DELIVERY".equals(record.kind())) {
        throw conflict("配送异常只能关联配送订单。");
      }
    }
    if (source == Source.REPAIR
        && category == Category.QUOTE_DISPUTE
        && jdbc.sql("SELECT 1 FROM repair_quote WHERE order_id = :id LIMIT 1")
            .param("id", record.id())
            .query(Integer.class)
            .optional()
            .isEmpty()) {
      throw conflict("报价争议须关联已有报价的工单。");
    }
  }

  private boolean hasSubstitution(long id) {
    return jdbc.sql("SELECT EXISTS (SELECT 1 FROM meal_substitution WHERE order_id = :id)")
        .param("id", id)
        .query(Boolean.class)
        .single();
  }

  Origin origin(Source source, BusinessRecord record, Actor actor) {
    long id = record.id();
    if (source == Source.UTILITY_BILL) {
      var issue = billIssue(id, actor, false);
      return new Origin(
          source,
          id,
          record.status(),
          null,
          null,
          null,
          (actor.role() == Role.ADMIN ? "/admin" : "/resident")
              + "/bills/"
              + issue.billId()
              + "?sourceVersion="
              + issue.versionNo()
              + "#bill-issue-"
              + id,
          issue.billId(),
          issue.versionNo());
    }
    String status =
        switch (source) {
          case MEAL ->
              MealStatus.valueOf(record.status()).labelFor(MealMode.valueOf(record.kind()));
          case PET -> PetTypes.State.valueOf(record.status()).label;
          case REPAIR -> RepairStatus.valueOf(record.status()).label;
          case RECURRING -> PlanTypes.State.valueOf(record.status()).label;
          case UTILITY_MANUAL, UTILITY_BILL ->
              throw new IllegalArgumentException("Use the utility source");
        };
    String url =
        actor.role() == Role.ADMIN
            ? (source == Source.REPAIR
                ? "/admin/repairs/" + id
                : "/admin/incidents/origins/" + source + "/" + id)
            : switch (source) {
              case MEAL -> "/resident/meals/orders/" + id;
              case PET -> "/resident/pets/" + id;
              case REPAIR -> "/resident/repairs/" + id;
              case RECURRING ->
                  "/resident/plans/" + record.planId() + "#occurrence-" + record.originalDate();
              case UTILITY_MANUAL, UTILITY_BILL ->
                  throw new IllegalArgumentException("Use the utility source");
            };
    return new Origin(
        source,
        id,
        status,
        record.planId(),
        record.originalDate(),
        record.failure(),
        url,
        null,
        null);
  }

  private static ResponseStatusException conflict(String reason) {
    return new ResponseStatusException(HttpStatus.CONFLICT, reason);
  }
}
