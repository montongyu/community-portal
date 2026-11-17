package com.community.portal.web;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.ResponseStatus;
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

  record Appearance(long accountId, String mode, Integer hue, String avatarId) {}

  private static final List<Avatar> AVATARS =
      List.of(
          new Avatar("initial", "姓名首字"),
          new Avatar("mountain", "远山"),
          new Avatar("moon", "月夜"),
          new Avatar("flower", "花朵"),
          new Avatar("book", "书页"),
          new Avatar("cloud", "白云"),
          new Avatar("cat", "小猫"));

  private final JdbcClient jdbc;

  AccountAppearanceController(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @GetMapping({"/resident/profile", "/account/profile"})
  String profile(
      Authentication authentication, @ModelAttribute("currentActor") Actor actor, Model model) {
    requireActive(actor);
    model.addAttribute("username", authentication.getName());
    model.addAttribute("avatars", AVATARS);
    return "resident/profile";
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
        actor.accountId(), actor.appearanceMode(), actor.themeHue(), actor.avatarId());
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
    requireUpdated(
        jdbc.sql(
                """
                UPDATE portal_account SET avatar_id = :avatar
                WHERE id = :id AND account_status = 'ENABLED'
                """)
            .param("avatar", avatarId)
            .param("id", actor.accountId())
            .update());
    redirect.addFlashAttribute("avatarSaved", "头像已保存。");
    return actor.role() == Role.RESIDENT
        ? "redirect:/resident/profile"
        : "redirect:/account/profile";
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
