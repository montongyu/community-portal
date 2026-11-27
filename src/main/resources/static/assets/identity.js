const EYE_OPEN_SVG = '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M2.062 12.348a1 1 0 0 1 0-.696 10.75 10.75 0 0 1 19.876 0 1 1 0 0 1 0 .696 10.75 10.75 0 0 1-19.876 0"/><circle cx="12" cy="12" r="3"/></svg>';
const EYE_OFF_SVG = '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M10.733 5.076a10.744 10.744 0 0 1 11.205 6.575 1 1 0 0 1 0 .696 10.747 10.747 0 0 1-1.444 2.49"/><path d="M14.084 14.158a3 3 0 0 1-4.242-4.242"/><path d="M17.479 17.499a10.75 10.75 0 0 1-15.417-5.151 1 1 0 0 1 0-.696 10.75 10.75 0 0 1 4.446-5.143"/><path d="m2 2 20 20"/></svg>';

document.querySelectorAll("[data-password]").forEach((toggle) => {
  const field = document.getElementById(toggle.dataset.password);
  const label = field?.name === "confirmPassword" ? "确认密码" : "密码";
  const renderToggle = (show) => {
    const text = (show ? "隐藏" : "显示") + label;
    toggle.setAttribute("aria-pressed", String(show));
    toggle.setAttribute("aria-label", text);
    toggle.setAttribute("title", text);
    toggle.innerHTML = show ? EYE_OFF_SVG : EYE_OPEN_SVG;
  };
  renderToggle(field?.type === "text");
  toggle.addEventListener("click", () => {
    const show = toggle.getAttribute("aria-pressed") !== "true";
    field.type = show ? "text" : "password";
    renderToggle(show);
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
