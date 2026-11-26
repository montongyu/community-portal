package com.community.portal.household;

import com.community.portal.household.FamilyPermission.Action;
import com.community.portal.household.FamilyPermission.Area;
import com.community.portal.household.HouseholdService.ContactLink;
import com.community.portal.household.HouseholdService.Household;
import com.community.portal.household.HouseholdService.Item;
import com.community.portal.household.HouseholdService.ItemForm;
import com.community.portal.household.HouseholdService.Utility;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/households")
public class MobileHouseholdController {
  private final HouseholdService households;
  private final HouseholdInvitations invitations;
  private final HouseholdArchives archives;
  private final FamilyHandoffs handoffs;
  private final ZoneId zone;

  MobileHouseholdController(
      HouseholdService households,
      HouseholdInvitations invitations,
      HouseholdArchives archives,
      FamilyHandoffs handoffs,
      ZoneId zone) {
    this.households = households;
    this.invitations = invitations;
    this.archives = archives;
    this.handoffs = handoffs;
    this.zone = zone;
  }

  record Home(long id, String name, String ownerName, boolean owner) {}

  record Overview(
      List<Home> entries, boolean assigned, List<HouseholdInvitations.Incoming> invitations) {}

  record Option(String id, String label) {}

  record Target(long id, String label) {}

  record Permission(Option area, List<Option> actions, List<Target> targets) {}

  record Profile(Item item, String kindLabel, boolean editable) {}

  record Member(
      long accountId,
      String displayName,
      String username,
      String relationship,
      long membershipVersion) {}

  record Grant(
      long id,
      String grantee,
      String target,
      String area,
      String action,
      String grantor,
      OffsetDateTime revokedAt,
      String revoker) {}

  record Removal(
      String displayName, String relationship, String removedBy, OffsetDateTime removedAt) {}

  record Detail(
      Home home,
      List<Member> members,
      List<Profile> items,
      List<Utility> utilities,
      List<Grant> grants,
      List<HouseholdInvitations.Outgoing> outgoing,
      List<Removal> removals,
      List<Permission> permissions) {}

  record Name(String name) {}

  record Id(Long id) {}

  record Invite(String username, String relationship) {}

  record Response(HouseholdInvitations.Decision decision) {}

  record RemovalInput(Long membershipVersion) {}

  record GrantInput(Long accountId, Long targetId, Area area, Action action) {}

  record Confirm(boolean confirmed) {}

  record ArchivePreview(
      Home home,
      List<Member> members,
      List<Grant> activeGrants,
      List<HouseholdInvitations.Outgoing> invitations,
      List<HouseholdArchives.Blocker> blockers,
      List<HouseholdArchives.Blocker> followUps) {}

  record ArchiveResult(boolean archived, List<HouseholdArchives.Blocker> blockers) {}

  record Handoff(
      long id,
      long originalId,
      String kind,
      String path,
      String todo,
      String previous,
      String receiver,
      String revokedAction,
      OffsetDateTime createdAt,
      String claimant,
      OffsetDateTime claimedAt,
      String finisher,
      OffsetDateTime completedAt,
      String result,
      boolean canClaim,
      boolean canComplete) {}

  record HandoffList(List<Handoff> entries) {}

  record HandoffInput(boolean complete, String result) {}

  @GetMapping
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  Overview list(@ModelAttribute("currentActor") Actor actor) {
    return new Overview(
        households.list(actor).stream().map(h -> home(h, actor)).toList(),
        households.hasMembership(actor),
        invitations.incoming(actor));
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  Id create(@RequestBody Name input, @ModelAttribute("currentActor") Actor actor) {
    return new Id(households.create(input.name(), actor));
  }

  @GetMapping("/{id}")
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  Detail detail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    var home = households.accessible(id, actor);
    boolean owner = home.ownedBy(actor);
    var profiles = households.items(home, actor);
    var utilities = households.utilities(home, actor);
    return new Detail(
        home(home, actor),
        households.links(home).stream().map(m -> member(m, owner)).toList(),
        profiles.stream()
            .map(i -> new Profile(i, i.kind().label, i.canEdit(actor, owner)))
            .toList(),
        utilities,
        households.grants(home, actor).stream().map(this::grant).toList(),
        owner ? invitations.outgoing(home, actor) : List.of(),
        owner
            ? households.removals(home).stream()
                .map(
                    r ->
                        new Removal(
                            r.displayName(), r.relationship(), r.removedBy(), local(r.removedAt())))
                .toList()
            : List.of(),
        owner ? permissions(profiles, utilities) : List.of());
  }

  @PostMapping("/{id}/invitations")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void invite(
      @PathVariable long id,
      @RequestBody Invite input,
      @ModelAttribute("currentActor") Actor actor) {
    invitations.invite(id, input.username(), input.relationship(), actor);
  }

  @PostMapping("/{home}/invitations/{id}/cancel")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void cancel(
      @PathVariable long home, @PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    invitations.cancel(home, id, actor);
  }

  @PostMapping("/invitations/{id}/respond")
  Id respond(
      @PathVariable long id,
      @RequestBody Response input,
      @ModelAttribute("currentActor") Actor actor) {
    if (input.decision() == null) throw invalid("请选择接受或拒绝邀请。");
    return new Id(invitations.respond(id, input.decision(), actor));
  }

  @GetMapping("/{id}/members/{account}/remove")
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  Member removal(
      @PathVariable long id,
      @PathVariable long account,
      @ModelAttribute("currentActor") Actor actor) {
    var home = households.accessible(id, actor);
    if (!home.ownedBy(actor) || account == actor.accountId()) {
      throw new AccessDeniedException("仅家庭负责人可移除其他成员。");
    }
    return households.links(home).stream()
        .filter(m -> m.accountId() == account)
        .findFirst()
        .map(m -> member(m, true))
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到有效家庭成员。"));
  }

  @PostMapping("/{id}/members/{account}/remove")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void remove(
      @PathVariable long id,
      @PathVariable long account,
      @RequestBody RemovalInput input,
      @ModelAttribute("currentActor") Actor actor) {
    if (input.membershipVersion() == null) throw invalid("请核对成员关系后确认移除。");
    if (!households.removeMember(id, account, input.membershipVersion(), actor)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "成员关系已变化，请刷新后确认。");
    }
  }

  @PostMapping("/{id}/items")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void item(
      @PathVariable long id,
      @RequestParam(required = false) Long itemId,
      @RequestBody ItemForm input,
      @ModelAttribute("currentActor") Actor actor) {
    households.saveItem(id, itemId, input, actor);
  }

  @PostMapping("/{id}/grants")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void grant(
      @PathVariable long id,
      @RequestBody GrantInput input,
      @ModelAttribute("currentActor") Actor actor) {
    if (input.accountId() == null
        || input.targetId() == null
        || input.area() == null
        || input.action() == null) {
      throw invalid("请选择家庭成员、服务、对象和权限。");
    }
    households.grant(id, input.accountId(), input.targetId(), input.area(), input.action(), actor);
  }

  @PostMapping("/{home}/grants/{grant}/revoke")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void revoke(
      @PathVariable long home,
      @PathVariable long grant,
      @ModelAttribute("currentActor") Actor actor) {
    households.revoke(home, grant, actor);
  }

  @GetMapping("/{id}/archive")
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  ArchivePreview archive(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    archives.target(id, actor, false);
    var home = households.accessible(id, actor);
    return new ArchivePreview(
        home(home, actor),
        households.links(home).stream().map(m -> member(m, true)).toList(),
        households.grants(home, actor).stream()
            .filter(g -> g.revokedAt() == null)
            .map(this::grant)
            .toList(),
        invitations.outgoing(home, actor),
        archives.blockers(id),
        archives.followUps(id));
  }

  @PostMapping("/{id}/archive")
  ArchiveResult archive(
      @PathVariable long id,
      @RequestBody Confirm input,
      @ModelAttribute("currentActor") Actor actor) {
    if (!input.confirmed()) throw invalid("请确认删除家庭。");
    var blockers = archives.archive(id, actor);
    return new ArchiveResult(blockers.isEmpty(), blockers);
  }

  @GetMapping("/{id}/handoffs")
  HandoffList handoffs(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return new HandoffList(
        handoffs.list(id, actor).stream()
            .map(
                row ->
                    new Handoff(
                        row.id(),
                        row.originalId(),
                        row.kind().label,
                        row.kind().url(row.originalId(), false),
                        row.todo(),
                        row.previous(),
                        row.receiver(),
                        row.revokedAction(),
                        local(row.createdAt()),
                        row.claimant(),
                        local(row.claimedAt()),
                        row.finisher(),
                        local(row.completedAt()),
                        row.result(),
                        row.claimedAt() == null && row.completedAt() == null,
                        row.completedAt() == null
                            && row.claimedBy() != null
                            && row.claimedBy() == actor.accountId()))
            .toList());
  }

  @PostMapping("/{home}/handoffs/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void handoff(
      @PathVariable long home,
      @PathVariable long id,
      @RequestBody HandoffInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    handoffs.handle(id, home, input.complete(), input.result(), actor);
  }

  private static Home home(Household h, Actor actor) {
    return new Home(h.id(), h.name(), h.ownerName(), h.ownedBy(actor));
  }

  private static Member member(ContactLink m, boolean owner) {
    return new Member(
        m.accountId(),
        m.displayName(),
        owner ? m.username() : null,
        m.relationship(),
        owner ? m.membershipVersion() : 0);
  }

  private Grant grant(HouseholdService.Grant g) {
    return new Grant(
        g.id(),
        g.grantee(),
        g.target(),
        g.area().label,
        g.action().label,
        g.grantor(),
        local(g.revokedAt()),
        g.revoker());
  }

  private OffsetDateTime local(OffsetDateTime time) {
    return time == null ? null : time.atZoneSameInstant(zone).toOffsetDateTime();
  }

  private static List<Permission> permissions(List<Item> items, List<Utility> utilities) {
    return Arrays.stream(Area.values())
        .map(
            area ->
                new Permission(
                    new Option(area.name(), area.label),
                    (area == Area.UTILITY ? Action.utilities() : Action.services())
                        .stream().map(action -> new Option(action.name(), action.label)).toList(),
                    area == Area.UTILITY
                        ? utilities.stream()
                            .map(
                                u -> new Target(u.id(), u.kind().label + " · " + u.accountNumber()))
                            .toList()
                        : items.stream()
                            .filter(i -> area.supports(i.kind()))
                            .map(i -> new Target(i.id(), i.name()))
                            .toList()))
        .filter(p -> !p.targets().isEmpty())
        .toList();
  }

  private static ResponseStatusException invalid(String reason) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
  }
}
