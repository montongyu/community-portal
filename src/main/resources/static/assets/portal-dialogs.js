(() => {
  const trigger = new WeakMap();
  function open(dialog, source) {
    if (dialog.open) return;
    trigger.set(dialog, source || document.activeElement);
    dialog.showModal();
  }
  document.addEventListener("close", event => {
    const dialog = event.target;
    if (dialog.matches(".portal-dialog")) trigger.get(dialog)?.focus({preventScroll: true});
  }, true);
  document.addEventListener("cancel", event => {
    if (event.target.matches(".portal-dialog") && event.target.querySelector("[data-dialog-close]:disabled")) {
      event.preventDefault();
    }
  }, true);
  document.addEventListener("click", event => {
    const button = event.target.closest("[data-dialog-close]");
    button?.closest("dialog")?.close();
  });
  document.addEventListener("click", event => {
    const opener = event.target.closest("[data-dialog-open]");
    if (!opener) return;
    const dialog = document.getElementById(opener.dataset.dialogOpen);
    if (!dialog) return;
    event.preventDefault();
    open(dialog, opener);
  });
  window.portalDialog = {open};

  const key = "portal-operation-result";
  const account = document.documentElement.dataset.appearanceAccount;
  let toast;
  let timer;
  function show(text, error = false, link) {
    if (!text) return;
    clearTimeout(timer);
    toast?.remove();
    toast = document.createElement("aside");
    toast.className = error ? "portal-toast portal-toast-error" : "portal-toast";
    const message = document.createElement("p");
    message.setAttribute("role", error ? "alert" : "status");
    message.textContent = text;
    toast.append(message);
    if (link) {
      const destination = new URL(link, location.href);
      if (destination.origin === location.origin) {
        const action = document.createElement("a");
        action.href = destination.href;
        action.className = "button quiet";
        action.textContent = "查看订单";
        toast.append(action);
      }
    }
    const close = document.createElement("button");
    close.type = "button";
    close.className = "quiet";
    close.textContent = "关闭";
    close.addEventListener("click", () => toast.remove());
    toast.append(close);
    document.body.append(toast);
    if (!error && !link) {
      timer = setTimeout(() => {
        if (!toast.matches(":hover, :focus-within")) toast.remove();
      }, 6500);
    }
  }

  function remember(href, text, error, link) {
    const url = new URL(href, location.href);
    try {
      sessionStorage.setItem(key, JSON.stringify({
        account, path: url.pathname + url.search, text, error, link
      }));
    } catch {}
  }
  window.portalFeedback = {show, remember};
  addEventListener("pagehide", () => toast?.remove());

  let saved;
  try {
    saved = JSON.parse(sessionStorage.getItem(key) || "null");
    sessionStorage.removeItem(key);
  } catch {}
  const server = [...document.querySelectorAll("[data-operation-result]")];
  if (server.length) {
    const specific = server.filter(item => !item.hasAttribute("data-result-fallback"));
    const error = specific.find(item => item.dataset.operationResult === "error");
    const selected = error ? [error] : specific.length ? specific : server;
    const messages = [...new Set(selected.map(item => item.textContent.trim()))];
    show(messages.join(" "), Boolean(error));
    const url = new URL(location.href);
    for (const item of server) {
      item.hidden = true;
      if (item.dataset.resultParam) url.searchParams.delete(item.dataset.resultParam);
    }
    if (url.href !== location.href) history.replaceState(history.state, "", url.href);
  } else if (saved && saved.account === account && saved.path === location.pathname + location.search) {
    show(saved.text, saved.error, saved.link);
  }

  const confirmation = document.querySelector("[data-operation-confirm]");
  if (!confirmation || !HTMLDialogElement.prototype.showModal) return;
  const confirmed = new WeakSet();
  for (const field of document.querySelectorAll("[data-confirm-field]")) {
    field.hidden = true;
    field.querySelector("input").required = false;
  }

  function impact(form, button) {
    const explicit = button?.dataset.confirmImpact || form.dataset.confirmImpact;
    if (explicit) return explicit;
    const context = form.querySelector("[data-confirm-field]");
    if (context) return context.textContent.trim() + "。";
    if (form.closest('dialog, [role="dialog"]')) return null;
    const path = new URL(form.action).pathname;
    const label = (button?.textContent || button?.value || "").trim();
    if (/\/(?:delete|remove)$/.test(path) || /^(?:确认)?(?:删除|永久删除)/.test(label)) {
      return "继续将删除所选记录。此操作可能无法撤回。";
    }
    if (/\/cancel$/.test(path) || /^(?:确认)?取消(?:订单|预约|活动|报名|计划|任务)/.test(label)) {
      return "继续将取消所选业务，并按当前流程更新对应记录。";
    }
    if (/^(?:确认)?(?:停用|暂停|下架)(?!原因)/.test(label)) {
      return "继续将暂停所选项目的使用或供应，请核对当前业务影响。";
    }
    return null;
  }

  let pending;
  document.addEventListener("submit", event => {
    const form = event.target;
    if (!(form instanceof HTMLFormElement) || form.method !== "post" || confirmed.delete(form)) return;
    const description = impact(form, event.submitter);
    if (!description) return;
    event.preventDefault();
    event.stopImmediatePropagation();
    pending = {form, button: event.submitter};
    confirmation.querySelector("[data-confirm-description]").textContent = description;
    open(confirmation, event.submitter);
    confirmation.querySelector("[data-dialog-close]").focus();
  }, true);

  confirmation.querySelector("[data-confirm-operation]").addEventListener("click", () => {
    if (!pending) return;
    const {form, button} = pending;
    pending = null;
    confirmation.close();
    const check = form.querySelector("[data-confirm-field] input");
    if (check) check.checked = true;
    confirmed.add(form);
    form.requestSubmit(button || undefined);
    confirmed.delete(form);
    if (check) check.checked = false;
  });
  confirmation.addEventListener("close", () => { pending = null; });
})();
