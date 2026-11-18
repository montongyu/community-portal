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
