(() => {
  const main = document.querySelector("main[data-workflow-actions]");
  if (!main) return;
  const key = "portal-workflow-feedback";
  const account = document.documentElement.dataset.appearanceAccount;
  const path = location.pathname + location.search;
  const summary = main.querySelector(".workflow-progress");
  const formControls = form => [...form.querySelectorAll("button, input[type=hidden], select")]
    .map(control => [control.name, control instanceof HTMLSelectElement ? "" : control.value, control.disabled,
      control instanceof HTMLSelectElement ? [...control.options].map(option => [option.value,option.disabled]) : null]);
  const availableActions = root => [...root.querySelectorAll('form[method="post"]')]
    .map(form => [form.getAttribute("action"), formControls(form).filter(([name]) => name !== "_csrf")]);
  const signature = root => JSON.stringify([
    root.querySelector(".workflow-facts")?.textContent,
    root.querySelector(".workflow-progress .status")?.textContent,
    availableActions(root)
  ]);
  const html = body => new DOMParser().parseFromString(body, "text/html");
  const destination = href => {
    const url = new URL(href, location.href);
    return url.origin === location.origin ? url : null;
  };

  function feedback(target, text, error, field) {
    const control = field && [...target.querySelectorAll("[name]")].find(item => item.name === field);
    let notice = target.querySelector(target instanceof HTMLFormElement
      ? "[data-workflow-feedback]" : ":scope > [data-workflow-feedback]");
    if (!notice) {
      notice = document.createElement("p");
      notice.dataset.workflowFeedback = "";
      target.prepend(notice);
    }
    notice.className = error ? "notice error" : "notice";
    notice.setAttribute("role", error ? "alert" : "status");
    notice.textContent = text;
    if (!control && notice.parentElement !== target) target.prepend(notice);
    if (control) {
      control.setAttribute("aria-invalid", "true");
      const label = control.closest("label");
      if (label) label.after(notice);
      control.focus();
      control.addEventListener("input", () => control.removeAttribute("aria-invalid"), {once: true});
    }
  }

  function preserveList(url) {
    const back = main.querySelector("a[data-list-back]");
    const context = back ? destination(back.href) :
      (main.hasAttribute("data-workflow-list") ? new URL(location.href) : null);
    if (!context || !context.search) return url;
    if (url.pathname === context.pathname) {
      context.searchParams.forEach((value, key) => { if (!url.searchParams.has(key)) url.searchParams.set(key,value); });
    } else if (url.pathname.startsWith(context.pathname + "/")) {
      url.searchParams.set("returnTo", context.pathname + context.search);
    }
    return url;
  }

  function carry(url, text, error) {
    try {
      sessionStorage.setItem(key, JSON.stringify({
        account, path: url.pathname + url.search, text, error
      }));
    } catch {
      // The underlying submission and navigation still work without storage.
    }
    if (url.pathname + url.search === path) {
      history.replaceState(null, "", url.href);
      location.reload();
    } else {
      location.assign(url.href);
    }
  }

  try {
    const saved = JSON.parse(sessionStorage.getItem(key) || "null");
    sessionStorage.removeItem(key);
    if (saved && saved.account === account && saved.path === path) {
      feedback(summary || main, saved.text, saved.error);
      summary?.scrollIntoView({block: "nearest"});
    }
  } catch {
    // No stored feedback is needed for a fresh visit.
  }

  main.addEventListener("submit", async event => {
    const form = event.target;
    if (event.defaultPrevented || !(form instanceof HTMLFormElement) || form.method !== "post" ||
        form.target || form.hasAttribute("data-pet-message") || !destination(form.action)) return;
    event.preventDefault();
    if (main.dataset.workflowBusy) return;
    const data = new FormData(form, event.submitter);
    const body = form.enctype === "multipart/form-data" ? data : new URLSearchParams(data);
    main.dataset.workflowBusy = "true";
    form.setAttribute("aria-busy", "true");
    event.submitter?.setAttribute("aria-disabled", "true");
    feedback(form, "正在提交…", false);
    try {
      const result = await fetch(form.action, {method: "POST", body, headers: {"X-Workflow-Form": "1"}});
      const href = result.headers.get("X-Workflow-Location") || (result.redirected && result.url);
      if (result.ok && href) {
        const url = destination(href);
        if (url) {
          carry(preserveList(url), "操作已保存。", false);
          return;
        }
      }
      const page = html(await result.text());
      const problem = page.querySelector("[data-workflow-problem]") || page.querySelector("main [role=alert]");
      const message = problem?.textContent.trim() ||
        "当前操作无法继续，请核对填写内容或刷新详情。";
      if (result.status === 403 || result.status === 404) {
        carry(new URL(location.href), message, true);
        return;
      }
      if (result.status === 409) {
        const latest = await fetch(location.href, {cache: "no-store"});
        const latestMain = html(await latest.text()).querySelector("main[data-workflow-actions]");
        if (!latest.ok || !latestMain || signature(latestMain) !== signature(main)) {
          carry(new URL(location.href), message, true);
          return;
        }
      }
      feedback(form, message, true, problem?.dataset.workflowField);
    } catch {
      feedback(form, "暂时无法确认操作结果，请先刷新详情查看最新进度。", true);
    } finally {
      delete main.dataset.workflowBusy;
      form.removeAttribute("aria-busy");
      event.submitter?.removeAttribute("aria-disabled");
    }
  });
})();
