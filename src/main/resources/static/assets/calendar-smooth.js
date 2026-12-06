document.addEventListener("DOMContentLoaded", () => {
  const rootMain = document.querySelector("main.agenda-page");
  if (!rootMain || !window.fetch) return;

  const reduced = matchMedia("(prefers-reduced-motion: reduce)");
  let pending;

  function cleanUrl(rawUrl) {
    const url = new URL(rawUrl, location.href);
    url.hash = "";
    return url;
  }

  function stripScripts(node) {
    if (!(node instanceof Element)) return node;
    if (node.tagName === "SCRIPT") return null;
    node.querySelectorAll("script").forEach(s => s.remove());
    return node;
  }

  function replayClass(el, cls, ...removeOthers) {
    if (!el || reduced.matches) return;
    el.classList.remove(cls, ...removeOthers);
    void el.offsetWidth;
    el.classList.add(cls);
  }

  function syncFieldValue(field, value) {
    if (!field || field.value === value) return;
    field.value = value;
    field.dispatchEvent(new Event("change", { bubbles: true }));
    const next = field.nextElementSibling;
    if (next?.classList.contains("portal-choice-trigger")) {
      const span = next.querySelector("span") || next;
      if (field instanceof HTMLSelectElement) {
        const opt = field.selectedOptions[0];
        span.textContent = opt?.dataset.choiceDisplay || opt?.textContent.trim() || "请选择";
      } else if (field.type === "month") {
        span.textContent = value || "选择月份";
      }
    }
  }

  function syncLinksAndForm(nextMain, dayOnly) {
    const curMemoBtn = rootMain.querySelector(".calendar-heading a.button");
    const nextMemoBtn = nextMain.querySelector(".calendar-heading a.button");
    if (curMemoBtn && nextMemoBtn) {
      curMemoBtn.href = nextMemoBtn.getAttribute("href");
    }

    const curLegend = rootMain.querySelector(".calendar-legend");
    const nextLegend = nextMain.querySelector(".calendar-legend");
    if (curLegend && nextLegend) {
      curLegend.innerHTML = nextLegend.innerHTML;
    }

    const curForm = rootMain.querySelector('form[action*="/resident/calendar"]');
    const nextForm = nextMain.querySelector('form[action*="/resident/calendar"]');
    if (curForm && nextForm) {
      const nextDate = nextForm.querySelector('input[name="date"]');
      const curDate = curForm.querySelector('input[name="date"]');
      if (curDate && nextDate) curDate.value = nextDate.value;

      const curClear = curForm.querySelector('a[href*="/resident/calendar"]');
      const nextClear = nextForm.querySelector('a[href*="/resident/calendar"]');
      if (curClear && nextClear) curClear.href = nextClear.getAttribute("href");

      if (!dayOnly) {
        const curMonth = curForm.querySelector('input[name="month"]');
        const nextMonth = nextForm.querySelector('input[name="month"]');
        if (curMonth && nextMonth) syncFieldValue(curMonth, nextMonth.value);

        for (const name of ["category", "subject", "status"]) {
          const curSel = curForm.querySelector(`select[name="${name}"]`);
          const nextSel = nextForm.querySelector(`select[name="${name}"]`);
          if (curSel && nextSel) syncFieldValue(curSel, nextSel.value);
        }
      }
    }
  }

  function highlightSelectedDay(dayCell) {
    if (!dayCell) return;
    const prev = rootMain.querySelector(".calendar-day.selected-day");
    if (prev && prev !== dayCell) {
      prev.classList.remove("selected-day");
      prev.querySelector(".calendar-day-link")?.removeAttribute("aria-current");
    }
    dayCell.classList.add("selected-day");
    dayCell.querySelector(".calendar-day-link")?.setAttribute("aria-current", "date");
  }

  async function loadCalendar(targetUrl, { mode = "month", direction = "fade", push = true, clickedDay = null } = {}) {
    pending?.abort();
    const controller = new AbortController();
    pending = controller;

    const url = cleanUrl(targetUrl);
    const dayOnly = mode === "day";
    if (dayOnly && clickedDay) {
      highlightSelectedDay(clickedDay);
    }

    const agenda = rootMain.querySelector("#agenda");
    const grid = rootMain.querySelector(".calendar-grid");
    agenda?.classList.add("is-loading");
    if (!dayOnly) grid?.classList.add("is-loading");
    rootMain.setAttribute("aria-busy", "true");

    try {
      const response = await fetch(url, { signal: controller.signal, cache: "no-store" });
      if (!response.ok || response.redirected) throw new Error("Reload required");
      const doc = new DOMParser().parseFromString(await response.text(), "text/html");
      if (controller.signal.aborted) return;

      if (doc.documentElement.dataset.appearanceAccount !== document.documentElement.dataset.appearanceAccount) {
        throw new Error("Account changed");
      }

      const nextMain = doc.querySelector("main.agenda-page");
      const nextAgenda = nextMain?.querySelector("#agenda");
      if (!nextMain || !nextAgenda) throw new Error("Calendar layout missing");

      if (!dayOnly) {
        const curNav = rootMain.querySelector(".calendar-navigation");
        const nextNav = nextMain.querySelector(".calendar-navigation");
        if (curNav && nextNav) {
          curNav.innerHTML = "";
          for (const child of [...nextNav.childNodes]) {
            const clean = stripScripts(child);
            if (clean) curNav.append(clean);
          }
        }

        const curTitle = rootMain.querySelector("#calendar-month");
        const nextTitle = nextMain.querySelector("#calendar-month");
        if (curTitle && nextTitle) curTitle.textContent = nextTitle.textContent;

        const curCount = curTitle?.parentElement?.querySelector(".secondary");
        const nextCount = nextTitle?.parentElement?.querySelector(".secondary");
        if (curCount && nextCount) curCount.textContent = nextCount.textContent;

        const nextGrid = nextMain.querySelector(".calendar-grid");
        if (grid && nextGrid) {
          grid.innerHTML = "";
          for (const child of [...nextGrid.childNodes]) {
            const clean = stripScripts(child);
            if (clean) grid.append(clean);
          }
          grid.classList.remove("is-loading");
          const enterClass = direction === "prev"
            ? "month-enter-prev"
            : direction === "next"
              ? "month-enter-next"
              : "month-enter-fade";
          replayClass(grid, enterClass, "month-enter-prev", "month-enter-next", "month-enter-fade");
        }
      }

      if (agenda) {
        agenda.innerHTML = "";
        for (const child of [...nextAgenda.childNodes]) {
          const clean = stripScripts(child);
          if (clean) agenda.append(clean);
        }
        agenda.classList.remove("is-loading");
        replayClass(agenda, "agenda-enter");
      }

      syncLinksAndForm(nextMain, dayOnly);

      if (push) {
        history.pushState({ portalCalendar: true }, "", url.pathname + url.search);
      }

      if (dayOnly && window.innerWidth <= 700 && agenda) {
        const rect = agenda.getBoundingClientRect();
        if (rect.top > window.innerHeight * 0.72 || rect.bottom < 0) {
          agenda.scrollIntoView({ behavior: reduced.matches ? "auto" : "smooth", block: "nearest" });
        }
      }
    } catch (error) {
      if (error.name === "AbortError") return;
      location.href = cleanUrl(targetUrl).href;
    } finally {
      if (pending === controller) {
        pending = undefined;
        agenda?.classList.remove("is-loading");
        grid?.classList.remove("is-loading");
        rootMain.removeAttribute("aria-busy");
      }
    }
  }

  rootMain.addEventListener("click", (event) => {
    if (event.defaultPrevented || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey || event.button !== 0) {
      return;
    }

    const dayLink = event.target.closest(".calendar-day-link");
    const dayCell = event.target.closest(".calendar-day:not(.outside)");
    if (dayCell && rootMain.querySelector(".calendar-grid")?.contains(dayCell)) {
      const targetLink = dayLink || dayCell.querySelector(".calendar-day-link");
      if (targetLink?.href) {
        event.preventDefault();
        void loadCalendar(targetLink.href, { mode: "day", push: true, clickedDay: dayCell });
        return;
      }
    }

    const link = event.target.closest("a[href]");
    if (!link) return;
    if (link.closest("#agenda")) return;

    let url;
    try {
      url = new URL(link.href, location.href);
    } catch {
      return;
    }
    if (url.origin !== location.origin || url.pathname !== location.pathname) return;

    event.preventDefault();
    const text = link.textContent.trim();
    const direction = text.includes("上一月") ? "prev" : text.includes("下一月") ? "next" : "fade";
    void loadCalendar(url.href, { mode: "month", direction, push: true });
  });

  const filterForm = rootMain.querySelector('form[action*="/resident/calendar"]');
  if (filterForm) {
    filterForm.addEventListener("submit", (event) => {
      event.preventDefault();
      const url = new URL(filterForm.action, location.href);
      url.search = new URLSearchParams(new FormData(filterForm)).toString();
      void loadCalendar(url.href, { mode: "month", direction: "fade", push: true });
    });
  }

  window.addEventListener("popstate", () => {
    if (location.pathname !== cleanUrl(location.href).pathname) return;
    void loadCalendar(location.href, { mode: "month", direction: "fade", push: false });
  });
});
