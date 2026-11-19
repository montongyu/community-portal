document.querySelectorAll("[data-password]").forEach((toggle) => {
  toggle.addEventListener("click", () => {
    const show = toggle.getAttribute("aria-pressed") !== "true";
    const field = document.getElementById(toggle.dataset.password);
    field.type = show ? "text" : "password";
    toggle.setAttribute("aria-pressed", String(show));
    const label = field.name === "confirmPassword" ? "确认密码" : "密码";
    toggle.textContent = (show ? "隐藏" : "显示") + label;
  });
});
document.querySelectorAll("[data-register]").forEach((form) => {
  const hint = form.querySelector("[data-registration-hint]");
  const identityField = form.elements.namedItem("identity");
  const invitation = form.querySelector("[data-invitation]");
  const invitationField = form.elements.namedItem("invitation");
  const update = () => {
    const identity = identityField.value;
    const requiresInvitation = identity === "ADMIN";
    invitation.hidden = !requiresInvitation;
    invitationField.required = requiresInvitation;
    invitationField.disabled = !requiresInvitation;
    hint.textContent = identity === "ADMIN" ? "由本社区已启用的管理员生成一次性邀请。"
      : identity === "RESIDENT" ? "居民账号注册后即可登录，家属代办仍须获得家庭授权。"
      : identity ? "提交后由所属社区审核。批准后使用此身份登录。"
      : "居民可自助注册。工作人员由社区审核。管理员须持邀请注册。";
  };
  identityField.addEventListener("change", update);
  update();
});
