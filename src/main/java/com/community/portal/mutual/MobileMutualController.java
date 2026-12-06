package com.community.portal.mutual;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(SecurityConfig.MOBILE)
public class MobileMutualController {
  private static final DateTimeFormatter DATE_TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

  private final MutualBank bank;
  private final MutualGifts gifts;
  private final ZoneId zone;

  MobileMutualController(MutualBank bank, MutualGifts gifts, ZoneId zone) {
    this.bank = bank;
    this.gifts = gifts;
    this.zone = zone;
  }

  record Option(String id, String label) {}

  record TaskView(
      long id,
      String title,
      String description,
      String category,
      String categoryLabel,
      BigDecimal hours,
      String location,
      String neededBefore,
      String contactName,
      String contactPhone,
      String status,
      String statusLabel,
      long authorId,
      String authorName,
      Long claimerId,
      String claimerName,
      String createdAt,
      boolean mine) {}

  record LedgerEntryView(
      long id, String createdAt, BigDecimal hours, String kind, String note, String peer) {}

  record AwardView(
      long id,
      String accountName,
      int rankNo,
      BigDecimal hours,
      String notifiedAt,
      String claimedAt,
      boolean claimed) {}

  record GiftsView(
      String period,
      BigDecimal monthHours,
      int monthRank,
      int rankedCount,
      int topN,
      String prize,
      List<AwardView> awards) {}

  record ResidentBoardView(
      BigDecimal balance,
      BigDecimal earnedHours,
      int completedCount,
      int score,
      MutualBank.ContactDefaults contactDefaults,
      List<Option> categories,
      List<TaskView> open,
      List<TaskView> claimed,
      List<TaskView> mine,
      List<LedgerEntryView> entries,
      GiftsView gifts) {}

  record PublishInput(
      String title,
      String description,
      String category,
      BigDecimal hours,
      String contactName,
      String contactPhone,
      String location,
      String neededBefore) {}

  record PeriodView(long id, String period, int topN, String prize, String createdAt) {}

  record BoardRowView(
      int rank,
      long accountId,
      String name,
      BigDecimal hours,
      Long awardId,
      String notifiedAt,
      String claimedAt,
      boolean claimed) {}

  record AdminGiftsView(
      String period,
      int topN,
      String prize,
      List<MutualGifts.RankRow> ranking,
      PeriodView published,
      List<AwardView> awards,
      List<BoardRowView> rows,
      boolean locked,
      long pendingRedemptions,
      Integer awardedCount) {}

  record IssueInput(String period, int topN, String prize) {}

  @GetMapping("/mutual")
  ResidentBoardView board(@ModelAttribute("currentActor") Actor actor) {
    return buildResidentBoard(actor);
  }

  @PostMapping("/mutual")
  @ResponseStatus(HttpStatus.CREATED)
  ResidentBoardView publish(
      @RequestBody(required = false) PublishInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (input == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写互助需求信息。");
    }
    MutualBank.Category cat = parseCategory(input.category());
    LocalDate neededBefore = parseDate(input.neededBefore());
    bank.publish(
        new MutualBank.PublishForm(
            input.title(),
            input.description(),
            cat,
            input.hours(),
            input.location(),
            neededBefore,
            input.contactName(),
            input.contactPhone()),
        actor);
    return buildResidentBoard(actor);
  }

  @PostMapping("/mutual/{id}/claim")
  ResidentBoardView claim(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    bank.claim(id, actor);
    return buildResidentBoard(actor);
  }

  @PostMapping("/mutual/{id}/unclaim")
  ResidentBoardView unclaim(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    bank.unclaim(id, actor);
    return buildResidentBoard(actor);
  }

  @PostMapping("/mutual/{id}/finish")
  ResidentBoardView finish(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    bank.finish(id, actor);
    return buildResidentBoard(actor);
  }

  @PostMapping("/mutual/{id}/confirm")
  ResidentBoardView confirm(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    bank.confirm(id, actor);
    return buildResidentBoard(actor);
  }

  @PostMapping("/mutual/{id}/cancel")
  ResidentBoardView cancel(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    bank.cancel(id, actor);
    return buildResidentBoard(actor);
  }

  @GetMapping("/admin/mutual")
  AdminGiftsView admin(
      @RequestParam(required = false) String period, @ModelAttribute("currentActor") Actor actor) {
    return buildAdminView(gifts.admin(actor, period), null);
  }

  @PostMapping("/admin/mutual/gifts/issue")
  AdminGiftsView issue(
      @RequestBody(required = false) IssueInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.ADMIN);
    String period = input == null ? null : input.period();
    int topN = input == null || input.topN() <= 0 ? MutualGifts.DEFAULT_TOP_N : input.topN();
    String prize =
        input == null || input.prize() == null || input.prize().isBlank()
            ? MutualGifts.DEFAULT_PRIZE
            : input.prize();
    int awarded = gifts.issue(period, topN, prize, actor);
    return buildAdminView(gifts.admin(actor, period), awarded);
  }

  @PostMapping("/admin/mutual/gifts/{id}/toggle")
  AdminGiftsView toggleClaimed(
      @PathVariable long id,
      @RequestParam(required = false) String period,
      @ModelAttribute("currentActor") Actor actor) {
    gifts.toggleClaimed(id, actor);
    return buildAdminView(gifts.admin(actor, period), null);
  }

  private ResidentBoardView buildResidentBoard(Actor actor) {
    var board = bank.board(actor);
    var residentGifts = gifts.resident(actor);
    var defaults = bank.defaultContact(actor);
    var categories =
        Stream.of(MutualBank.Category.values())
            .map(c -> new Option(c.name(), c.label))
            .toList();
    return new ResidentBoardView(
        board.balance(),
        board.earnedHours(),
        board.completedCount(),
        board.score(),
        defaults,
        categories,
        board.open().stream().map(t -> toTaskView(t, actor)).toList(),
        board.claimed().stream().map(t -> toTaskView(t, actor)).toList(),
        board.mine().stream().map(t -> toTaskView(t, actor)).toList(),
        board.entries().stream()
            .map(
                e ->
                    new LedgerEntryView(
                        e.id(),
                        formatTime(e.createdAt()),
                        e.hours(),
                        e.kind(),
                        e.note(),
                        e.peer()))
            .toList(),
        new GiftsView(
            residentGifts.period(),
            residentGifts.monthHours(),
            residentGifts.monthRank(),
            residentGifts.rankedCount(),
            residentGifts.topN(),
            residentGifts.prize(),
            residentGifts.awards().stream().map(this::toAwardView).toList()));
  }

  private AdminGiftsView buildAdminView(MutualGifts.AdminView view, Integer awardedCount) {
    PeriodView periodView =
        view.published() == null
            ? null
            : new PeriodView(
                view.published().id(),
                view.published().period(),
                view.published().topN(),
                view.published().prize(),
                formatTime(view.published().createdAt()));
    return new AdminGiftsView(
        view.period(),
        view.topN(),
        view.prize(),
        view.ranking(),
        periodView,
        view.awards().stream().map(this::toAwardView).toList(),
        view.rows().stream().map(this::toBoardRowView).toList(),
        view.locked(),
        0L,
        awardedCount);
  }

  private BoardRowView toBoardRowView(MutualGifts.BoardRow row) {
    return new BoardRowView(
        row.rank(),
        row.accountId(),
        row.name(),
        row.hours(),
        row.awardId(),
        formatTime(row.notifiedAt()),
        formatTime(row.claimedAt()),
        row.claimedAt() != null);
  }

  private TaskView toTaskView(MutualBank.Task task, Actor actor) {
    String catLabel;
    try {
      catLabel =
          task.category() == null
              ? MutualBank.Category.OTHER.label
              : MutualBank.Category.valueOf(task.category()).label;
    } catch (IllegalArgumentException invalid) {
      catLabel = MutualBank.Category.OTHER.label;
    }
    return new TaskView(
        task.id(),
        task.title(),
        task.description() == null ? "" : task.description(),
        task.category() == null ? MutualBank.Category.OTHER.name() : task.category(),
        catLabel,
        task.hours(),
        task.location() == null ? "" : task.location(),
        task.neededBefore() == null ? "" : task.neededBefore().toString(),
        task.contactName(),
        task.contactPhone(),
        task.status(),
        task.statusLabel(),
        task.authorId(),
        task.authorName(),
        task.claimerId(),
        task.claimerName(),
        formatTime(task.createdAt()),
        task.authorId() == actor.accountId());
  }

  private AwardView toAwardView(MutualGifts.Award award) {
    return new AwardView(
        award.id(),
        award.accountName(),
        award.rankNo(),
        award.hours(),
        formatTime(award.notifiedAt()),
        formatTime(award.claimedAt()),
        award.claimedAt() != null);
  }

  private static MutualBank.Category parseCategory(String raw) {
    if (raw == null || raw.isBlank()) {
      return MutualBank.Category.OTHER;
    }
    try {
      return MutualBank.Category.valueOf(raw.strip().toUpperCase());
    } catch (IllegalArgumentException invalid) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "互助类别无效。");
    }
  }

  private static LocalDate parseDate(String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    try {
      return LocalDate.parse(raw.strip());
    } catch (DateTimeParseException invalid) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "希望完成日期格式不正确。");
    }
  }

  private String formatTime(OffsetDateTime time) {
    return time == null ? "" : DATE_TIME.format(time.atZoneSameInstant(zone));
  }
}
