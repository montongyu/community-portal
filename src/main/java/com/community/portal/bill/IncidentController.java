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
  private final ManualUtilityReminders reminders;
  private final ImageStorage images;
  private final ZoneId zone;

  IncidentController(
      IncidentCases cases, ManualUtilityReminders reminders, ImageStorage images, ZoneId zone) {
    this.cases = cases;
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
    if (admin) {
      model.addAttribute("handlers", reminders.handlers(actor));
      model.addAttribute("actions", detail.incident().status().available());
    } else {
      model.addAttribute("outcomes", Outcome.values());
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
    model.addAttribute("categories", Category.values());
    model.addAttribute("severities", Severity.values());
    model.addAttribute(
        "defaultCategory",
        reminder.category() == ManualUtilityReminders.Category.OUTAGE_CHECK
            ? Category.OUTAGE_CHECK
            : Category.ASSISTANCE);
    model.addAttribute("now", LocalDateTime.now(zone).truncatedTo(ChronoUnit.MINUTES));
    return "incident/new";
  }

  @PostMapping("/admin/utility-reminders/{id}/incident")
  String create(
      @PathVariable long id,
      Registration form,
      @RequestParam(required = false) MultipartFile attachment,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    var created = cases.create(id, form, attachment, actor);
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
