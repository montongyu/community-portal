package com.community.portal.web;

import com.community.portal.bill.MobileAdminBillController;
import com.community.portal.bill.MobileAdminReminderController;
import com.community.portal.bill.MobileBillController;
import com.community.portal.bill.MobileInboxController;
import com.community.portal.bill.MobileIncidentController;
import com.community.portal.bill.MobileIncidentOriginController;
import com.community.portal.bill.MobileRepairInboxController;
import com.community.portal.calendar.MobileCalendarController;
import com.community.portal.careproof.MobileCareVisitController;
import com.community.portal.health.MobileHealthController;
import com.community.portal.household.MobileAdminHouseholdController;
import com.community.portal.household.MobileHouseholdController;
import com.community.portal.household.MobileUtilityLinkController;
import com.community.portal.map.MobileCommunityMapController;
import com.community.portal.meal.MobileMealController;
import com.community.portal.meal.MobileStaffMealController;
import com.community.portal.mutual.MobileMutualController;
import com.community.portal.pet.MobileAdminPetController;
import com.community.portal.pet.MobilePetCaseController;
import com.community.portal.pet.MobilePetController;
import com.community.portal.pet.MobileStaffPetController;
import com.community.portal.recurring.MobileRecurringController;
import com.community.portal.recurring.MobileStaffRecurringController;
import com.community.portal.repair.MobileAdminPartnerController;
import com.community.portal.repair.MobileRepairController;
import com.community.portal.repair.MobileStaffRepairController;
import java.util.Map;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(
    assignableTypes = {
      MobileAccountController.class,
      MobileWorkbenchController.class,
      MobileMealController.class,
      MobilePetController.class,
      MobileRepairController.class,
      MobileBillController.class,
      MobileCalendarController.class,
      MobileUtilityLinkController.class,
      MobileHouseholdController.class,
      MobileRepairInboxController.class,
      MobileInboxController.class,
      MobileIncidentController.class,
      MobileIncidentOriginController.class,
      MobileSquareController.class,
      MobileRecurringController.class,
      MobileStaffMealController.class,
      MobileStaffRecurringController.class,
      MobileStaffRepairController.class,
      MobileStaffPetController.class,
      MobileAdminController.class,
      MobileAdminBillController.class,
      MobileAdminReminderController.class,
      MobileAdminPetController.class,
      MobilePetCaseController.class,
      MobileAdminPartnerController.class,
      MobileAdminHouseholdController.class,
      MobileMutualController.class,
      MobileCareVisitController.class,
      MobileCommunityMapController.class,
      MobileHealthController.class
    })
class MobileErrors {
  @ExceptionHandler(ResponseStatusException.class)
  ResponseEntity<Map<String, String>> invalid(ResponseStatusException error) {
    return ResponseEntity.status(error.getStatusCode())
        .body(
            Map.of(
                "code", error.getStatusCode().value() == 401 ? "SESSION_EXPIRED" : "VALIDATION",
                "message", error.getReason() == null ? "操作失败。" : error.getReason()));
  }

  @ExceptionHandler(AccessDeniedException.class)
  @ResponseStatus(HttpStatus.FORBIDDEN)
  Map<String, String> denied(AccessDeniedException error) {
    return Map.of("code", "FORBIDDEN", "message", error.getMessage());
  }

  @ExceptionHandler({
    HttpMessageNotReadableException.class,
    org.springframework.validation.BindException.class,
    MissingServletRequestParameterException.class,
    MethodArgumentTypeMismatchException.class,
    org.springframework.web.multipart.support.MissingServletRequestPartException.class
  })
  @ResponseStatus(HttpStatus.BAD_REQUEST)
  Map<String, String> malformed() {
    return Map.of("code", "VALIDATION", "message", "请核对填写的内容。");
  }
}
