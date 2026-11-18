(() => {
  const tabs = document.querySelector("[data-square-tabs]");
  const content = document.getElementById("square-tab-content");
  if (!tabs || !content || !window.fetch || !window.history.pushState || !window.ResizeObserver) return;

  const links = [...tabs.querySelectorAll("a")];
  const indicator = tabs.querySelector(".square-tab-indicator");
  const search = document.querySelector(".portal-search");
  const identify = url => links.find(link => link.pathname === url.pathname);
  let visibleTab = tabs.querySelector('[aria-current="page"]');
  let renderedUrl = location.href;
  let pending;

  function moveIndicator() {
    indicator.style.width = `${visibleTab.offsetWidth}px`;
    indicator.style.height = `${visibleTab.offsetHeight}px`;
    indicator.style.transform = `translate(${visibleTab.offsetLeft}px, ${visibleTab.offsetTop}px)`;
  }

  moveIndicator();
  tabs.classList.add("square-tabs-enhanced");
  new ResizeObserver(moveIndicator).observe(tabs);

  async function show(url, push) {
    const target = identify(url);
    if (!target) return;
    pending?.abort();
    visibleTab = target;
    moveIndicator();
    if (url.href === renderedUrl && url.href === location.href) return;

    const request = new AbortController();
    pending = request;
    content.setAttribute("aria-busy", "true");
    try {
      const response = await fetch(url, { signal: request.signal, cache: "no-store" });
      if (!response.ok || response.redirected) throw new Error("Square navigation requires a full page");
      const page = new DOMParser().parseFromString(await response.text(), "text/html");
      const next = page.getElementById("square-tab-content");
      const nextSearch = page.querySelector(".portal-search");
      if (!next || !nextSearch ||
          page.documentElement.dataset.appearanceAccount !== document.documentElement.dataset.appearanceAccount) {
        throw new Error("Square page or session changed");
      }
      if (request.signal.aborted) return;

      const focusedLink = content.contains(document.activeElement)
        ? document.activeElement.closest("[data-square-local] a") : null;
      if (push) history.pushState(null, "", url);
      content.replaceChildren(...next.childNodes);
      if (focusedLink) {
        [...content.querySelectorAll("[data-square-local] a")]
          .find(link => link.href === focusedLink.href)?.focus({ preventScroll: true });
      }
      document.title = page.title;
      for (const input of search.querySelectorAll("input[name]")) {
        input.value = nextSearch.elements.namedItem(input.name).value;
      }
      for (const link of links) {
        if (link === target) link.setAttribute("aria-current", "page");
        else link.removeAttribute("aria-current");
      }
      renderedUrl = location.href;
    } catch {
      if (!request.signal.aborted) {
        if (push) location.assign(url);
        else location.reload();
      }
    } finally {
      if (pending === request) {
        pending = undefined;
        content.removeAttribute("aria-busy");
      }
    }
  }

  document.addEventListener("click", event => {
    if (event.defaultPrevented || event.button !== 0 ||
        event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
    const link = event.target.closest("[data-square-tabs] a, [data-square-local] a");
    if (!link || link.origin !== location.origin || link.target || link.hasAttribute("download")) return;
    const url = new URL(link.href);
    if (!identify(url) || url.hash) return;
    event.preventDefault();
    void show(url, true);
  });
  addEventListener("popstate", () => void show(new URL(location.href), false));
  addEventListener("pagehide", () => pending?.abort());
  window.navigation?.addEventListener("navigate", event => {
    if (!event.destination.sameDocument) pending?.abort();
  });
})();
