package com.community.portal.repair;

import com.community.portal.identity.Actor;
import java.math.BigDecimal;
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

  public RepairController(RepairService repairs) {
    this.repairs = repairs;
  }

  @GetMapping({"/resident/repairs", "/admin/repairs", "/partner/repairs"})
  String list(@ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("repairBase", base(actor));
    model.addAttribute("orders", repairs.list(actor));
    return "repair/list";
  }

  @GetMapping({"/resident/repairs/new", "/resident/repairs/public-drainage"})
  String form(
      @ModelAttribute("currentActor") Actor actor,
      jakarta.servlet.http.HttpServletRequest request,
      Model model) {
    boolean drainage = request.getServletPath().endsWith("/public-drainage");
    model.addAttribute("publicDrainage", drainage);
    model.addAttribute("facilities", repairs.facilities(actor, drainage));
    return "repair/new";
  }

  @PostMapping("/resident/repairs")
  String submit(
      @RequestParam long facilityId,
      @RequestParam(defaultValue = "") String locationDetails,
      @RequestParam String description,
      @RequestParam(defaultValue = "") String impactScope,
      @RequestParam MultipartFile photo,
      @ModelAttribute("currentActor") Actor actor) {
    return redirect(
        repairs.submit(facilityId, locationDetails, description, impactScope, photo, actor), actor);
  }

  @GetMapping("/resident/repairs/book/{category}")
  String booking(
      @PathVariable RepairCategory category,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    if (!category.privateService) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到对应的便民预约。");
    }
    model.addAttribute("category", category);
    model.addAttribute("subjects", repairs.bookingSubjects(actor));
    model.addAttribute("checkFee", repairs.demoCheckFee());
    return "repair/booking";
  }

  @PostMapping("/resident/repairs/book/{category}")
  String book(
      @PathVariable RepairCategory category,
      RepairBookings.Form form,
      @ModelAttribute("currentActor") Actor actor) {
    return redirect(repairs.book(category, form, actor), actor);
  }

  @GetMapping({"/resident/repairs/{id}", "/admin/repairs/{id}", "/partner/repairs/{id}"})
  String detail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("detail", repairs.detail(id, actor));
    model.addAttribute("repairBase", base(actor));
    return "repair/detail";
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
      @ModelAttribute("currentActor") Actor actor) {
    repairs.respond(id, entry, note, reopen, actor);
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
