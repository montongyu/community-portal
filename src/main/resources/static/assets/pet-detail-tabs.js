(() => {
  const root = document.querySelector("[data-pet-tabs]");
  if (!root) return;
  const nav = root.querySelector("nav");
  const tabs = [...nav.querySelectorAll("[data-pet-tab]")];
  const panels = [...root.querySelectorAll("[data-pet-panel]")];
  const initial = tabs.find(tab => tab.getAttribute("aria-current") === "page");
  const slider = window.portalTabSlider?.(nav);
  let active = initial.dataset.petTab;

  nav.setAttribute("role", "tablist");
  for (const tab of tabs) {
    tab.setAttribute("role", "tab");
    tab.setAttribute("aria-controls", "pet-panel-" + tab.dataset.petTab);
    tab.addEventListener("click", event => {
      if (event.button || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
      event.preventDefault();
      activate(tab.dataset.petTab, true);
    });
  }
  for (const panel of panels) panel.setAttribute("role", "tabpanel");

  function anchorTarget(hash) {
    if (!hash?.startsWith("#")) return null;
    try { return document.getElementById(decodeURIComponent(hash.slice(1))); }
    catch { return null; }
  }

  function animateTab(tab) {
    slider?.select(tab);
    const left = tab.offsetLeft;
    const right = left + tab.offsetWidth;
    if (left < nav.scrollLeft || right > nav.scrollLeft + nav.clientWidth) {
      nav.scrollTo({left: left - (nav.clientWidth - tab.offsetWidth) / 2, behavior: "instant"});
    }
  }

  function activate(name, updateAddress, target) {
    const selected = tabs.find(tab => tab.dataset.petTab === name) || initial;
    active = selected.dataset.petTab;
    for (const tab of tabs) {
      const current = tab === selected;
      tab.toggleAttribute("aria-current", current);
      if (current) tab.setAttribute("aria-current", "page");
      tab.setAttribute("aria-selected", String(current));
      tab.tabIndex = current ? 0 : -1;
    }
    for (const panel of panels) panel.hidden = panel.dataset.petPanel !== active;
    animateTab(selected);
    if (updateAddress) {
      const url = new URL(location.href);
      url.searchParams.set("tab", active);
      url.hash = target?.id || "";
      if (url.href !== location.href) history.pushState(null, "", url.href);
    }
    if (target && !target.closest("[hidden]")) {
      target.scrollIntoView({block: "start"});
      target.tabIndex = -1;
      target.focus({preventScroll: true});
    }
  }

  nav.addEventListener("keydown", event => {
    if (!["ArrowLeft", "ArrowRight", "Home", "End"].includes(event.key)) return;
    const index = tabs.indexOf(event.target);
    if (index < 0) return;
    event.preventDefault();
    const next = {Home: 0, End: tabs.length - 1, ArrowLeft: (index + tabs.length - 1) % tabs.length,
      ArrowRight: (index + 1) % tabs.length}[event.key];
    tabs[next].focus({preventScroll: true});
    activate(tabs[next].dataset.petTab, true);
  });

  root.addEventListener("click", event => {
    const link = event.target.closest("a[href^='#']");
    if (!link || event.defaultPrevented || event.button || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
    const target = anchorTarget(link.hash);
    const panel = target?.closest("[data-pet-panel]");
    if (!panel) return;
    event.preventDefault();
    activate(panel.dataset.petPanel, true, target);
  });

  function restore(notification) {
    const url = new URL(location.href);
    const target = anchorTarget(url.hash || (notification ? root.dataset.petFocus : ""));
    const tab = target?.closest("[data-pet-panel]")?.dataset.petPanel || url.searchParams.get("tab");
    activate(tab || initial.dataset.petTab, false, target);
  }
  addEventListener("popstate", () => restore(false));
  addEventListener("hashchange", () => restore(false));
  restore(true);

  root.addEventListener("workflow:destination", event => {
    const url = event.detail;
    if (url.pathname !== location.pathname || url.searchParams.has("tab")) return;
    const panel = anchorTarget(url.hash)?.closest("[data-pet-panel]");
    url.searchParams.set("tab", panel?.dataset.petPanel || active);
  });
})();
