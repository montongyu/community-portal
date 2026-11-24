const menu = document.querySelector(".portal-menu");
if (menu) {
  const narrow = window.matchMedia("(max-width: 760px)");
  const adminNav = menu.closest(".portal-admin") ? menu.querySelector("nav") : null;
  const account = document.documentElement.dataset.appearanceAccount;
  const menuKey = adminNav ? `portal-admin-menu-${account}` : "portal-narrow-menu";
  const scrollKey = () => `${menuKey}-${narrow.matches ? "narrow" : "desktop"}-scroll`;
  const scroller = () => narrow.matches ? adminNav : menu;

  function read(key) {
    try {
      return sessionStorage.getItem(key);
    } catch {
      return null;
    }
  }

  function save(key, value) {
    try {
      sessionStorage.setItem(key, value);
    } catch {
      // The disclosure itself works without storage.
    }
  }

  function restoreScroll() {
    if (!adminNav || !menu.open) return;
    const saved = read(scrollKey());
    if (saved !== null) scroller().scrollTop = Number(saved);
  }

  function saveMenu() {
    if (narrow.matches) save(menuKey, menu.open ? "open" : "closed");
  }

  function updateMenu() {
    menu.open = !narrow.matches || read(menuKey) === "open";
    restoreScroll();
  }

  updateMenu();
  narrow.addEventListener("change", updateMenu);
  menu.addEventListener("toggle", () => {
    saveMenu();
    restoreScroll();
  });

  if (adminNav) {
    const saveScroll = () => {
      if (menu.open) save(scrollKey(), String(scroller().scrollTop));
    };
    menu.querySelector("summary").addEventListener("click", saveScroll);
    addEventListener("pagehide", () => {
      saveMenu();
      saveScroll();
    });
    addEventListener("pageshow", (event) => {
      if (event.persisted) updateMenu();
      // Restore again after the browser applies scroll positions from history.
      requestAnimationFrame(restoreScroll);
    });
  }
}

const headerAccount = document.querySelector("[data-header-account]");
if (headerAccount) {
  document.addEventListener("pointerdown", event => {
    if (!headerAccount.contains(event.target)) headerAccount.open = false;
  });
  document.addEventListener("keydown", event => {
    if (event.key !== "Escape" || !headerAccount.open || !headerAccount.contains(document.activeElement)) return;
    headerAccount.open = false;
    headerAccount.querySelector("summary").focus();
  });
}
