package com.community.portal.bill;

import com.community.portal.bill.IncidentTypes.Severity;
import com.community.portal.bill.IncidentTypes.Source;
import com.community.portal.bill.ManualUtilityReminders.Category;
import com.community.portal.bill.ManualUtilityReminders.CheckForm;
import com.community.portal.bill.ManualUtilityReminders.Detail;
import com.community.portal.bill.ManualUtilityReminders.Outcome;
import com.community.portal.bill.ManualUtilityReminders.Person;
import com.community.portal.bill.ManualUtilityReminders.Registration;
import com.community.portal.bill.ManualUtilityReminders.Reminder;
import com.community.portal.bill.ManualUtilityReminders.SendResult;
import com.community.portal.bill.ManualUtilityReminders.Status;
import com.community.portal.household.HouseholdService.Utility;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import jakarta.servlet.http.HttpSession;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/admin/utility-reminders")
public class MobileAdminReminderController {
  private final ManualUtilityReminders reminders;
  private final ReminderBatches batches;
  private final BillQueries bills;
  private final IncidentCases incidents;
  private final ZoneId zone;

  MobileAdminReminderController(
      ManualUtilityReminders reminders,
      ReminderBatches batches,
      BillQueries bills,
      IncidentCases incidents,
      ZoneId zone) {
    this.reminders = reminders;
    this.batches = batches;
    this.bills = bills;
    this.incidents = incidents;
    this.zone = zone;
  }

  record Option(String id, String label) {}

  record Account(long id, String kindLabel, String accountNumber) {}

  record Options(
      List<Account> accounts,
      List<Option> categories,
      List<Option> statuses,
      List<Option> outcomes,
      String localTime,
      String timeZone) {}

  record ReminderList(List<Reminder> entries) {}

  record ReminderDetail(
      Detail detail, List<Person> handlers, Long incidentId, boolean canTransfer) {}

  record TransferOptions(
      Long incidentId,
      List<Option> categories,
      List<Option> severities,
      String defaultCategory,
      String localTime) {}

  record TransferResult(long incidentId, boolean existing) {}

  record Sent(SendResult result, ReminderDetail reminder) {}

  record BatchInput(List<Long> ids, Registration form) {}

  record BatchPreview(UUID key, List<Account> accounts, List<ReminderBatches.Result> skipped) {}

  record BatchConfirmation(UUID key, boolean confirmed) {}

  record BatchResult(List<ReminderBatches.Result> results) {}

  @GetMapping("/options")
  Options options(@ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    return new Options(
        bills.accounts(actor).stream().map(MobileAdminReminderController::account).toList(),
        Arrays.stream(Category.values()).map(s -> new Option(s.name(), s.label)).toList(),
        Arrays.stream(Status.values()).map(s -> new Option(s.name(), s.label)).toList(),
        Arrays.stream(Outcome.values()).map(s -> new Option(s.name(), s.label)).toList(),
        LocalDateTime.now(zone).truncatedTo(ChronoUnit.MINUTES).toString(),
        zone.getId());
  }

  @GetMapping
  ReminderList list(
      @RequestParam(required = false) Long accountId,
      @RequestParam(required = false) Category category,
      @RequestParam(required = false) Status status,
      @ModelAttribute("currentActor") Actor actor) {
    return new ReminderList(reminders.list(accountId, category, status, actor));
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  ReminderDetail register(
      @RequestBody Registration input, @ModelAttribute("currentActor") Actor actor) {
    return load(reminders.register(input, actor), actor);
  }

  @GetMapping("/{id}")
  ReminderDetail detail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    return load(id, actor);
  }

  @PostMapping("/{id}/send")
  Sent send(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    var result = reminders.send(id, actor);
    return new Sent(result, load(id, actor));
  }

  @PostMapping("/{id}/checks")
  ReminderDetail check(
      @PathVariable long id,
      @RequestBody CheckForm input,
      @ModelAttribute("currentActor") Actor actor) {
    reminders.check(id, input, actor);
    return load(id, actor);
  }

  @GetMapping("/{id}/incident")
  TransferOptions transferOptions(
      @PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    var reminder = reminders.adminReminder(id, actor, false);
    Long existing = incidents.linked(id, actor);
    if (existing != null) {
      return new TransferOptions(existing, List.of(), List.of(), null, null);
    }
    incidents.requireTransferable(reminder);
    return new TransferOptions(
        null,
        Source.UTILITY_MANUAL.categories().stream()
            .map(c -> new Option(c.name(), c.label))
            .toList(),
        Arrays.stream(Severity.values()).map(s -> new Option(s.name(), s.label)).toList(),
        IncidentCases.manualDefaultCategory(reminder).name(),
        LocalDateTime.now(zone).truncatedTo(ChronoUnit.MINUTES).toString());
  }

  @PostMapping(value = "/{id}/incident", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  TransferResult transfer(
      @PathVariable long id,
      @ModelAttribute IncidentTypes.Registration form,
      @RequestParam(required = false) MultipartFile attachment,
      @ModelAttribute("currentActor") Actor actor) {
    var created = incidents.create(Source.UTILITY_MANUAL, id, form, attachment, actor);
    return new TransferResult(created.id(), created.existing());
  }

  @PostMapping("/batch/preview")
  BatchPreview preview(
      @RequestBody BatchInput input,
      @ModelAttribute("currentActor") Actor actor,
      HttpSession session) {
    var pending = batches.preview(input.ids(), input.form(), actor, session);
    return new BatchPreview(
        pending.key(),
        pending.accounts().stream().map(MobileAdminReminderController::account).toList(),
        pending.skipped());
  }

  @PostMapping("/batch")
  BatchResult generate(
      @RequestBody BatchConfirmation input,
      @ModelAttribute("currentActor") Actor actor,
      HttpSession session) {
    return new BatchResult(batches.createDrafts(input.key(), input.confirmed(), actor, session));
  }

  private ReminderDetail load(long id, Actor actor) {
    var detail = reminders.detail(id, actor);
    Long existing = incidents.linked(id, actor);
    return new ReminderDetail(
        detail,
        reminders.handlers(actor),
        existing,
        existing == null && IncidentCases.transferable(detail.reminder()));
  }

  private static Account account(Utility account) {
    return new Account(account.id(), account.kind().label, account.accountNumber());
  }
}
