(() => {
  const root = document.querySelector(".mutual-page");
  if (!root) return;

  const reduced = window.matchMedia?.("(prefers-reduced-motion: reduce)").matches;
  const animatedCounters = new WeakSet();

  function animateCounts(scope = root) {
    if (reduced) return;
    const counters = [...(scope || root).querySelectorAll("[data-count-to]")];
    for (const el of counters) {
      if (animatedCounters.has(el)) continue;
      animatedCounters.add(el);
      const target = Number.parseFloat(el.dataset.countTo || "0");
      const decimals = Number.parseInt(el.dataset.countDecimals || "0", 10);
      const suffix = el.dataset.countSuffix || "";
      if (!Number.isFinite(target) || target <= 0) continue;
      const duration = 520;
      const start = performance.now();
      const step = now => {
        const t = Math.min(1, (now - start) / duration);
        const eased = 1 - Math.pow(1 - t, 3);
        const value = target * eased;
        el.textContent = value.toFixed(decimals) + suffix;
        if (t < 1) requestAnimationFrame(step);
        else el.textContent = target.toFixed(decimals) + suffix;
      };
      requestAnimationFrame(step);
    }
  }

  function revealElements() {
    const items = [...root.querySelectorAll(".panel, .mutual-task-card")].filter(
      el => !el.classList.contains("page-tab-swap-in") && !el.closest(".page-tab-swap-in")
    );
    if (reduced || !("IntersectionObserver" in window)) {
      for (const item of items) item.classList.add("is-visible");
      return;
    }
    root.classList.add("has-motion");
    const observer = new IntersectionObserver(
      entries => {
        for (const entry of entries) {
          if (!entry.isIntersecting) continue;
          entry.target.classList.add("is-visible");
          observer.unobserve(entry.target);
        }
      },
      { threshold: 0.04, rootMargin: "0px 0px -12px 0px" }
    );
    for (const item of items) observer.observe(item);
    setTimeout(() => {
      for (const item of items) item.classList.add("is-visible");
    }, 650);
  }

  root.addEventListener("submit", event => {
    const form = event.target;
    if (!(form instanceof HTMLFormElement) || event.defaultPrevented) return;
    const btn = event.submitter || form.querySelector('button[type="submit"]');
    if (btn) btn.classList.add("is-submitting");
  });

  if (typeof MutationObserver === "function") {
    new MutationObserver(records => {
      for (const record of records) {
        for (const node of record.addedNodes) {
          if (node instanceof Element) animateCounts(node);
        }
      }
    }).observe(root, { childList: true, subtree: false });
  }

  revealElements();
  animateCounts(root);
})();
