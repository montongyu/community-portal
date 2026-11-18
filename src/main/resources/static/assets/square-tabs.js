(() => {
  const tabs = document.querySelector("[data-square-tabs]");
  const content = document.getElementById("square-tab-content");
  const search = document.querySelector(".portal-search");
  if (!tabs || !content || !search || !window.ResizeObserver || !window.fetch) return;

  const links = [...tabs.querySelectorAll("a")];
  const identify = url => links.find(link => link.pathname === url.pathname);
  let renderedUrl = location.href;
  let pending;
  const localSelector = "[data-square-slider], [data-square-subtabs]";
  let localNav;
  let localSlider;

  function slider(nav) {
    const marker = nav.querySelector(".square-tab-indicator");
    let target = nav.querySelector('[aria-current="page"]');
    const move = () => {
      marker.style.width = target.offsetWidth + "px";
      marker.style.height = target.offsetHeight + "px";
      marker.style.transform = `translate(${target.offsetLeft}px,${target.offsetTop}px)`;
    };
    move();
    nav.classList.add("square-tabs-enhanced");
    const resize = new ResizeObserver(move);
    resize.observe(nav);
    return {
      select(link) {
        if (link) { target = link; move(); }
      },
      disconnect: () => resize.disconnect(),
    };
  }

  const sections = slider(tabs);
  function attachLocal() {
    localSlider?.disconnect();
    localNav = content.querySelector(localSelector);
    localSlider = localNav ? slider(localNav) : null;
  }
  attachLocal();

  function selectedLocal(url) {
    if (!localNav || url.pathname !== new URL(renderedUrl).pathname) return null;
    const parameter = localNav.dataset.squareSubtabs || "sort";
    const defaultValue = localNav.dataset.squareDefault || "latest";
    const value = candidate => candidate.searchParams.get(parameter) || defaultValue;
    return [...localNav.querySelectorAll("a")].find(link => value(new URL(link.href)) === value(url));
  }

  function updateLocal(next) {
    const currentLinks = localNav.querySelectorAll("a");
    next.querySelector(localSelector).querySelectorAll("a").forEach((link, index) => {
      const current = currentLinks[index];
      current.href = link.getAttribute("href");
      if (link.hasAttribute("aria-current")) current.setAttribute("aria-current", "page");
      else current.removeAttribute("aria-current");
    });
    localSlider.select(localNav.querySelector('[aria-current="page"]'));
  }

  function updateForm(form, next) {
    for (const field of form.querySelectorAll("input[name], select[name]")) {
      const updated = next.elements.namedItem(field.name);
      if (!updated) continue;
      const value = updated.value;
      if (field instanceof HTMLSelectElement) field.replaceChildren(...updated.children);
      field.value = value;
      field.dispatchEvent(new Event("input", { bubbles: true }));
    }
  }

  function render(page, url, anchor) {
    const next = page.getElementById("square-tab-content");
    const nextSearch = page.querySelector(".portal-search");
    if (!next || !nextSearch || page.documentElement.dataset.appearanceAccount !==
        document.documentElement.dataset.appearanceAccount) throw new Error("Square session changed");

    const results = content.querySelector("#square-feed-results");
    const nextResults = next.querySelector("#square-feed-results");
    const subgroup = content.querySelector("[data-square-subcontent]");
    const nextSubgroup = next.querySelector("[data-square-subcontent]");
    if (results && nextResults) {
      const button = anchor?.likeButton;
      if (button && results.contains(button)) {
        const updated = nextResults.querySelector(`[data-topic-card="${CSS.escape(anchor.slug)}"] .topic-like`);
        if (updated) {
          if (!button.disabled) {
            button.value = updated.value;
            button.setAttribute("aria-pressed", updated.getAttribute("aria-pressed"));
            button.setAttribute("aria-label", updated.getAttribute("aria-label"));
            button.querySelector("[data-like-count]").textContent = updated.querySelector("[data-like-count]").textContent;
          }
          updated.replaceWith(button);
        }
      }
      results.replaceChildren(...nextResults.childNodes);
      updateLocal(next);
      const filter = content.querySelector("[data-square-filter]");
      const nextFilter = next.querySelector("[data-square-filter]");
      updateForm(filter, nextFilter);
      filter.querySelector("[data-square-reset]").href = nextFilter.querySelector("[data-square-reset]").getAttribute("href");
    } else if (subgroup && nextSubgroup && url.pathname === new URL(renderedUrl).pathname) {
      subgroup.replaceChildren(...nextSubgroup.childNodes);
      updateLocal(next);
    } else {
      const focused = content.contains(document.activeElement)
        ? document.activeElement.closest("[data-square-local] a")?.getAttribute("href") : null;
      content.replaceChildren(...next.childNodes);
      attachLocal();
      if (focused) [...content.querySelectorAll("[data-square-local] a")]
        .find(link => link.getAttribute("href") === focused)?.focus({preventScroll: true});
    }
    document.title = page.title;
    updateForm(search, nextSearch);
    links.forEach(link => {
      if (link === identify(url)) link.setAttribute("aria-current", "page");
      else link.removeAttribute("aria-current");
    });
  }

  async function show(url, push, refresh = false, anchor) {
    const target = identify(url);
    if (!target) return;
    pending?.abort();
    sections.select(target);
    localSlider?.select(selectedLocal(url));
    if (!refresh && url.href === renderedUrl && url.href === location.href) return;

    const request = new AbortController();
    pending = request;
    content.setAttribute("aria-busy", "true");
    try {
      const response = await fetch(url, {signal: request.signal, cache: "no-store"});
      if (!response.ok || response.redirected) throw new Error("Square requires a full page");
      const page = new DOMParser().parseFromString(await response.text(), "text/html");
      if (request.signal.aborted) return;
      render(page, url, anchor);
      if (refresh) {
        const ranking = page.querySelector("[data-square-ranking]");
        if (ranking) document.querySelector("[data-square-ranking]")?.replaceWith(ranking);
      }
      if (push) history.pushState(null, "", url);
      renderedUrl = location.href;
      return true;
    } catch {
      if (!request.signal.aborted && !refresh) {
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
    const link = event.target.closest("[data-square-tabs] a, [data-square-local] a, [data-square-reset]");
    if (!link || link.origin !== location.origin || link.target || link.hasAttribute("download")) return;
    const url = new URL(link.href);
    if (!identify(url) || url.hash) return;
    if (link.closest("[data-square-slider]")) {
      const fields = new FormData(content.querySelector("[data-square-filter]"));
      fields.set("sort", url.searchParams.get("sort"));
      url.search = new URLSearchParams(fields);
    }
    event.preventDefault();
    void show(url, true);
  });
  document.addEventListener("submit", event => {
    if (event.target !== search && !event.target.matches("[data-square-filter]")) return;
    const url = new URL(event.target.action);
    url.search = new URLSearchParams(new FormData(event.target));
    event.preventDefault();
    void show(url, true);
  });
  document.addEventListener("change", event => {
    if (event.target.matches("[data-square-filter] select")) event.target.form.requestSubmit();
  });
  addEventListener("popstate", () => void show(new URL(location.href), false));
  document.addEventListener("square:refresh", async event => {
    if (await show(new URL(location.href), false, true, event.detail)) {
      document.dispatchEvent(new CustomEvent("square:refreshed", {detail: event.detail}));
    }
  });
  addEventListener("pagehide", () => pending?.abort());
  window.navigation?.addEventListener("navigate", event => {
    if (!event.destination.sameDocument) pending?.abort();
  });
})();
