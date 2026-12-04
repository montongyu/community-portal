(() => {
  window.portalBindBusinessFilters = function (root = document) {
    for (const form of (root || document).querySelectorAll("form.business-filter")) {
      if (form.dataset.filterBound === "true") continue;
      form.dataset.filterBound = "true";

      const query = form.elements.q;
      const clear = form.querySelector("[data-clear-query]");
      if (query && clear) {
        clear.hidden = !query.value;
        query.addEventListener("input", () => { clear.hidden = !query.value; });
        clear.addEventListener("click", () => {
          query.value = "";
          clear.hidden = true;
          query.focus();
          form.requestSubmit();
        });
      }
      const from = form.elements.from;
      const to = form.elements.to || form.elements.through;
      const dateError = form.querySelector("[data-date-error]");
      function datesValid() {
        if (!dateError) return true;
        const backwards = from.value && to.value && from.value > to.value;
        const message = backwards ? "起始日期不能晚于截止日期。" : "";
        dateError.hidden = !message;
        dateError.textContent = message;
        to.setCustomValidity(message);
        if (message) to.setAttribute("aria-invalid", "true");
        else to.removeAttribute("aria-invalid");
        return !message;
      }
      form.addEventListener("change", event => {
        if (event.target === query || !event.target.matches("input, select")) return;
        if (datesValid()) form.requestSubmit();
      });
      form.addEventListener("submit", event => {
        if (!datesValid()) event.preventDefault();
      });
      for (const field of [from, to].filter(Boolean)) field.addEventListener("input", datesValid);
    }
  };

  window.portalSyncCatalogTabs = function (nav = document.querySelector("[data-catalog-tabs]")) {
    if (!nav) return;
    const active = nav.querySelector('[aria-current="page"]');
    if (!active) return;
    const key = "portal-catalog-tabs:" + document.documentElement.dataset.appearanceAccount;
    try {
      const historyByCategory = JSON.parse(sessionStorage.getItem(key) || "{}");
      historyByCategory[active.dataset.catalogCategory] = location.pathname + location.search;
      sessionStorage.setItem(key, JSON.stringify(historyByCategory));
      for (const link of nav.querySelectorAll("a[data-catalog-category]")) {
        const previous = historyByCategory[link.dataset.catalogCategory];
        if (previous && previous.startsWith("/") && !previous.startsWith("//")) link.href = previous;
      }
    } catch {}
  };

  window.portalBindBusinessFilters(document);
  window.portalSyncCatalogTabs(document.querySelector("[data-catalog-tabs]"));
})();
