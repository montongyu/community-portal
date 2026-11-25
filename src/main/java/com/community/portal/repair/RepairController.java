package com.community.portal.repair;

import com.community.portal.bill.WorkflowNotices;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.BusinessList;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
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
import org.springframework.web.server.ResponseStatusException;

@Controller
public class RepairController {
  private final RepairService repairs;
  private final PublicRepairTracking tracking;
  private final RepairHandoffs handoffs;
  private final PartnerDirectory directory;

  public RepairController(
      RepairService repairs,
      PublicRepairTracking tracking,
      RepairHandoffs handoffs,
      PartnerDirectory directory) {
    this.repairs = repairs;
    this.tracking = tracking;
    this.handoffs = handoffs;
    this.directory = directory;
  }

  @GetMapping({"/resident/repairs", "/admin/repairs", "/partner/repairs"})
  String list(
      @ModelAttribute BusinessList.Request browse,
      @RequestParam(required = false) RepairService.Work work,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    model.addAttribute("repairBase", base(actor));
    model.addAttribute("workFilter", work);
    var page = repairs.list(browse, actor, work);
    model.addAttribute("businessPage", page);
    model.addAttribute("orders", page.entries());
    model.addAttribute(
        "followedPublicRepairs",
        actor.role() == Role.RESIDENT ? tracking.followed(actor) : List.of());
    return "repair/list";
  }

  @GetMapping({"/resident/repairs/new", "/resident/repairs/public-drainage"})
  String form(
      jakarta.servlet.http.HttpServletRequest request,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    boolean drainage = request.getServletPath().endsWith("/public-drainage");
    model.addAttribute("publicDrainage", drainage);
    model.addAttribute(
        "facilities",
        repairs.selectableFacilities(
            drainage ? RepairCategory.DRAINAGE : RepairCategory.LIGHTING, actor));
    return "repair/new";
  }

  @PostMapping({"/resident/repairs", "/resident/repairs/public-drainage"})
  String submit(
      jakarta.servlet.http.HttpServletRequest request,
      @RequestParam(required = false) Long facilityId,
      @RequestParam(defaultValue = "") String locationDetails,
      @RequestParam String description,
      @RequestParam(defaultValue = "") String impactScope,
      @RequestParam MultipartFile photo,
      @ModelAttribute("currentActor") Actor actor) {
    var category =
        request.getServletPath().endsWith("/public-drainage")
            ? RepairCategory.DRAINAGE
            : RepairCategory.LIGHTING;
    return redirect(
        repairs.submit(
            category, facilityId, locationDetails, description, impactScope, photo, actor),
        actor);
  }

  @GetMapping("/resident/repairs/book/{category}")
  String booking(
      @PathVariable RepairCategory category,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    if (!category.privateService) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到对应的便民预约。");
    }
    return bookingPage(category, actor, repairs.checkFee(actor), null, model);
  }

  @PostMapping("/resident/repairs/book/{category}")
  String book(
      @PathVariable RepairCategory category,
      RepairBookings.Form form,
      @RequestParam(required = false) BigDecimal expectedCheckFee,
      @ModelAttribute("currentActor") Actor actor,
      Model model,
      jakarta.servlet.http.HttpServletResponse response) {
    try {
      return redirect(repairs.book(category, form, expectedCheckFee, actor), actor);
    } catch (RepairFees.CheckFeeChanged changed) {
      response.setStatus(HttpStatus.CONFLICT.value());
      model.addAttribute("checkFeeChanged", changed.current != null);
      return bookingPage(category, actor, changed.current, form, model);
    }
  }

  private String bookingPage(
      RepairCategory category,
      Actor actor,
      BigDecimal price,
      RepairBookings.Form form,
      Model model) {
    model.addAttribute("category", category);
    model.addAttribute("subjects", repairs.bookingSubjects(actor));
    model.addAttribute("checkFee", price);
    model.addAttribute("bookingForm", form);
    return "repair/booking";
  }

  @GetMapping({"/resident/repairs/{id}", "/admin/repairs/{id}", "/partner/repairs/{id}"})
  String detail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    var detail = repairs.detail(id, actor);
    var order = detail.order();
    long primary = tracking.canonical(id);
    model.addAttribute(
        "workflowTone",
        com.community.portal.web.PortalView.classify(
                "repair", primary == id ? order.getStatus().name() : "MERGED")
            .css());
    boolean admin = actor.role() == Role.ADMIN;
    model.addAttribute("detail", detail);
    model.addAttribute(
        "progress",
        RepairProgress.detail(
            detail, primary, primary == id ? null : tracking.mergedAt(id), actor.role()));
    if (model.getAttribute("workflowSource") instanceof WorkflowNotices.Source source) {
      if (source.matches("repair:new:")) {
        model.addAttribute(
            "workflowProcessed", primary != id || order.getStatus() != RepairStatus.SUBMITTED);
      } else if (source.matches("repair:inspect:")) {
        model.addAttribute(
            "workflowProcessed",
            primary != id || order.getStatus() != RepairStatus.AWAITING_INSPECTION);
      }
      Long quoteId = source.item("REPAIR_QUOTE:");
      detail.quotes().stream()
          .filter(quote -> quoteId != null && quote.id() == quoteId)
          .findFirst()
          .ifPresent(
              quote -> {
                model.addAttribute(
                    "workflowProcessed",
                    primary != id
                        || quote.decision() != null
                        || order.getStatus() != RepairStatus.ASSIGNED
                        || quote.roundNo() != order.getRoundNo());
                model.addAttribute("workflowReference", "#quote-" + quote.id());
              });
    }
    model.addAttribute("primaryRepair", primary);
    model.addAttribute(
        "similarPublicRepairs",
        order.getCategory().privateService ? List.of() : tracking.similar(order, actor));
    model.addAttribute("mergedReports", admin ? tracking.merges(id, actor) : List.of());
    model.addAttribute("handoffHistory", admin ? handoffs.history(id) : List.of());
    model.addAttribute(
        "handoffCandidates",
        admin
                && primary == id
                && order.getAssigneeAccountId() != null
                && (order.getStatus() == RepairStatus.ASSIGNED
                    || order.getStatus() == RepairStatus.AWAITING_INSPECTION)
            ? directory.candidates(order, actor).stream()
                .filter(p -> p.id() != order.getAssigneeAccountId())
                .toList()
            : List.of());
    model.addAttribute("feedbackConclusions", RepairFeedback.Conclusion.values());
    model.addAttribute("canReopen", admin && repairs.canReopen(id));
    model.addAttribute("repairBase", base(actor));
    return "repair/detail";
  }

  @GetMapping("/resident/repairs/{id}/public")
  String publicDetail(
      @PathVariable long id,
      @ModelAttribute("currentActor") Actor actor,
      Model model,
      org.springframework.web.servlet.mvc.support.RedirectAttributes redirect) {
    var detail = tracking.detail(id, actor);
    if (detail.order().id() != id) {
      if (model.getAttribute("workflowSource") instanceof WorkflowNotices.Source) {
        redirect.addFlashAttribute("workflowArchiveNotice", true);
      }
      return publicRedirect(detail.order().id());
    }
    model.addAttribute("publicRepair", detail);
    model.addAttribute("progress", RepairProgress.publicDetail(detail));
    return "repair/public";
  }

  @PostMapping("/resident/repairs/{id}/public/follow")
  String follow(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    return publicRedirect(tracking.follow(id, actor));
  }

  @PostMapping("/resident/repairs/{id}/public/notes")
  String addNote(
      @PathVariable long id,
      @RequestParam String note,
      @ModelAttribute("currentActor") Actor actor) {
    return publicRedirect(tracking.addNote(id, note, actor));
  }

  @PostMapping("/resident/repairs/{id}/public/feedback")
  String publicFeedback(
      @PathVariable long id,
      @RequestParam RepairFeedback.Kind kind,
      @RequestParam(required = false) Integer rating,
      @RequestParam String note,
      @ModelAttribute("currentActor") Actor actor) {
    repairs.publicReport(id, kind, rating, note, actor);
    return publicRedirect(id);
  }

  @PostMapping("/admin/repairs/{id}/merge")
  String merge(
      @PathVariable long id,
      @RequestParam long primaryId,
      @RequestParam String note,
      @ModelAttribute("currentActor") Actor actor) {
    return redirect(tracking.merge(id, primaryId, note, actor), actor);
  }

  @PostMapping("/admin/repairs/{id}/handoff")
  String handoff(
      @PathVariable long id,
      @RequestParam long previousId,
      @RequestParam long assigneeId,
      @RequestParam String note,
      @ModelAttribute("currentActor") Actor actor) {
    repairs.handoff(id, previousId, assigneeId, note, actor);
    return redirect(id, actor);
  }

  private String publicRedirect(long id) {
    return "redirect:/resident/repairs/" + id + "/public";
  }

  @PostMapping("/admin/repairs/{id}/accept")
  String accept(
      @PathVariable long id,
      @RequestParam String note,
      @ModelAttribute("currentActor") Actor actor) {
    repairs.accept(id, note, actor);
    return redirect(id, actor);
  }

  @PostMapping("/admin/repairs/{id}/assign")
  String assign(
      @PathVariable long id,
      @RequestParam long assigneeId,
      @ModelAttribute("currentActor") Actor actor) {
    repairs.assign(id, assigneeId, actor);
    return redirect(id, actor);
  }

  @PostMapping("/partner/repairs/{id}/result")
  String result(
      @PathVariable long id,
      @RequestParam String note,
      @RequestParam(required = false) MultipartFile photo,
      @ModelAttribute("currentActor") Actor actor) {
    repairs.result(id, note, photo, actor);
    return redirect(id, actor);
  }

  @PostMapping({"/admin/repairs/{id}/inspect", "/resident/repairs/{id}/inspect"})
  String inspect(
      @PathVariable long id,
      @RequestParam String note,
      @ModelAttribute("currentActor") Actor actor) {
    repairs.inspect(id, note, actor);
    return redirect(id, actor);
  }

  @PostMapping("/partner/repairs/{id}/quote")
  String propose(
      @PathVariable long id,
      @RequestParam RepairFees.Kind kind,
      @RequestParam(required = false) BigDecimal amount,
      @RequestParam String note,
      @ModelAttribute("currentActor") Actor actor) {
    repairs.propose(id, kind, amount, note, actor);
    return redirect(id, actor);
  }

  @PostMapping({
    "/admin/repairs/{id}/quotes/{quote}/decide",
    "/resident/repairs/{id}/quotes/{quote}/decide"
  })
  String decide(
      @PathVariable long id,
      @PathVariable long quote,
      @RequestParam RepairFees.Decision decision,
      @ModelAttribute("currentActor") Actor actor) {
    repairs.decideQuote(id, quote, decision, actor);
    return redirect(id, actor);
  }

  @PostMapping("/partner/repairs/{id}/begin")
  String begin(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    repairs.begin(id, actor);
    return redirect(id, actor);
  }

  @PostMapping("/resident/repairs/{id}/feedback")
  String feedback(
      @PathVariable long id,
      @RequestParam RepairFeedback.Kind kind,
      @RequestParam(required = false) Integer rating,
      @RequestParam String note,
      @ModelAttribute("currentActor") Actor actor) {
    repairs.report(id, kind, rating, note, actor);
    return redirect(id, actor);
  }

  @PostMapping("/admin/repairs/{id}/feedback/{entry}/respond")
  String respond(
      @PathVariable long id,
      @PathVariable long entry,
      @RequestParam String note,
      @RequestParam(defaultValue = "false") boolean reopen,
      @RequestParam(required = false) RepairFeedback.Conclusion conclusion,
      @ModelAttribute("currentActor") Actor actor) {
    repairs.respond(id, entry, note, reopen, conclusion, actor);
    return redirect(id, actor);
  }

  @GetMapping({
    "/resident/repairs/{id}/photos/{photoId}",
    "/admin/repairs/{id}/photos/{photoId}",
    "/partner/repairs/{id}/photos/{photoId}"
  })
  ResponseEntity<Resource> photo(
      @PathVariable long id,
      @PathVariable long photoId,
      @ModelAttribute("currentActor") Actor actor) {
    var attachment = repairs.photo(id, photoId, actor);
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(attachment.mediaType()))
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.inline().filename(attachment.filename()).build().toString())
        .body(attachment.resource());
  }

  private String base(Actor actor) {
    return actor.role().getPath() + "/repairs";
  }

  private String redirect(long id, Actor actor) {
    return "redirect:" + base(actor) + "/" + id;
  }
}
