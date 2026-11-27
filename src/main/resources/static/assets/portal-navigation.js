(() => {
  if (!window.navigation) return;

  const reduced = matchMedia("(prefers-reduced-motion: reduce)");
  const root = document.documentElement;
  const transferKey = "portal-navigation-pending";
  const historyKey = "portal-navigation-edges";
  let requested;
  let activeTransition;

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

  function animate(transition, eligible, fragment = false) {
    if (!transition) return;
    if (!eligible || reduced.matches || !transition.types) {
      transition.skipTransition();
      return;
    }
    transition.types.add("portal-navigation");
    if (fragment) transition.types.add("portal-fragment");
    activeTransition = transition;
    const clear = () => {
      if (activeTransition === transition) activeTransition = undefined;
    };
    transition.finished.then(clear, clear);
  }

  function linkedHistory({ navigationType, from, entry }) {
    if (navigationType !== "traverse" || !from || !entry) return false;
    return read(historyKey, []).some(([a, b]) =>
      (a === from.key && b === entry.key) || (b === from.key && a === entry.key));
  }

  navigation.addEventListener("navigate", (event) => {
    activeTransition?.skipTransition();
    requested = undefined;
    root.classList.remove("portal-smooth-jump");

    const link = event.sourceElement?.closest("a[href]");
    if (!link || link.closest("[data-page-tabs]") || event.navigationType !== "push" || link.origin !== location.origin ||
        (link.target && link.target.toLowerCase() !== "_self") || link.hasAttribute("download") ||
        link.href !== event.destination.url) return;

    if (event.hashChange) {
      root.classList.toggle("portal-smooth-jump", !reduced.matches);
    } else if (!event.destination.sameDocument) {
      requested = { url: event.destination.url, signal: event.signal };
    }
  });

  document.addEventListener("scrollend", () => root.classList.remove("portal-smooth-jump"));
  reduced.addEventListener("change", () => {
    if (reduced.matches) activeTransition?.skipTransition();
  });

  addEventListener("pageswap", (event) => {
    const { activation, viewTransition } = event;
    const selected = activation?.navigationType === "push" && activation.from && requested &&
      !requested.signal.aborted && requested.url === activation.entry?.url;
    requested = undefined;
    root.classList.remove("portal-smooth-jump");
    if (!viewTransition || !activation) return;
    // The destination key for a push is generated again on arrival. Match the source key and full URL.
    save(transferKey, selected && !reduced.matches ? { from: activation.from.key, url: activation.entry.url } : null);
    animate(viewTransition, selected || linkedHistory(activation));
  });

  addEventListener("pagereveal", (event) => {
    const { viewTransition } = event;
    const activation = navigation.activation;
    const pending = read(transferKey, null);
    save(transferKey, null);
    // A new document can be captured before Chrome applies its native fragment scroll.
    // Leave history traversal and reloads alone so the browser can restore its saved position.
    if (["push", "replace"].includes(activation?.navigationType) && location.hash.length > 1) {
      try {
        document.getElementById(decodeURIComponent(location.hash.slice(1)))
          ?.scrollIntoView({ behavior: "instant", block: "start" });
      } catch (error) {
        if (!(error instanceof URIError)) throw error;
      }
    }
    if (!viewTransition || !activation) return;
    const { from, entry, navigationType } = activation;
    const selected = navigationType === "push" && from && entry &&
      pending?.from === from.key && pending.url === entry.url;
    if (selected && !reduced.matches) {
      const links = read(historyKey, []);
      links.push([from.key, entry.key]);
      save(historyKey, links.slice(-32));
    }
    // When the viewport jumps to a fragment, a clipped old snapshot may leave the main column empty.
    const fragment = Boolean(location.hash || (from?.url && new URL(from.url).hash));
    animate(viewTransition, selected || linkedHistory(activation), fragment);
  });
})();
