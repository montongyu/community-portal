package com.community.portal.bill;

import com.community.portal.identity.Actor;
import com.community.portal.web.ListContext;
import jakarta.servlet.http.HttpServletRequest;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

@ControllerAdvice
public class WorkflowNotices {
  private static final Pattern DETAIL =
      Pattern.compile(
          "/(?:(?:resident|staff/restaurant|staff/courier)/meals/orders/[0-9]+(?:/substitutions/[0-9]+)?"
              + "|(?:resident|staff/carer)/pets/[0-9]+|admin/pet-refusals/[0-9]+"
              + "|(?:resident|admin|partner)/repairs/[0-9]+(?:/public)?|(?:resident|admin)/bills/[0-9]+)");
  private final ResidentInbox inbox;

  WorkflowNotices(ResidentInbox inbox) {
    this.inbox = inbox;
  }

  public record Source(long id, String key, String listBack) {
    public boolean matches(String prefix) {
      return key != null && key.startsWith(prefix);
    }

    public Long item(String prefix) {
      return matches(prefix) ? number(key.substring(prefix.length())) : null;
    }
  }

  @ModelAttribute("workflowSource")
  Source source(HttpServletRequest request, @ModelAttribute("currentActor") Actor actor) {
    String path = request.getServletPath();
    if (actor == null || !"GET".equals(request.getMethod()) || !DETAIL.matcher(path).matches())
      return null;
    var id = number(request.getParameter("notice"));
    if (id == null) return null;
    try {
      var message = inbox.detail(id, actor);
      var target = target(message);
      if (target == null
          || !path.equals(UriComponentsBuilder.fromUriString(target).build().getPath()))
        return null;
      return new Source(
          id,
          message.progressKey(),
          ListContext.messageListBack(request.getParameter("noticeReturnTo")));
    } catch (ResponseStatusException missing) {
      if (missing.getStatusCode() != HttpStatus.NOT_FOUND) throw missing;
      return null;
    }
  }

  static String target(ResidentInbox.Message message) {
    String destination = originalTarget(message);
    if (destination == null) return null;
    if (destination.matches("/admin/pet-refusals#refusal-[0-9]+")) {
      destination = destination.replace("#refusal-", "/");
    }
    var builder = UriComponentsBuilder.fromUriString(destination);
    String path = builder.build().getPath();
    if (path == null || !DETAIL.matcher(path).matches()) return destination;
    return builder.fragment(null).queryParam("notice", message.id()).build().toUriString();
  }

  private static String originalTarget(ResidentInbox.Message message) {
    if (message.business()) return message.eventUrl();
    if (message.service()) return message.serviceUrl();
    if (message.repair())
      return "/resident/repairs/"
          + message.repairOrderId()
          + (message.publicRepair() ? "/public" : "");
    if (message.meal() && message.mealOrderId() != null) {
      return "/resident/meals/orders/"
          + message.mealOrderId()
          + "/substitutions/"
          + message.mealSubstitutionId();
    }
    if (message.canViewBill()) {
      return "/resident/bills/"
          + message.billId()
          + (message.billVersion() == null ? "" : "?sourceVersion=" + message.billVersion());
    }
    return null;
  }

  private static Long number(String value) {
    if (value == null || !value.matches("[0-9]{1,18}")) return null;
    return Long.valueOf(value);
  }
}
