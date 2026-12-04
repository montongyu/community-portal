window.portalTabSlider = function (nav) {
  let target = nav.querySelector('[aria-current="page"]');
  if (!target) return null;

  let marker = nav.querySelector(".square-tab-indicator");
  if (!marker) {
    marker = document.createElement("span");
    marker.className = "square-tab-indicator";
    marker.setAttribute("aria-hidden", "true");
    nav.prepend(marker);
  }

  const reduced = matchMedia("(prefers-reduced-motion: reduce)");
  const events = new AbortController();
  const options = {signal: events.signal};
  const move = () => {
    marker.style.width = target.offsetWidth + "px";
    marker.style.height = target.offsetHeight + "px";
    marker.style.transform = `translate(${target.offsetLeft}px,${target.offsetTop}px)`;
  };
  const reveal = (link, smooth) => {
    const left = link.offsetLeft;
    const right = left + link.offsetWidth;
    if (left < nav.scrollLeft || right > nav.scrollLeft + nav.clientWidth) {
      nav.scrollTo({left: left - (nav.clientWidth - link.offsetWidth) / 2,
        behavior: smooth && !reduced.matches ? "smooth" : "instant"});
    }
  };

  move();
  nav.classList.add("square-tabs-enhanced");
  reveal(target, false);
  const resize = window.ResizeObserver ? new ResizeObserver(move) : null;
  resize?.observe(nav);
  for (const link of nav.querySelectorAll("a")) resize?.observe(link);
  nav.addEventListener("focusin", event => {
    const link = event.target.closest("a[href]");
    if (link) reveal(link, false);
  }, options);

  let drag;
  let dragged = false;
  nav.addEventListener("pointerdown", event => {
    dragged = false;
    if (event.pointerType !== "mouse" || event.button !== 0 || nav.scrollWidth <= nav.clientWidth) return;
    drag = {id: event.pointerId, x: event.clientX, scroll: nav.scrollLeft};
  }, options);
  nav.addEventListener("pointermove", event => {
    if (!drag || drag.id !== event.pointerId || !event.buttons) return;
    const delta = event.clientX - drag.x;
    if (!dragged && Math.abs(delta) < 6) return;
    if (!dragged) {
      dragged = true;
      nav.setPointerCapture(event.pointerId);
      nav.classList.add("is-dragging");
    }
    nav.scrollLeft = drag.scroll - delta;
  }, options);
  const endDrag = () => {
    drag = undefined;
    nav.classList.remove("is-dragging");
  };
  for (const type of ["pointerup", "pointercancel", "lostpointercapture"]) {
    nav.addEventListener(type, endDrag, options);
  }
  nav.addEventListener("dragstart", event => {
    if (drag) event.preventDefault();
  }, options);
  nav.addEventListener("click", event => {
    if (!dragged || event.detail === 0) return;
    dragged = false;
    event.preventDefault();
    event.stopImmediatePropagation();
  }, {capture: true, signal: events.signal});

  return {
    select(link) {
      if (!link) return;
      target = link;
      move();
      reveal(link, true);
    },
    disconnect() {
      resize?.disconnect();
      events.abort();
    },
  };
};

document.addEventListener("DOMContentLoaded", () => {
  const reduced = matchMedia("(prefers-reduced-motion: reduce)");

  function nodesAfter(host) {
    const out = [];
    let cur = host.nextSibling;
    while (cur) {
      out.push(cur);
      cur = cur.nextSibling;
    }
    return out;
  }

  function hasUnloadedExternalScripts(nodes) {
    const loaded = new Set(
      [...document.querySelectorAll("script[src]")].map(s => new URL(s.src, location.href).pathname)
    );
    for (const node of nodes) {
      if (!(node instanceof Element)) continue;
      const scripts = node.matches("script[src]") ? [node] : [...node.querySelectorAll("script[src]")];
      for (const s of scripts) {
        const path = new URL(s.getAttribute("src"), location.href).pathname;
        if (!loaded.has(path)) return true;
      }
    }
    return false;
  }

  function stripScripts(node) {
    if (!(node instanceof Element)) return node;
    if (node.tagName === "SCRIPT") return null;
    node.querySelectorAll("script").forEach(s => s.remove());
    return node;
  }

  function syncBarSiblings(barHost, nav, nextBarHost, nextNav) {
    if (barHost === nav) return;
    for (const child of [...barHost.childNodes]) {
      if (child !== nav) child.remove();
    }
    let afterNav = false;
    for (const child of [...nextBarHost.childNodes]) {
      if (child === nextNav) {
        afterNav = true;
        continue;
      }
      const clean = stripScripts(child);
      if (!clean) continue;
      if (afterNav) barHost.append(clean);
      else barHost.insertBefore(clean, nav);
    }
  }

  for (const nav of document.querySelectorAll("[data-page-tabs]")) {
    const slider = window.portalTabSlider(nav);
    if (!slider) continue;

    const barHost = nav.closest(".page-tab-row, .message-list-toolbar") || nav;
    const container = barHost.parentElement;
    if (!container || !window.fetch) continue;

    const navLabel = nav.getAttribute("aria-label") || "";
    let pending;
    let renderedUrl = location.href;

    async function showTab(url, push) {
      pending?.abort();
      const links = [...nav.querySelectorAll("a[href]")];
      const clicked = links.find(a => {
        try {
          const u = new URL(a.href, location.href);
          return u.pathname === url.pathname && u.search === url.search;
        } catch { return false; }
      });
      if (clicked) {
        links.forEach(a => a === clicked ? a.setAttribute("aria-current", "page") : a.removeAttribute("aria-current"));
        slider.select(clicked);
      }
      if (url.href === renderedUrl && url.href === location.href) return;

      const controller = new AbortController();
      pending = controller;
      const oldSiblings = nodesAfter(barHost);
      for (const n of oldSiblings) {
        if (n instanceof Element) n.classList.add("page-tab-switching");
      }
      container.setAttribute("aria-busy", "true");

      try {
        const response = await fetch(url, { signal: controller.signal, cache: "no-store" });
        if (!response.ok || response.redirected) throw new Error("Full reload needed");
        const page = new DOMParser().parseFromString(await response.text(), "text/html");
        if (controller.signal.aborted) return;

        if (page.documentElement.dataset.appearanceAccount !== document.documentElement.dataset.appearanceAccount) {
          throw new Error("Account changed");
        }

        const nextNav = [...page.querySelectorAll("[data-page-tabs]")]
          .find(candidate => (candidate.getAttribute("aria-label") || "") === navLabel);
        if (!nextNav) throw new Error("Matching tabs not found");
        const nextBarHost = nextNav.closest(".page-tab-row, .message-list-toolbar") || nextNav;
        const incoming = nodesAfter(nextBarHost);
        if (hasUnloadedExternalScripts(incoming)) throw new Error("New external script required");

        // Update nav tab links & indicator
        const nextLinks = [...nextNav.querySelectorAll("a[href]")];
        links.forEach((a, idx) => {
          const nextLink = nextLinks[idx];
          if (!nextLink) return;
          a.href = nextLink.getAttribute("href");
          if (nextLink.hasAttribute("aria-current")) a.setAttribute("aria-current", "page");
          else a.removeAttribute("aria-current");
        });
        slider.select(nav.querySelector('[aria-current="page"]'));

        syncBarSiblings(barHost, nav, nextBarHost, nextNav);

        // Sync preceding description paragraph if any (e.g. utility-tabs)
        const prevDesc = barHost.previousElementSibling;
        const nextPrevDesc = nextBarHost.previousElementSibling;
        if (prevDesc?.matches("p.secondary") && nextPrevDesc?.matches("p.secondary")) {
          prevDesc.textContent = nextPrevDesc.textContent;
        }

        for (const n of nodesAfter(barHost)) n.remove();
        for (const node of incoming) {
          const clean = stripScripts(node);
          if (!clean) continue;
          if (clean instanceof Element && !reduced.matches) {
            clean.classList.remove("page-tab-swap-in");
            clean.classList.add("page-tab-swap-in");
          }
          container.append(clean);
        }

        document.title = page.title;
        const nextCrumb = page.querySelector(".breadcrumb-current");
        const curCrumb = document.querySelector(".breadcrumb-current");
        if (nextCrumb && curCrumb) curCrumb.textContent = nextCrumb.textContent;

        if (push) history.pushState({ pageTabUrl: url.href }, "", url);
        renderedUrl = location.href;

        window.portalBindBusinessFilters?.(container);
        window.portalSyncCatalogTabs?.(nav);
      } catch {
        if (!controller.signal.aborted) {
          if (push) location.assign(url);
          else location.reload();
        }
      } finally {
        if (pending === controller) {
          pending = undefined;
          container.removeAttribute("aria-busy");
        }
      }
    }

    nav.addEventListener("click", event => {
      const link = event.target.closest("a[href]");
      if (!link || event.defaultPrevented || event.button || event.ctrlKey || event.metaKey ||
          event.shiftKey || event.altKey || link.target || link.hasAttribute("download") ||
          link.origin !== location.origin) return;
      event.preventDefault();
      void showTab(new URL(link.href, location.href), true);
    });

    addEventListener("popstate", () => {
      if (nav.isConnected) void showTab(new URL(location.href), false);
    });
    addEventListener("pagehide", () => pending?.abort());
  }
});
