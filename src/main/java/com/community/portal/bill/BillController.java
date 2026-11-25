package com.community.portal.bill;

import com.community.portal.bill.BillTypes.Correction;
import com.community.portal.bill.BillTypes.Decision;
import com.community.portal.bill.BillTypes.FeedbackForm;
import com.community.portal.bill.BillTypes.Filter;
import com.community.portal.bill.BillTypes.NewBill;
import com.community.portal.bill.BillTypes.Status;
import com.community.portal.household.FamilyPermission.UtilityKind;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.BusinessList;
import com.community.portal.web.ImageStorage;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

@Controller
class BillController {
  private final UtilityBills bills;
  private final BillQueries queries;
  private final ImageStorage photos;
  private final ZoneId zone;
  private final IncidentCases incidents;

  BillController(
      UtilityBills bills,
      BillQueries queries,
      ImageStorage photos,
      ZoneId zone,
      IncidentCases incidents) {
    this.bills = bills;
    this.queries = queries;
    this.photos = photos;
    this.zone = zone;
    this.incidents = incidents;
  }

  @GetMapping({"/resident/bills", "/admin/bills"})
  String list(
      Filter filter,
      @RequestParam(defaultValue = "false") boolean feedbackOnly,
      @ModelAttribute BusinessList.Request browse,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    model.addAttribute("filter", filter);
    model.addAttribute("accounts", queries.accounts(actor));
    model.addAttribute("feedbackOnly", feedbackOnly);
    var page = queries.list(filter, browse, actor, feedbackOnly);
    model.addAttribute("businessPage", page);
    model.addAttribute("bills", page.entries());
    model.addAttribute("kinds", UtilityKind.values());
    model.addAttribute("statuses", Status.values());
    model.addAttribute("billBase", base(actor));
    model.addAttribute("today", LocalDate.now(zone));
    return "bill/list";
  }

  @GetMapping("/admin/bills/new")
  String newBill(@ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("accounts", queries.accounts(actor));
    return "bill/new";
  }

  @PostMapping("/admin/bills")
  String enter(NewBill form, @ModelAttribute("currentActor") Actor actor) {
    return redirect(bills.enter(form, actor), actor);
  }

  @GetMapping({"/resident/bills/{id}", "/admin/bills/{id}"})
  String detail(
      @PathVariable long id,
      @RequestParam(required = false) Integer sourceVersion,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    var detail = bills.detail(id, actor);
    model.addAttribute("detail", detail);
    model.addAttribute("progress", BillProgress.detail(detail, actor.role()));
    model.addAttribute(
        "workflowTone",
        com.community.portal.web.PortalView.classify("bill", detail.bill().status().name()).css());
    if (model.getAttribute("workflowSource") instanceof WorkflowNotices.Source source) {
      Long item = source.item("payment:submitted:");
      if (item == null) item = source.item("payment:reviewed:");
      if (item != null) {
        for (var history : detail.history()) {
          for (var feedback : history.feedback()) {
            if (feedback.id() == item) {
              sourceVersion = history.version().versionNo();
              model.addAttribute(
                  "workflowProcessed",
                  feedback.decision() != null || sourceVersion != detail.bill().versionNo());
              model.addAttribute("workflowReference", "#bill-feedback-" + item);
            }
          }
        }
      } else if (sourceVersion != null && sourceVersion < detail.bill().versionNo()) {
        model.addAttribute("workflowProcessed", true);
      }
    }
    model.addAttribute("sourceVersion", sourceVersion);
    model.addAttribute("billBase", base(actor));
    model.addAttribute("today", LocalDate.now(zone));
    return "bill/detail";
  }

  @PostMapping("/admin/bills/{id}/corrections")
  String correct(
      @PathVariable long id, Correction form, @ModelAttribute("currentActor") Actor actor) {
    bills.correct(id, form, actor);
    return redirect(id, actor);
  }

  @PostMapping(
      path = "/resident/bills/{id}/payments",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  String pay(
      @PathVariable long id,
      FeedbackForm form,
      @RequestParam(required = false) MultipartFile receipt,
      @ModelAttribute("currentActor") Actor actor) {
    bills.pay(id, form, receipt, actor);
    return redirect(id, actor);
  }

  @PostMapping("/resident/bills/{id}/issues")
  String issue(
      @PathVariable long id,
      @RequestParam int version,
      @RequestParam String note,
      @ModelAttribute("currentActor") Actor actor) {
    bills.reportIssue(id, version, note, actor);
    return redirect(id, actor);
  }

  @PostMapping("/admin/bills/{id}/issues/{issue}/incident")
  String openIssue(
      @PathVariable long id,
      @PathVariable long issue,
      @ModelAttribute("currentActor") Actor actor) {
    return "redirect:/admin/incidents/" + incidents.openBillIssue(id, issue, actor);
  }

  @PostMapping("/admin/bills/{id}/review")
  String review(
      @PathVariable long id,
      @RequestParam int version,
      @RequestParam long feedbackId,
      @RequestParam Decision decision,
      @RequestParam String basis,
      @ModelAttribute("currentActor") Actor actor) {
    bills.review(id, version, feedbackId, decision, basis, actor);
    return redirect(id, actor);
  }

  @GetMapping({
    "/resident/bills/{id}/receipts/{feedbackId}",
    "/admin/bills/{id}/receipts/{feedbackId}"
  })
  ResponseEntity<Resource> receipt(
      @PathVariable long id,
      @PathVariable long feedbackId,
      @ModelAttribute("currentActor") Actor actor) {
    var receipt = queries.receipt(id, feedbackId, actor);
    String extension = receipt.mediaType().equals("image/png") ? ".png" : ".jpg";
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(receipt.mediaType()))
        .cacheControl(CacheControl.noStore())
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment()
                .filename("utility-receipt-" + feedbackId + extension)
                .build()
                .toString())
        .body(photos.read(receipt.key()));
  }

  private String redirect(long id, Actor actor) {
    return "redirect:" + base(actor) + "/" + id;
  }

  private String base(Actor actor) {
    return actor.role() == Role.ADMIN ? "/admin/bills" : "/resident/bills";
  }
}
