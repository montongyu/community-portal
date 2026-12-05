(() => {
  const panel = document.getElementById("replies");
  if (!panel) return;
  const list = panel.querySelector("#reply-list");
  const nav = panel.querySelector("[data-reply-sort]");
  const slider = window.portalTabSlider(nav);
  const sortLinks = [...nav.querySelectorAll("a[data-sort]")];
  const sortError = panel.querySelector("[data-reply-sort-error]");
  const reduced = matchMedia("(prefers-reduced-motion: reduce)");
  let pendingSort;

  async function readPanel(url, signal) {
    const target = new URL(url);
    target.hash = "";
    target.searchParams.set("replyPanel", "true");
    const response = await fetch(target, {signal, redirect: "error", cache: "no-store"});
    if (!response.ok) throw new Error("无法刷新回复，请重试。");
    const next = new DOMParser().parseFromString(await response.text(), "text/html")
      .getElementById("replies");
    if (!next) throw new Error("回复区暂时不可用，请重试。");
    next.querySelectorAll("[data-square-cancel]").forEach(button => { button.hidden = false; });
    return next;
  }

  function updateCount(next) {
    panel.dataset.count = next.dataset.count;
    document.querySelectorAll("[data-thread-count]").forEach(count => {
      count.textContent = next.dataset.count;
    });
  }

  function replaceList(next, animate = false) {
    const y = scrollY;
    list.replaceChildren(...next.querySelector("#reply-list").childNodes);
    updateCount(next);
    window.scrollTo({top: y, behavior: "instant"});
    list.classList.remove("page-tab-switching");
    if (animate && !reduced.matches) {
      list.classList.remove("page-tab-swap-in");
      void list.offsetWidth;
      list.classList.add("page-tab-swap-in");
    }
  }

  window.portalSquareThread = {
    async insert(id, form) {
      const next = await readPanel(location.href);
      const article = next.querySelector(`#reply-${id}`);
      if (!article) throw new Error("回复已提交，暂时无法显示，请重试。");
      const y = scrollY;
      if (!document.getElementById("reply-" + id)) {
        const parent = form.elements.parentId?.value;
        const siblings = parent
          ? document.getElementById("reply-" + parent)?.querySelector(":scope > .reply-nesting")
          : list;
        if (!siblings) throw new Error("回复已提交，暂时无法显示，请重试。");
        siblings.querySelector("[data-no-replies]")?.remove();
        siblings.hidden = false;
        const firstUnpinned = [...siblings.children].find(item => item.dataset.pinned === "false");
        siblings.insertBefore(article, firstUnpinned || null);
      }
      const key = next.querySelector(".reply-composer [name=submissionKey]").value;
      form.elements.submissionKey.value = key;
      form.elements.body.value = "";
      updateCount(next);
      panel.querySelector("[data-reply-status]").textContent = "回复已提交。";
      window.scrollTo({top: y, behavior: "instant"});
    }
  };

  nav.addEventListener("click", async event => {
    if (!window.fetch || event.defaultPrevented || event.button !== 0 || event.metaKey ||
        event.ctrlKey || event.shiftKey || event.altKey) return;
    const link = event.target.closest("a[data-sort]");
    if (!link) return;
    event.preventDefault();
    pendingSort?.abort();
    const request = new AbortController();
    pendingSort = request;
    sortError.hidden = true;
    slider?.select(link);
    list.classList.remove("page-tab-swap-in");
    list.classList.add("page-tab-switching");
    list.setAttribute("aria-busy", "true");
    try {
      const url = new URL(location.href);
      url.searchParams.set("replySort", link.dataset.sort);
      const next = await readPanel(url, request.signal);
      if (request.signal.aborted) return;
      replaceList(next, true);
      document.querySelectorAll('input[name="replySort"]').forEach(field => {
        field.value = link.dataset.sort;
      });
      for (const option of sortLinks) {
        if (option === link) option.setAttribute("aria-current", "page");
        else option.removeAttribute("aria-current");
      }
      history.replaceState(history.state, "", url);
    } catch {
      if (!request.signal.aborted) {
        sortError.textContent = "无法切换回复排序，请重试。";
        sortError.hidden = false;
        slider?.select(nav.querySelector('[aria-current="page"]'));
      }
    } finally {
      if (pendingSort === request) {
        pendingSort = undefined;
        list.classList.remove("page-tab-switching");
        list.removeAttribute("aria-busy");
      }
    }
  });

  const focusReply = new URL(location.href).searchParams.get("focusReply");
  function centerReceived() {
    if (!/^\d+$/.test(focusReply || "")) return;
    const article = document.getElementById("reply-" + focusReply);
    const body = article?.querySelector(":scope > .reply-content");
    if (!body) return;
    const target = body.getBoundingClientRect();
    const y = Math.max(0, scrollY + target.top + (Math.min(target.height, innerHeight) - innerHeight) / 2);
    if (y + innerHeight > document.scrollingElement.scrollHeight) {
      const thread = panel.closest("main");
      const minimum = y + innerHeight - (scrollY + thread.getBoundingClientRect().bottom);
      if (minimum > 0) thread.style.paddingBottom = Math.ceil(minimum) + "px";
    }
    window.scrollTo({top: y, behavior: "instant"});
  }
  if (focusReply && window.navigation?.activation?.navigationType !== "traverse") {
    centerReceived();
    addEventListener("pageshow", event => {
      if (!event.persisted) requestAnimationFrame(centerReceived);
    }, {once: true});
  }
  addEventListener("pageshow", event => {
    if (!event.persisted) return;
    const url = location.href;
    readPanel(url).then(next => {
      if (location.href === url && !pendingSort) replaceList(next);
    }).catch(() => {});
  });
})();
