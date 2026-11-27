const menu = document.querySelector(".portal-menu");
const sidebar = document.querySelector(".portal-sidebar");
const sidebarToggle = document.querySelector("[data-sidebar-toggle]");
const narrow = window.matchMedia("(max-width: 760px)");

function readStore(storage, key) {
  try {
    return storage.getItem(key);
  } catch {
    return null;
  }
}

function saveStore(storage, key, value) {
  try {
    storage.setItem(key, value);
  } catch {
    // Graceful fallback when storage is unavailable.
  }
}

if (sidebarToggle) {
  function syncToggleState() {
    const collapsed = narrow.matches
      ? !(document.documentElement.dataset.sidebarMobileOpen === "true")
      : document.documentElement.dataset.sidebarCollapsed === "true";
    sidebarToggle.setAttribute("aria-expanded", String(!collapsed));
  }

  function toggleSidebar() {
    if (narrow.matches) {
      const open = document.documentElement.dataset.sidebarMobileOpen === "true";
      if (open) {
        delete document.documentElement.dataset.sidebarMobileOpen;
      } else {
        document.documentElement.dataset.sidebarMobileOpen = "true";
        if (menu) menu.open = true;
      }
    } else {
      const collapsed = document.documentElement.dataset.sidebarCollapsed === "true";
      if (collapsed) {
        delete document.documentElement.dataset.sidebarCollapsed;
        saveStore(localStorage, "portal-sidebar-collapsed", "false");
      } else {
        document.documentElement.dataset.sidebarCollapsed = "true";
        saveStore(localStorage, "portal-sidebar-collapsed", "true");
      }
    }
    syncToggleState();
  }

  sidebarToggle.addEventListener("click", toggleSidebar);
  document.addEventListener("keydown", event => {
    if ((event.metaKey || event.ctrlKey) && event.key.toLowerCase() === "b") {
      event.preventDefault();
      toggleSidebar();
    } else if (event.key === "Escape" && document.documentElement.dataset.sidebarMobileOpen === "true") {
      delete document.documentElement.dataset.sidebarMobileOpen;
      syncToggleState();
      sidebarToggle.focus();
    }
  });
  document.addEventListener("pointerdown", event => {
    if (
      narrow.matches &&
      document.documentElement.dataset.sidebarMobileOpen === "true" &&
      sidebar &&
      !sidebar.contains(event.target) &&
      !sidebarToggle.contains(event.target)
    ) {
      delete document.documentElement.dataset.sidebarMobileOpen;
      syncToggleState();
    }
  });
  narrow.addEventListener("change", () => {
    if (!narrow.matches) delete document.documentElement.dataset.sidebarMobileOpen;
    syncToggleState();
  });
  syncToggleState();
}

if (menu) {
  const adminNav = menu.closest(".portal-admin") ? menu.querySelector("nav") : null;
  const account = document.documentElement.dataset.appearanceAccount;
  const menuKey = adminNav ? `portal-admin-menu-${account}` : "portal-narrow-menu";
  const scrollKey = () => `${menuKey}-${narrow.matches ? "narrow" : "desktop"}-scroll`;
  const scroller = () => (sidebar ? sidebar.querySelector(".sidebar-scroll") || menu : menu);

  function restoreScroll() {
    if (!adminNav || !menu.open) return;
    const saved = readStore(sessionStorage, scrollKey());
    if (saved !== null) scroller().scrollTop = Number(saved);
  }

  function updateMenu() {
    menu.open = true;
    restoreScroll();
  }

  updateMenu();
  narrow.addEventListener("change", updateMenu);

  if (adminNav) {
    const saveScroll = () => {
      if (menu.open) saveStore(sessionStorage, scrollKey(), String(scroller().scrollTop));
    };
    addEventListener("pagehide", saveScroll);
    addEventListener("pageshow", event => {
      if (event.persisted) updateMenu();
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
