(() => {
  const reduced = matchMedia("(prefers-reduced-motion: reduce)");
  const root = document.documentElement;
  const transferKey = "portal-navigation-pending";
  const historyKey = "portal-navigation-edges";
  let requested;
  let activeTransition;
  let progressBar;
  let progressTimer;

  root.dataset.portalNavReady = "true";

  function read(key, fallback) {
    try {
      return JSON.parse(sessionStorage.getItem(key)) ?? fallback;
    } catch {
      return fallback;
    }
  }

  function save(key, value) {
    try {
      if (value === null) sessionStorage.removeItem(key);
      else sessionStorage.setItem(key, JSON.stringify(value));
    } catch {
      // Native navigation remains available when session storage is disabled.
    }
  }

  function showProgress() {
    if (reduced.matches) return;
    clearTimeout(progressTimer);
    progressTimer = setTimeout(() => {
      if (!progressBar) {
        progressBar = document.createElement("div");
        progressBar.className = "portal-nav-progress";
        progressBar.setAttribute("aria-hidden", "true");
      }
      if (!progressBar.isConnected && document.body) {
        document.body.append(progressBar);
      }
    }, 120);
  }

  function clearProgress() {
    clearTimeout(progressTimer);
    progressBar?.remove();
  }

  function triggerFallbackEntrance() {
    if (reduced.matches) return;
    const content = document.getElementById("portal-content");
    if (!content) return;
    content.classList.remove("portal-page-enter");
    void content.offsetWidth;
    content.classList.add("portal-page-enter");
  }

  function animate(transition, eligible, fragment = false) {
    if (!transition) return false;
    if (!eligible || reduced.matches || !transition.types) {
      transition.skipTransition();
      return false;
    }
    transition.types.add("portal-navigation");
    if (fragment) transition.types.add("portal-fragment");
    activeTransition = transition;
    const clear = () => {
      if (activeTransition === transition) activeTransition = undefined;
    };
    transition.finished.then(clear, clear);
    return true;
  }

  if (!window.navigation) {
    document.addEventListener("DOMContentLoaded", triggerFallbackEntrance);
    return;
  }

  function isSameOriginUrl(rawUrl) {
    try {
      return new URL(rawUrl, location.href).origin === location.origin;
    } catch {
      return false;
    }
  }

  function linkedHistory({ navigationType, from, entry }) {
    if (navigationType !== "traverse" || !from || !entry) return false;
    if (isSameOriginUrl(from.url) && isSameOriginUrl(entry.url)) return true;
    return read(historyKey, []).some(([a, b]) =>
      (a === from.key && b === entry.key) || (b === from.key && a === entry.key));
  }

  navigation.addEventListener("navigate", (event) => {
    activeTransition?.skipTransition();
    requested = undefined;
    root.classList.remove("portal-smooth-jump");

    if (event.downloadRequest || !isSameOriginUrl(event.destination.url)) return;
    const link = event.sourceElement?.closest("a[href]");
    if (link && ((link.target && link.target.toLowerCase() !== "_self") || link.hasAttribute("download"))) return;

    if (event.hashChange) {
      root.classList.toggle("portal-smooth-jump", !reduced.matches);
    } else if (!event.destination.sameDocument && ["push", "replace", "traverse"].includes(event.navigationType)) {
      requested = { url: event.destination.url, signal: event.signal };
      showProgress();
    }
  });

  document.addEventListener("scrollend", () => root.classList.remove("portal-smooth-jump"));
  addEventListener("pagehide", clearProgress);
  addEventListener("pageshow", clearProgress);
  reduced.addEventListener("change", () => {
    if (reduced.matches) {
      activeTransition?.skipTransition();
      clearProgress();
    }
  });

  addEventListener("pageswap", (event) => {
    const { activation, viewTransition } = event;
    const isSameOrigin = activation?.entry?.url && isSameOriginUrl(activation.entry.url);
    const selected = Boolean(
      activation &&
      isSameOrigin &&
      (["push", "replace"].includes(activation.navigationType) &&
        activation.from &&
        (!requested || (!requested.signal.aborted && requested.url === activation.entry?.url)))
    );
    requested = undefined;
    root.classList.remove("portal-smooth-jump");
    if (!viewTransition || !activation) return;
    save(transferKey, selected && !reduced.matches ? { from: activation.from.key, url: activation.entry.url } : null);
    animate(viewTransition, selected || linkedHistory(activation));
  });

  addEventListener("pagereveal", (event) => {
    clearProgress();
    const { viewTransition } = event;
    const activation = navigation.activation;
    const pending = read(transferKey, null);
    save(transferKey, null);

    if (["push", "replace"].includes(activation?.navigationType) && location.hash.length > 1) {
      try {
        document.getElementById(decodeURIComponent(location.hash.slice(1)))
          ?.scrollIntoView({ behavior: "instant", block: "start" });
      } catch (error) {
        if (!(error instanceof URIError)) throw error;
      }
    }

    const { from, entry, navigationType } = activation || {};
    const sameOriginPending = entry && pending?.from === from?.key && pending.url === entry.url;
    const selected = Boolean(
      activation &&
      (["push", "replace"].includes(navigationType) && from && entry && (sameOriginPending || isSameOriginUrl(from.url)))
    );
    if (selected && !reduced.matches) {
      const links = read(historyKey, []);
      links.push([from.key, entry.key]);
      save(historyKey, links.slice(-32));
    }
    const fragment = Boolean(location.hash || (from?.url && new URL(from.url).hash));
    const ranVT = animate(viewTransition, selected || (activation && linkedHistory(activation)), fragment);
    if (!ranVT && !reduced.matches) {
      triggerFallbackEntrance();
    }
  });
})();
