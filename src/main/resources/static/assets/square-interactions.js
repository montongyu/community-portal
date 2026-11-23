(() => {
  const feed = "/resident/square";
  const storageKey = "square-list-positions";
  const account = document.documentElement.dataset.appearanceAccount;
  const isFeed = () => location.pathname === feed;
  const replyOffsets = new WeakMap();

  document.addEventListener("DOMContentLoaded", () => {
    document.querySelectorAll("[data-square-cancel]").forEach(button => { button.hidden = false; });
    const tags = document.querySelector("[data-tag-limit]");
    if (!tags) return;
    const feedback = document.getElementById("tag-error");
    const limit = Number(tags.dataset.tagLimit);
    const validate = (show) => {
      const labels = new Set(tags.value.split(/[、,，]/)
        .map(tag => tag.replace(/^[\p{White_Space}\uFEFF]+|[\p{White_Space}\uFEFF]+$/gu, ""))
        .filter(tag => [...tag].length > limit));
      const error = labels.size
        ? `每个标签最多 ${limit} 个字。请修改${[...labels].map(tag => `「${tag}」`).join("、")}。`
        : "";
      tags.setCustomValidity(error);
      if (show) {
        tags.setAttribute("aria-invalid", String(Boolean(error)));
        feedback.textContent = error;
        feedback.hidden = !error;
      }
    };
    validate(false);
    tags.addEventListener("input", () => validate(true));
    tags.addEventListener("invalid", () => validate(true));
  });
  document.addEventListener("toggle", event => {
    const drawer = event.target;
    if (drawer.matches(".square-reply-drawer[open]")) {
      replyOffsets.set(drawer, drawer.querySelector("summary").getBoundingClientRect().top);
    }
  }, true);

  function positions() {
    try {
      return JSON.parse(sessionStorage.getItem(storageKey)) || {};
    } catch {
      return {};
    }
  }

  function findPosition(token) {
    const position = positions()[token];
    if (!position || position.account !== account) return null;
    const url = new URL(position.url);
    return url.origin === location.origin && url.pathname === feed ? position : null;
  }

  function measure(card) {
    return {
      slug: card.dataset.topicCard, offset: card.getBoundingClientRect().top, y: scrollY
    };
  }

  function restore(position) {
    if (!position || !isFeed()) return;
    const card = document.querySelector(`[data-topic-card="${CSS.escape(position.slug)}"]`);
    const y = card ? scrollY + card.getBoundingClientRect().top - position.offset : position.y;
    window.scrollTo({top: y, behavior: "instant"});
    return card;
  }

  function arrival() {
    const url = new URL(location.href);
    const token = url.searchParams.get("squareRestore");
    const position = findPosition(token) || history.state?.squareListPosition;
    if (!position || position.account !== account) return null;
    url.searchParams.delete("squareRestore");
    if (position.url !== url.href) return null;
    if (token) history.replaceState({...history.state, squareListPosition: position}, "", url);
    history.scrollRestoration = "manual";
    return position;
  }

  document.addEventListener("click", event => {
    if (event.defaultPrevented || event.button !== 0 || event.metaKey ||
        event.ctrlKey || event.shiftKey || event.altKey) return;
    if (event.target.closest("[data-square-cancel]")) {
      const drawer = event.target.closest("details");
      const trigger = drawer.querySelector("summary");
      const offset = replyOffsets.get(drawer);
      drawer.open = false;
      trigger.focus({preventScroll: true});
      if (offset !== undefined) {
        window.scrollBy({top: trigger.getBoundingClientRect().top - offset, behavior: "instant"});
      }
      return;
    }
    const link = event.target.closest("a[data-square-open], a[data-square-back]");
    if (!link || link.target || link.origin !== location.origin) return;

    if (isFeed() && link.hasAttribute("data-square-open")) {
      const card = link.closest("[data-topic-card]");
      if (!card || !window.crypto?.randomUUID) return;
      const token = crypto.randomUUID();
      const position = {
        ...measure(card), url: location.href, account, entry: window.navigation?.currentEntry?.key
      };
      const target = new URL(link.href);
      const before = positions();
      before[token] = position;
      try {
        sessionStorage.setItem(storageKey, JSON.stringify(Object.fromEntries(Object.entries(before).slice(-24))));
      } catch {
        // Native history can still restore this list entry.
      }
      history.scrollRestoration = "manual";
      history.replaceState({...history.state, squareListPosition: position}, "", location.href);
      target.searchParams.set("squareBack", token);
      link.href = target;
      return;
    }

    if (!link.hasAttribute("data-square-back")) return;
    const token = new URL(location.href).searchParams.get("squareBack");
    const position = findPosition(token);
    if (!position) return;
    const target = new URL(position.url);
    target.searchParams.set("squareRestore", token);
    link.href = target;
    const prior = window.navigation?.entries().find(entry =>
      entry.key === position.entry && entry.url === position.url &&
      entry.index < navigation.currentEntry.index);
    if (prior) {
      event.preventDefault();
      navigation.traverseTo(prior.key).committed.catch(() => location.assign(target));
    }
  });

  addEventListener("pagereveal", () => {
    if (isFeed()) restore(arrival());
  });
  addEventListener("pageshow", event => {
    if (!isFeed()) {
      if (event.persisted && document.querySelector(".square-thread")) {
        fetch(location.href, {method: "HEAD", cache: "no-store", redirect: "error"})
          .then(response => { if (!response.ok) location.reload(); })
          .catch(() => {});
      }
      return;
    }
    const position = arrival();
    restore(position);
    // A cached list can contain the counts and filters from before the latest interaction.
    if (event.persisted) document.dispatchEvent(new CustomEvent("square:refresh", {detail: position}));
  });
  document.addEventListener("square:refreshed", event => {
    const card = restore(event.detail);
    if (event.detail?.focus) card?.querySelector("[data-square-like] button")?.focus({preventScroll: true});
  });

  document.addEventListener("submit", async event => {
    const form = event.target;
    if (!window.fetch || !form.matches("[data-square-like], [data-square-reply]") ||
        (form.hasAttribute("data-square-reply") && !window.portalSquareThread)) return;
    event.preventDefault();
    const submitter = event.submitter || form.querySelector('button[type="submit"]');
    if (submitter.disabled) return;
    const params = new URLSearchParams(new FormData(form, submitter));
    const error = form.querySelector("[role=alert]");
    const focus = document.activeElement === submitter;
    error.hidden = true;
    submitter.disabled = true;
    try {
      const response = await fetch(form.action, {
        method: "POST", body: params, headers: {Accept: "application/json"}, redirect: "error"
      });
      if (!response.ok) {
        const messages = {
          400: "请检查内容后重试。回复须包含文字且不超过 1200 字。",
          403: "当前账号没有操作权限，或登录已失效。",
          404: "这条话题或回复已无法访问。",
          409: "话题或回复状态已更新，请刷新后重试。"
        };
        throw new Error(messages[response.status] || "暂时无法保存，请稍后重试。");
      }
      const result = await response.json();
      if (form.hasAttribute("data-square-reply")) {
        await window.portalSquareThread.insert(result.id, form);
        window.portalFeedback.show("回复已发布。");
        return;
      }
      submitter.setAttribute("aria-pressed", String(result.liked));
      submitter.value = String(!result.liked);
      submitter.setAttribute("aria-label", `${result.liked ? "取消点赞" : "点赞"}，总赞数 ${result.count}`);
      submitter.querySelector("[data-like-count]").textContent = result.count;
      const card = submitter.closest("[data-topic-card]");
      const heat = card?.querySelector("[data-square-heat]");
      if (heat) heat.textContent = "热度 " + (result.count * 2 + Number(heat.dataset.replyCount));
      if (card && isFeed()) {
        document.dispatchEvent(new CustomEvent("square:refresh", {detail: {...measure(card), focus, likeButton: submitter}}));
      }
    } catch (failure) {
      const currentError = submitter.form?.querySelector("[role=alert]") || error;
      currentError.textContent = failure instanceof TypeError ? "网络暂时不可用，请重试。" : failure.message;
      currentError.hidden = false;
    } finally {
      submitter.disabled = false;
      if (focus) submitter.focus({preventScroll: true});
    }
  });
})();
