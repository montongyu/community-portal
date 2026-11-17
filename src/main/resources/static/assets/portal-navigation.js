(() => {
  if (!("onpageswap" in window) || !("onpagereveal" in window) || !window.navigation) return;

  const reduced = matchMedia("(prefers-reduced-motion: reduce)");
  const transferKey = "portal-resident-navigation";
  const historyKey = "portal-resident-navigation-history";
  let destination;
  let activeTransition;

  document.addEventListener("click", (event) => {
    const link = event.target.closest("a[data-resident-navigation]");
    destination = link && !event.defaultPrevented && event.button === 0 &&
      !event.metaKey && !event.ctrlKey && !event.shiftKey && !event.altKey &&
      !link.hasAttribute("target") && !link.hasAttribute("download") ? link.href : null;
  });

  function transfer(value) {
    try {
      if (value) sessionStorage.setItem(transferKey, value);
      else {
        const pending = sessionStorage.getItem(transferKey);
        sessionStorage.removeItem(transferKey);
        return pending;
      }
    } catch {
      return null;
    }
  }

  function animate(transition) {
    const content = document.querySelector("#portal-content");
    if (!content || reduced.matches) {
      transition.skipTransition();
      return;
    }
    content.classList.add("portal-transition");
    activeTransition = transition;
    const clear = () => {
      if (activeTransition === transition) content.classList.remove("portal-transition");
    };
    transition.finished.then(clear, clear);
  }

  function linkedHistory(activation) {
    const { from, entry } = activation;
    if (activation.navigationType !== "traverse" || !from || !entry) return false;
    try {
      const links = JSON.parse(sessionStorage.getItem(historyKey) ?? "[]");
      return links.some(([a, b]) => (a === from.key && b === entry.key) || (b === from.key && a === entry.key));
    } catch {
      return false;
    }
  }

  function rememberLink(from, entry) {
    try {
      const links = JSON.parse(sessionStorage.getItem(historyKey) ?? "[]");
      links.push([from.key, entry.key]);
      sessionStorage.setItem(historyKey, JSON.stringify(links.slice(-32)));
    } catch {
      // History navigation still works when the browser blocks session storage.
    }
  }

  addEventListener("pageswap", (event) => {
    const { viewTransition, activation } = event;
    if (!viewTransition || !activation) return;
    const entry = activation.entry;
    const selected = activation.navigationType === "push" && destination === entry?.url;
    destination = null;
    if (selected && !reduced.matches) transfer(entry.url);
    if (selected || linkedHistory(activation)) animate(viewTransition);
    else viewTransition.skipTransition();
  });

  addEventListener("pagereveal", (event) => {
    const pending = transfer();
    const { viewTransition } = event;
    const activation = navigation.activation;
    if (!viewTransition || !activation) return;
    if (pending === location.href && activation.navigationType === "push" && activation.from && activation.entry) {
      rememberLink(activation.from, activation.entry);
      animate(viewTransition);
    } else if (linkedHistory(activation)) animate(viewTransition);
    else viewTransition.skipTransition();
  });
})();
