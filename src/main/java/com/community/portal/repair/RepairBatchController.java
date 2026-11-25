package com.community.portal.repair;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.FormText;
import jakarta.servlet.http.HttpSession;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

@Controller
class RepairBatchController {
  static final String SESSION_KEY = RepairBatchController.class.getName();

  enum Operation {
    ACCEPT("批量受理", RepairStatus.SUBMITTED),
    ASSIGN("批量派单", RepairStatus.ACCEPTED);
    public final String label;
    private final RepairStatus state;

    Operation(String label, RepairStatus state) {
      this.label = label;
      this.state = state;
    }
  }

  record Result(long id, String label, String outcome, String reason, String href) {}

  record Pending(
      UUID key,
      long actor,
      long community,
      Instant expires,
      Operation operation,
      String note,
      List<RepairService.BatchCandidate> rows,
      List<PartnerDirectory.Partner> partners,
      List<Result> skipped) {}

  private final RepairService repairs;

  RepairBatchController(RepairService repairs) {
    this.repairs = repairs;
  }

  @PostMapping("/admin/repairs/batch/preview")
  String preview(
      @RequestParam List<Long> ids,
      @RequestParam Operation operation,
      @RequestParam(defaultValue = "") String note,
      @ModelAttribute("currentActor") Actor actor,
      HttpSession session,
      Model model) {
    actor.requireRole(Role.ADMIN);
    if (ids.isEmpty() || ids.size() > 20) throw invalid("每次请选择 1 至 20 条工单。");
    if (operation == Operation.ACCEPT) note = FormText.required(note, "受理说明", 1200);
    var rows = new ArrayList<RepairService.BatchCandidate>();
    var skipped = new ArrayList<Result>();
    List<PartnerDirectory.Partner> shared = null;
    for (long id : new LinkedHashSet<>(ids)) {
      try {
        var row = repairs.batchCandidate(id, operation.state, actor);
        if (operation == Operation.ASSIGN && row.partners().isEmpty()) {
          skipped.add(result(id, row.label(), "跳过", "当前无符合类别及时间条件的合作人员。", true));
          continue;
        }
        rows.add(row);
        if (shared == null) {
          shared = new ArrayList<>(row.partners());
        } else {
          var allowed = row.partners().stream().map(PartnerDirectory.Partner::id).toList();
          shared.removeIf(partner -> !allowed.contains(partner.id()));
        }
      } catch (ResponseStatusException failure) {
        if (!failure.getStatusCode().is4xxClientError()) throw failure;
        skipped.add(result(id, "", "跳过", failure.getReason(), false));
      }
    }
    var pending =
        new Pending(
            UUID.randomUUID(),
            actor.accountId(),
            actor.communityId(),
            Instant.now().plusSeconds(900),
            operation,
            note,
            List.copyOf(rows),
            shared == null ? List.of() : List.copyOf(shared),
            List.copyOf(skipped));
    session.setAttribute(SESSION_KEY, pending);
    model.addAttribute("batch", pending);
    return "repair/batch";
  }

  @PostMapping("/admin/repairs/batch")
  String apply(
      @RequestParam UUID key,
      @RequestParam(required = false) Long assignee,
      @RequestParam(defaultValue = "false") boolean confirmed,
      @ModelAttribute("currentActor") Actor actor,
      HttpSession session,
      Model model) {
    actor.requireRole(Role.ADMIN);
    if (!(session.getAttribute(SESSION_KEY) instanceof Pending pending)
        || pending.actor() != actor.accountId()
        || pending.community() != actor.communityId()
        || !pending.key().equals(key)
        || !pending.expires().isAfter(Instant.now())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "批量确认已失效，请重新选择工单。");
    }
    if (!confirmed || pending.rows().isEmpty()) throw invalid("请先核对并确认批量影响。");
    if (pending.operation() == Operation.ASSIGN
        && (assignee == null || pending.partners().stream().noneMatch(p -> p.id() == assignee))) {
      throw invalid("请选择符合这一批工单条件的接手人。");
    }
    var results = new ArrayList<>(pending.skipped());
    for (var row : pending.rows()) {
      try {
        repairs.applyBatch(
            row.id(), row.version(), pending.operation().state, pending.note(), assignee, actor);
        results.add(result(row.id(), row.label(), "成功", "已按原流程登记。", true));
      } catch (AccessDeniedException denied) {
        results.add(result(row.id(), "", "跳过", "当前账号已无权处理此记录。", false));
      } catch (ResponseStatusException failure) {
        if (!failure.getStatusCode().is4xxClientError()) throw failure;
        int status = failure.getStatusCode().value();
        boolean visible = status != 404 && status != 403;
        String outcome = status == 409 ? "跳过" : "失败";
        results.add(
            result(row.id(), visible ? row.label() : "", outcome, failure.getReason(), visible));
      }
    }
    model.addAttribute("title", pending.operation().label + "结果");
    model.addAttribute("back", "/admin/repairs");
    model.addAttribute("results", results);
    return "shared/batch-result";
  }

  private static Result result(long id, String label, String outcome, String reason, boolean link) {
    return new Result(id, label, outcome, reason, link ? "/admin/repairs/" + id : null);
  }

  private static ResponseStatusException invalid(String reason) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
  }
}
