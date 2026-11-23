package com.community.portal.identity;

import com.community.portal.web.BusinessList;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
class RegistrationController {
  private final RegistrationService registrations;

  RegistrationController(RegistrationService registrations) {
    this.registrations = registrations;
  }

  @GetMapping("/register")
  String form(Model model) {
    model.addAttribute("identities", Role.values());
    model.addAttribute("communities", registrations.communities());
    return "register";
  }

  @PostMapping("/register")
  String register(
      RegistrationService.Form form,
      Model model,
      HttpServletResponse response,
      RedirectAttributes redirect) {
    try {
      Role identity = registrations.register(form);
      redirect.addFlashAttribute(
          "registered",
          identity == Role.ADMIN || identity == Role.RESIDENT
              ? "注册成功。请选择刚注册的身份登录。"
              : "申请已提交。请等待所属社区审核，批准后可登录。");
      return "redirect:/login";
    } catch (ResponseStatusException error) {
      response.setStatus(error.getStatusCode().value());
      model.addAttribute("registrationError", error.getReason());
      model.addAttribute("selectedIdentity", form.identity());
      model.addAttribute("usernameValue", form.username());
      model.addAttribute("nameValue", form.displayName());
      model.addAttribute("selectedCommunity", form.communityId());
      return form(model);
    }
  }

  @GetMapping("/admin/registrations")
  String applications(
      @ModelAttribute BusinessList.Request browse,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    var page = registrations.applications(browse, actor);
    model.addAttribute("businessPage", page);
    model.addAttribute("applications", page.entries());
    return "identity/approvals";
  }

  @PostMapping("/admin/registrations/{id}")
  String review(
      @PathVariable long id,
      @RequestParam RegistrationService.Decision decision,
      @RequestParam String note,
      @ModelAttribute("currentActor") Actor actor) {
    registrations.decide(id, decision, note, actor);
    return "redirect:/admin/registrations";
  }

  @PostMapping("/admin/registrations/invite")
  String invite(@ModelAttribute("currentActor") Actor actor, RedirectAttributes redirect) {
    redirect.addFlashAttribute("invitationCode", registrations.invite(actor));
    return "redirect:/admin/registrations";
  }
}
