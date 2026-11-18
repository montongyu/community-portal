const menu = document.querySelector(".resident-menu");
if (menu) {
  const narrow = window.matchMedia("(max-width: 760px)");
  const menuKey = "portal-narrow-menu";
  const updateMenu = () => {
    try {
      menu.open = !narrow.matches || sessionStorage.getItem(menuKey) === "open";
    } catch {
      menu.open = !narrow.matches;
    }
  };
  updateMenu();
  narrow.addEventListener("change", updateMenu);
  menu.addEventListener("toggle", () => {
    if (!narrow.matches) return;
    try {
      sessionStorage.setItem(menuKey, menu.open ? "open" : "closed");
    } catch {
      // The disclosure itself works without storage.
    }
  });
}

document.addEventListener("click", (event) => {
  const button = event.target.closest("[data-preview-action]");
  if (!button) return;
  const status = button.closest("[data-preview-scope]")?.querySelector(".preview-message");
  if (status) status.textContent = button.dataset.previewAction;
});

document.addEventListener("submit", (event) => {
  if (!event.target.matches("[data-preview-form]")) return;
  event.preventDefault();
  event.target.querySelector(".preview-message").textContent =
    "预览到此结束。填写内容未提交或保存，发布、编辑和审核功能待排期。";
});
