package com.community.portal.bill;

import com.community.portal.bill.IncidentTypes.Category;
import com.community.portal.bill.IncidentTypes.Filter;
import com.community.portal.bill.IncidentTypes.Outcome;
import com.community.portal.bill.IncidentTypes.Registration;
import com.community.portal.bill.IncidentTypes.Severity;
import com.community.portal.bill.IncidentTypes.Source;
import com.community.portal.bill.IncidentTypes.Status;
import com.community.portal.bill.IncidentTypes.Update;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.ImageStorage;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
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
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
class IncidentController {
  private final IncidentCases cases;
  private final IncidentSources sources;
  private final ManualUtilityReminders reminders;
  private final ImageStorage images;
  private final ZoneId zone;

  IncidentController(
      IncidentCases cases,
      IncidentSources sources,
      ManualUtilityReminders reminders,
      ImageStorage images,
      ZoneId zone) {
    this.cases = cases;
    this.sources = sources;
    this.reminders = reminders;
    this.images = images;
    this.zone = zone;
  }

  @GetMapping({"/admin/incidents", "/resident/incidents"})
  String list(Filter filter, @ModelAttribute("currentActor") Actor actor, Model model) {
    boolean admin = actor.role() == Role.ADMIN;
    model.addAttribute("admin", admin);
    model.addAttribute("base", base(actor));
    model.addAttribute("filter", filter);
    model.addAttribute("incidents", cases.list(filter, actor));
    if (admin) {
      model.addAttribute("sources", Source.values());
      model.addAttribute(
          "businessSources",
          java.util.Arrays.stream(Source.values())
              .filter(source -> source != Source.UTILITY_MANUAL)
              .toList());
      model.addAttribute("severities", Severity.values());
      model.addAttribute("handlers", cases.historicalHandlers(actor));
      model.addAttribute("statuses", Status.values());
    }
    return "incident/list";
  }

  @GetMapping({"/admin/incidents/{id}", "/resident/incidents/{id}"})
  String detail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    boolean admin = actor.role() == Role.ADMIN;
    var detail = cases.detail(id, actor);
    model.addAttribute("admin", admin);
    model.addAttribute("base", base(actor));
    model.addAttribute("incident", detail.incident());
    model.addAttribute("events", detail.events());
    model.addAttribute("origin", detail.origin());
    if (admin) {
      model.addAttribute("handlers", reminders.handlers(actor));
      model.addAttribute("actions", detail.incident().status().available());
    } else {
      model.addAttribute("outcomes", Outcome.values());
      model.addAttribute("feedbackAllowed", cases.feedbackAllowed(detail.incident(), actor));
    }
    return "incident/detail";
  }

  @GetMapping("/admin/utility-reminders/{id}/incident")
  String form(@PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    var reminder = reminders.adminReminder(id, actor, false);
    var existing = cases.linked(id, actor);
    if (existing != null) {
      return redirect(existing, actor);
    }
    cases.requireTransferable(reminder);
    model.addAttribute("reminder", reminder);
    registration(
        model,
        Source.UTILITY_MANUAL,
        id,
        "/admin/utility-reminders/" + id,
        "/admin/utility-reminders/" + id + "/incident",
        reminder.category() == ManualUtilityReminders.Category.OUTAGE_CHECK
            ? Category.OUTAGE_CHECK
            : Category.ASSISTANCE);
    model.addAttribute("transferable", true);
    return "incident/new";
  }

  @PostMapping("/admin/utility-reminders/{id}/incident")
  String create(
      @PathVariable long id,
      Registration form,
      @RequestParam(required = false) MultipartFile attachment,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    return created(
        cases.create(Source.UTILITY_MANUAL, id, form, attachment, actor), actor, redirect);
  }

  @GetMapping("/admin/incidents/origins")
  String lookup(
      @RequestParam Source source,
      @RequestParam long sourceId,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    return "redirect:"
        + (source == Source.UTILITY_MANUAL
            ? "/admin/utility-reminders/" + sourceId
            : "/admin/incidents/origins/" + source + "/" + sourceId);
  }

  @GetMapping("/admin/incidents/origins/{source}/{id}")
  String business(
      @PathVariable Source source,
      @PathVariable long id,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    actor.requireRole(Role.ADMIN);
    if (source == Source.UTILITY_MANUAL) {
      return "redirect:/admin/utility-reminders/" + id;
    }
    if (source == Source.UTILITY_BILL) {
      var issue = sources.billIssue(id, actor, false);
      return "redirect:/admin/bills/" + issue.billId() + "#bill-issue-" + id;
    }
    var record = sources.record(source, id, actor, false);
    String path = "/admin/incidents/origins/" + source + "/" + id;
    registration(
        model,
        source,
        id,
        source == Source.REPAIR ? "/admin/repairs/" + id : "/admin/incidents",
        path,
        source.categories().getFirst());
    model.addAttribute("origin", sources.origin(source, record, actor));
    model.addAttribute("references", cases.references(source.name(), id, actor));
    model.addAttribute("transferable", sources.transferable(source, record));
    model.addAttribute("blockedReason", sources.blockedReason(source));
    return "incident/new";
  }

  @PostMapping("/admin/incidents/origins/{source}/{id}")
  String createBusiness(
      @PathVariable Source source,
      @PathVariable long id,
      Registration form,
      @RequestParam(required = false) MultipartFile attachment,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    return created(cases.create(source, id, form, attachment, actor), actor, redirect);
  }

  private void registration(
      Model model, Source source, long id, String returnUrl, String formUrl, Category category) {
    model.addAttribute("source", source);
    model.addAttribute("sourceId", id);
    model.addAttribute("returnUrl", returnUrl);
    model.addAttribute("formUrl", formUrl);
    model.addAttribute("categories", source.categories());
    model.addAttribute("severities", Severity.values());
    model.addAttribute("defaultCategory", category);
    model.addAttribute("now", LocalDateTime.now(zone).truncatedTo(ChronoUnit.MINUTES));
  }

  private String created(IncidentCases.Created created, Actor actor, RedirectAttributes redirect) {
    redirect.addFlashAttribute(
        "notice", (created.existing() ? "已关联异常 #" : "已登记异常 #") + created.id());
    return redirect(created.id(), actor);
  }

  @PostMapping("/admin/incidents/{id}/actions")
  String action(
      @PathVariable long id,
      Update form,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    cases.update(id, form, actor);
    redirect.addFlashAttribute("notice", "已保存处理记录。");
    return redirect(id, actor);
  }

  @PostMapping("/resident/incidents/{id}/feedback")
  String feedback(
      @PathVariable long id,
      @RequestParam int revision,
      @RequestParam Outcome outcome,
      @RequestParam String note,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    cases.feedback(id, revision, outcome, note, actor);
    redirect.addFlashAttribute("notice", "已提交异常反馈。");
    return redirect(id, actor);
  }

  @GetMapping({"/admin/incidents/{id}/attachment", "/resident/incidents/{id}/attachment"})
  ResponseEntity<Resource> attachment(
      @PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    var attachment = cases.attachment(id, actor);
    String extension = attachment.mediaType().equals("image/png") ? ".png" : ".jpg";
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(attachment.mediaType()))
        .cacheControl(CacheControl.noStore())
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.inline().filename("incident-" + id + extension).build().toString())
        .body(images.read(attachment.key()));
  }

  private static String base(Actor actor) {
    return actor.role().getPath() + "/incidents";
  }

  private static String redirect(long id, Actor actor) {
    return "redirect:" + base(actor) + "/" + id;
  }
}
