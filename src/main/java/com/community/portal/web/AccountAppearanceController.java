package com.community.portal.web;

import com.community.portal.identity.AccountProfiles;
import com.community.portal.identity.Actor;
import com.community.portal.identity.IdentityService;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.UUID;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
class AccountAppearanceController {
  enum Mode {
    LIGHT,
    DARK,
    SYSTEM
  }

  record Avatar(String id, String label) {}

  record Appearance(
      long accountId, String mode, Integer hue, String avatarId, String displayName) {}

  private static final String EDIT_AVATAR =
      "redirect:/account/profile?edit=true&tab=avatar";

  static final List<Avatar> AVATARS =
      List.of(
          new Avatar("initial", "姓名首字"),
          new Avatar("mountain", "远山"),
          new Avatar("moon", "月夜"),
          new Avatar("flower", "花朵"),
          new Avatar("book", "书页"),
          new Avatar("cloud", "白云"),
          new Avatar("cat", "小猫"));

  private final JdbcClient jdbc;
  private final AccountAvatars avatars;
  private final ImageStorage images;
  private final AccountProfiles profiles;

  AccountAppearanceController(
      JdbcClient jdbc, AccountAvatars avatars, ImageStorage images, AccountProfiles profiles) {
    this.jdbc = jdbc;
    this.avatars = avatars;
    this.images = images;
    this.profiles = profiles;
  }

  @GetMapping({"/resident/profile", "/account/profile"})
  String profile(
      @RequestParam(defaultValue = "false") boolean editName,
      @RequestParam(defaultValue = "false") boolean edit,
      @RequestParam(defaultValue = "false") boolean avatar,
      @RequestParam(required = false) String tab,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    requireActive(actor);
    model.addAttribute("profile", profiles.profile(actor));
    model.addAttribute("avatars", AVATARS);
    model.addAttribute(
        "editing", edit || editName || avatar || (tab != null && !tab.isBlank()));
    model.addAttribute("editTab", resolveEditTab(tab, avatar, model));
    model.addAttribute("displayNameLength", IdentityService.DISPLAY_NAME_LENGTH);
    return "resident/profile";
  }

  private String resolveEditTab(String tab, boolean avatar, Model model) {
    if (model.containsAttribute("passwordError")) {
      return "password";
    }
    if (model.containsAttribute("avatarSaved") || model.containsAttribute("avatarError")) {
      return "avatar";
    }
    if (model.containsAttribute("profileError")) {
      return "basic";
    }
    if (tab != null) {
      String clean = tab.strip().toLowerCase();
      if ("password".equals(clean) || "avatar".equals(clean) || "basic".equals(clean)) {
        return clean;
      }
    }
    return avatar ? "avatar" : "basic";
  }

  @PostMapping({"/account/profile", "/resident/profile/name"})
  String save(
      @RequestParam(defaultValue = "") String displayName,
      @RequestParam(required = false) String phone,
      @RequestParam(required = false) String email,
      @ModelAttribute("currentActor") Actor actor,
      Model model,
      RedirectAttributes redirect,
      jakarta.servlet.http.HttpServletRequest request,
      HttpServletResponse response) {
    requireActive(actor);
    if (request.getServletPath().equals("/resident/profile/name")) {
      var prior = profiles.profile(actor);
      phone = prior.phone();
      email = prior.email();
    }
    try {
      profiles.save(actor, displayName, phone, email);
    } catch (ResponseStatusException failure) {
      response.setStatus(failure.getStatusCode().value());
      model.addAttribute("profileError", failure.getReason());
      model.addAttribute("nameInput", displayName);
      model.addAttribute("phoneInput", phone == null ? "" : phone);
      model.addAttribute("emailInput", email == null ? "" : email);
      return profile(true, true, false, "basic", actor, model);
    }
    redirect.addFlashAttribute("nameSaved", "个人资料已保存。");
    return "redirect:/account/profile";
  }

  @PostMapping("/account/profile/password")
  String password(
      @RequestParam(defaultValue = "") String currentPassword,
      @RequestParam(defaultValue = "") String newPassword,
      @RequestParam(defaultValue = "") String confirmPassword,
      @ModelAttribute("currentActor") Actor actor,
      Authentication authentication,
      Model model,
      jakarta.servlet.http.HttpServletRequest request,
      HttpServletResponse response) {
    requireActive(actor);
    try {
      profiles.changePassword(actor, currentPassword, newPassword, confirmPassword);
    } catch (ResponseStatusException failure) {
      response.setStatus(failure.getStatusCode().value());
      model.addAttribute("passwordError", failure.getReason());
      return profile(false, true, false, "password", actor, model);
    }
    new org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler()
        .logout(request, response, authentication);
    return "redirect:/login?passwordChanged";
  }

  @PostMapping("/account/appearance")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void appearance(
      @ModelAttribute("currentActor") Actor actor,
      @RequestParam Mode mode,
      @RequestParam(required = false) Integer hue) {
    requireActive(actor);
    if (hue != null && (hue < 0 || hue > 360)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "色相须在 0 至 360 之间。");
    }
    requireUpdated(
        jdbc.sql(
                """
                UPDATE portal_account SET appearance_mode = :mode, theme_hue = :hue
                WHERE id = :id AND account_status = 'ENABLED'
                """)
            .param("mode", mode.name())
            .param("hue", hue, java.sql.Types.SMALLINT)
            .param("id", actor.accountId())
            .update());
  }

  @GetMapping("/account/appearance")
  @ResponseBody
  Appearance appearance(@ModelAttribute("currentActor") Actor actor) {
    requireActive(actor);
    return new Appearance(
        actor.accountId(),
        actor.appearanceMode(),
        actor.themeHue(),
        actor.avatarId(),
        actor.displayName());
  }

  @PostMapping("/account/avatar")
  String avatar(
      @ModelAttribute("currentActor") Actor actor,
      @RequestParam String avatarId,
      RedirectAttributes redirect) {
    requireActive(actor);
    if (AVATARS.stream().noneMatch(avatar -> avatar.id().equals(avatarId))) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择页面提供的头像。");
    }
    avatars.choose(actor, avatarId);
    redirect.addFlashAttribute("avatarSaved", "头像已保存。");
    return EDIT_AVATAR;
  }

  @PostMapping("/account/avatar/upload")
  String upload(
      @ModelAttribute("currentActor") Actor actor,
      @RequestParam MultipartFile image,
      RedirectAttributes redirect) {
    requireActive(actor);
    try {
      avatars.upload(actor, image);
      redirect.addFlashAttribute("avatarSaved", "头像已保存。");
    } catch (ResponseStatusException failure) {
      redirect.addFlashAttribute("avatarError", failure.getReason());
    }
    return EDIT_AVATAR;
  }

  @GetMapping("/account/avatars/{accountId}/{key}")
  ResponseEntity<Resource> image(
      @PathVariable long accountId,
      @PathVariable UUID key,
      @ModelAttribute("currentActor") Actor actor) {
    requireActive(actor);
    var avatar = avatars.visible(accountId, key, actor);
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .contentType(MediaType.parseMediaType(avatar.mediaType()))
        .body(images.read(avatar.key()));
  }

  private void requireActive(Actor actor) {
    if (actor == null) {
      throw new AccessDeniedException("请使用有效账号登录。");
    }
  }

  private void requireUpdated(int count) {
    if (count != 1) {
      throw new AccessDeniedException("当前账号无法保存外观偏好。");
    }
  }
}
