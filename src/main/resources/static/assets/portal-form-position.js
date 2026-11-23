(() => {
  const key = "portal-native-form-position";
  const listKey = "portal-native-list-positions";
  const account = document.documentElement.dataset.appearanceAccount;
  const scroller = () => document.body.classList.contains("portal-admin")
    ? document.getElementById("portal-content") : document.scrollingElement;
  const currentPath = () => location.pathname + location.search;
  function listPath(href = location.href) {
    const url = new URL(href,location.href);
    if (url.pathname === "/resident/square/mine" && url.searchParams.get("tab") === "posts") {
      url.searchParams.delete("tab");
    }
    url.searchParams.sort();
    return url.pathname + url.search;
  }

  function formAt(action, index) {
    return [...document.forms].filter(form => form.action === action)[index];
  }

  function detailsName(details) {
    return details.querySelector(":scope > summary")?.textContent.trim() || "";
  }

  function rowLink(row) {
    return row?.querySelector("a[href]")?.href || null;
  }

  function rows() {
    return [...document.querySelectorAll("#portal-content main li, #portal-content main tr, #portal-content main article")];
  }

  function restoreList(saved) {
    const candidates = rows();
    for (const entry of saved.rows) {
      const row = candidates.find(item => rowLink(item) === entry.link);
      if (row) {
        const area = scroller();
        area.scrollTop += row.getBoundingClientRect().top - entry.offset;
        return;
      }
    }
    scroller().scrollTop = saved.scroll;
  }

  try {
    const saved = JSON.parse(sessionStorage.getItem(key));
    sessionStorage.removeItem(key);
    if (saved && saved.account === account && Date.now() - saved.time < 60000 &&
        (currentPath() === saved.page || location.pathname === saved.actionPath)) {
      const sections = [...document.querySelectorAll("#portal-content details")];
      for (const entry of saved.open) {
        const matches = sections.filter(item => detailsName(item) === entry.name);
        if (matches[entry.index]) matches[entry.index].open = true;
      }
      const matchingSection = saved.formSection && sections
        .filter(item => detailsName(item) === saved.formSection.name)[saved.formSection.index];
      const form = [...(matchingSection?.querySelectorAll("form") || [])]
        .find(item => item.action === saved.action) || formAt(saved.action, saved.index);
      const area = scroller();
      const buttons = [...(form?.querySelectorAll('button:not([type]), button[type="submit"], input[type="submit"]') || [])];
      const button = buttons.find(item => saved.buttonName && item.name === saved.buttonName && item.value === saved.buttonValue)
        || buttons[saved.buttonIndex] || buttons[0];
      area.scrollTop = button ? area.scrollTop + button.getBoundingClientRect().top - saved.offset : saved.scroll;
      if (saved.focus && button instanceof HTMLElement) button.focus({preventScroll: true});
    } else if (!location.hash) {
      const referrer = document.referrer ? new URL(document.referrer) : null;
      const back = referrer?.origin === location.origin ? referrer.searchParams.get("returnTo") : null;
      const historyReturn = performance.getEntriesByType("navigation")[0]?.type === "back_forward";
      const afterForm = saved && saved.account === account && Date.now() - saved.time < 60000;
      if (historyReturn || afterForm || (back && listPath(back) === listPath())) {
        const lists = JSON.parse(sessionStorage.getItem(listKey) || "{}");
        const list = lists[listPath()];
        if (list && list.account === account && Date.now() - list.time < 3600000) restoreList(list);
      }
    }
  } catch {
    // Storage may be unavailable; native submission remains unchanged.
  }

  addEventListener("click", event => {
    if (event.defaultPrevented || event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
    const link = event.target.closest("#portal-content main a[href]");
    const row = link?.closest("li, tr, article");
    if (!row || link.origin !== location.origin || link.target || link.hasAttribute("download") ||
        (link.pathname === location.pathname && link.search === location.search)) return;
    const siblings = [...row.parentElement.children];
    const index = siblings.indexOf(row);
    const related = [row, siblings[index + 1], siblings[index - 1]].flatMap(item => {
      const url = rowLink(item);
      return url ? [{link: url, offset: item.getBoundingClientRect().top}] : [];
    });
    if (!related.length) return;
    try {
      const positions = JSON.parse(sessionStorage.getItem(listKey) || "{}");
      positions[listPath()] = {account, rows: related, scroll: scroller().scrollTop, time: Date.now()};
      sessionStorage.setItem(listKey, JSON.stringify(Object.fromEntries(Object.entries(positions).slice(-20))));
    } catch {
      // Navigation still works without storage.
    }
  });

  addEventListener("submit", event => {
    const form = event.target;
    if (event.defaultPrevented || !(form instanceof HTMLFormElement) ||
        form.method.toLowerCase() !== "post" || form.target || new URL(form.action).origin !== location.origin) return;
    const button = event.submitter;
    if (!(button instanceof HTMLElement)) return;
    try {
      const sections = [...document.querySelectorAll("#portal-content details")];
      const containingSection = form.closest("details");
      const formSection = containingSection ? {
        name: detailsName(containingSection),
        index: sections.filter(item => detailsName(item) === detailsName(containingSection)).indexOf(containingSection)
      } : null;
      const buttons = [...form.querySelectorAll('button:not([type]), button[type="submit"], input[type="submit"]')];
      sessionStorage.setItem(key, JSON.stringify({
        account, page: currentPath(), action: form.action, actionPath: new URL(form.action).pathname,
        index: [...document.forms].filter(item => item.action === form.action).indexOf(form),
        offset: button.getBoundingClientRect().top, scroll: scroller().scrollTop,
        focus: document.activeElement === button, formSection,
        buttonName: button.getAttribute("name"), buttonValue: button.value, buttonIndex: buttons.indexOf(button),
        open: [...document.querySelectorAll("#portal-content details")].flatMap((item, i, items) =>
          item.open ? [{name: detailsName(item), index: items.slice(0, i).filter(other => detailsName(other) === detailsName(item)).length}] : []),
        time: Date.now()
      }));
    } catch {
      // The original form still works without session storage.
    }
  });
})();
