document.querySelectorAll("[data-password]").forEach((toggle) => {
  toggle.addEventListener("click", () => {
    const show = toggle.getAttribute("aria-pressed") !== "true";
    toggle.dataset.password.split(" ").forEach((id) => {
      document.getElementById(id).type = show ? "text" : "password";
    });
    toggle.setAttribute("aria-pressed", String(show));
    toggle.textContent = show ? "隐藏密码" : "显示密码";
  });
});
document.querySelectorAll("[data-register]").forEach((form) => {
  const hint = form.querySelector("[data-registration-hint]");
  const invitation = form.querySelector("[data-invitation]");
  const update = () => {
    const identity = form.querySelector("input[name=identity]:checked")?.value;
    invitation.hidden = identity !== "ADMIN";
    invitation.querySelector("input").required = identity === "ADMIN";
    hint.textContent = identity === "ADMIN" ? "由本社区已启用的管理员生成一次性邀请。"
      : identity === "RESIDENT" ? "居民账号注册后即可登录，家属代办仍须获得家庭授权。"
      : identity ? "提交后由所属社区审核。批准后使用此身份登录。"
      : "居民可自助注册。工作人员由社区审核。管理员须持邀请注册。";
  };
  form.querySelectorAll("input[name=identity]").forEach((input) => input.addEventListener("change", update));
  update();
});
