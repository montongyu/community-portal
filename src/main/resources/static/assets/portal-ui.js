const menu = document.querySelector(".resident-menu");
if (menu) {
  const narrow = window.matchMedia("(max-width: 760px)");
  const updateMenu = () => { menu.open = !narrow.matches; };
  updateMenu();
  narrow.addEventListener("change", updateMenu);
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
