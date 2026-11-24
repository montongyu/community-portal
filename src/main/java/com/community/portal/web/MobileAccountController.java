package com.community.portal.web;

import com.community.portal.identity.AccountProfiles;
import com.community.portal.identity.Actor;
import com.community.portal.identity.IdentityService;
import com.community.portal.identity.RegistrationService;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(SecurityConfig.MOBILE)
class MobileAccountController {
  private final IdentityService identities;
  private final RegistrationService registrations;
  private final AccountProfiles profiles;
  private final AccountAvatars avatars;
  private final ImageStorage images;

  MobileAccountController(
      IdentityService identities,
      RegistrationService registrations,
      AccountProfiles profiles,
      AccountAvatars avatars,
      ImageStorage images) {
    this.identities = identities;
    this.registrations = registrations;
    this.profiles = profiles;
    this.avatars = avatars;
    this.images = images;
  }

  record Choice(String id, String label) {}

  record Options(List<Choice> identities, List<RegistrationService.Community> communities) {}

  record Profile(
      long accountId,
      String username,
      String displayName,
      long communityId,
      String communityName,
      Role role,
      String roleName,
      String workspaceTitle,
      String phone,
      String email,
      String avatarId,
      String initial,
      List<AccountAppearanceController.Avatar> avatars) {}

  record EditProfile(String displayName, String phone, String email) {}

  record AvatarChoice(String avatarId) {}

  record Password(String currentPassword, String newPassword, String confirmPassword) {}

  @GetMapping("/csrf")
  Map<String, String> csrf(CsrfToken token) {
    return Map.of("header", token.getHeaderName(), "token", token.getToken());
  }

  @GetMapping("/registration/options")
  Options options() {
    return new Options(
        Arrays.stream(Role.values())
            .map(role -> new Choice(role.name(), role.getIdentityName()))
            .toList(),
        registrations.communities());
  }

  @PostMapping("/register")
  @ResponseStatus(HttpStatus.CREATED)
  Map<String, String> register(@RequestBody RegistrationService.Form form) {
    Role role = registrations.register(form);
    boolean enabled = role == Role.RESIDENT || role == Role.ADMIN;
    return Map.of(
        "status",
        enabled ? "ENABLED" : "PENDING",
        "message",
        enabled ? "注册成功，请使用账号和密码登录。" : "申请已提交。请向所属社区查询审核结果，批准后即可登录。");
  }

  @GetMapping({"/session", "/profile"})
  Profile profile(Authentication authentication) {
    Actor actor = actor(authentication);
    var profile = profiles.profile(actor);
    return new Profile(
        actor.accountId(),
        profile.username(),
        actor.displayName(),
        actor.communityId(),
        actor.communityName(),
        actor.role(),
        actor.role().getIdentityName(),
        actor.role().getLabel(),
        profile.phone(),
        profile.email(),
        actor.avatarId(),
        actor.initial(),
        AccountAppearanceController.AVATARS);
  }

  @GetMapping("/workspaces/{communityId}/{role}")
  Map<String, String> workspace(
      @PathVariable long communityId, @PathVariable Role role, Authentication authentication) {
    Actor actor = actor(authentication);
    if (actor.communityId() != communityId) throw new AccessDeniedException("无权访问其他社区。");
    actor.requireRole(role);
    return Map.of("title", actor.role().getLabel(), "webPath", actor.role().getPath());
  }

  @PutMapping("/profile")
  Profile save(@RequestBody EditProfile form, Authentication authentication) {
    profiles.save(actor(authentication), form.displayName(), form.phone(), form.email());
    return profile(authentication);
  }

  @PutMapping("/profile/avatar")
  Profile avatar(@RequestBody AvatarChoice form, Authentication authentication) {
    if (AccountAppearanceController.AVATARS.stream()
        .noneMatch(item -> item.id().equals(form.avatarId()))) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择页面提供的头像。");
    }
    avatars.choose(actor(authentication), form.avatarId());
    return profile(authentication);
  }

  @PostMapping(path = "/profile/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  Profile upload(@RequestPart("image") MultipartFile image, Authentication authentication) {
    avatars.upload(actor(authentication), image);
    return profile(authentication);
  }

  @GetMapping("/profile/avatar")
  ResponseEntity<Resource> avatar(Authentication authentication) {
    Actor actor = actor(authentication);
    if (!actor.avatarId().startsWith("upload-")) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "当前账号没有上传头像。");
    }
    var photo =
        avatars.visible(actor.accountId(), UUID.fromString(actor.avatarId().substring(7)), actor);
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(photo.mediaType()))
        .body(images.read(photo.key()));
  }

  @PostMapping("/profile/password")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void password(
      @RequestBody Password form,
      Authentication authentication,
      HttpServletRequest request,
      HttpServletResponse response) {
    profiles.changePassword(
        actor(authentication), form.currentPassword(), form.newPassword(), form.confirmPassword());
    new SecurityContextLogoutHandler().logout(request, response, authentication);
  }

  private Actor actor(Authentication authentication) {
    return identities
        .active(authentication)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "会话已失效，请重新登录。"));
  }

  @ExceptionHandler(ResponseStatusException.class)
  ResponseEntity<Map<String, String>> invalid(ResponseStatusException error) {
    return ResponseEntity.status(error.getStatusCode())
        .body(
            Map.of(
                "code", error.getStatusCode().value() == 401 ? "SESSION_EXPIRED" : "VALIDATION",
                "message", error.getReason() == null ? "操作失败。" : error.getReason()));
  }

  @ExceptionHandler(AccessDeniedException.class)
  @ResponseStatus(HttpStatus.FORBIDDEN)
  Map<String, String> denied(AccessDeniedException error) {
    return Map.of("code", "FORBIDDEN", "message", error.getMessage());
  }

  @ExceptionHandler({
    HttpMessageNotReadableException.class,
    MethodArgumentTypeMismatchException.class,
    org.springframework.web.multipart.support.MissingServletRequestPartException.class
  })
  @ResponseStatus(HttpStatus.BAD_REQUEST)
  Map<String, String> malformed() {
    return Map.of("code", "VALIDATION", "message", "请核对填写的内容。");
  }

  @ExceptionHandler(MaxUploadSizeExceededException.class)
  @ResponseStatus(HttpStatus.BAD_REQUEST)
  Map<String, String> oversized() {
    return Map.of("code", "VALIDATION", "message", "照片大小须在 5 MB 以内。");
  }
}
