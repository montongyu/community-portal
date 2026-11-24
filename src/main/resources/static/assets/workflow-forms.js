(() => {
  const main = document.querySelector("main[data-workflow-actions]");
  if (!main) return;
  const formControls = form => [...form.querySelectorAll("button, input[type=hidden], select")]
    .map(control => [control.name, control instanceof HTMLSelectElement ? "" : control.value, control.disabled,
      control instanceof HTMLSelectElement ? [...control.options].map(option => [option.value,option.disabled]) : null]);
  const availableActions = root => [...root.querySelectorAll('form[method="post"]')]
    .map(form => JSON.stringify([form.getAttribute("action"),
      formControls(form).filter(([name]) => name !== "_csrf")])).sort();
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

  const primary = main.querySelector("[data-workflow-primary]");
  if (primary?.hash && primary.pathname === location.pathname) {
    const target = document.getElementById(primary.hash.slice(1));
    const direct = target?.matches("form[data-workflow-direct]") ? target :
      target?.querySelector("form[data-workflow-direct]");
    const submitter = direct?.querySelector('button[type="submit"]');
    if (submitter) {
      const caption = primary.textContent.trim().replace(/^前往/, "");
      if (direct.hasAttribute("data-workflow-direct-mirror") && direct.id) {
        const button = submitter.cloneNode(true);
        button.textContent = caption;
        button.setAttribute("form", direct.id);
        primary.replaceWith(button);
      } else {
        submitter.textContent = caption;
        primary.replaceWith(direct);
      }
    } else if (target) {
      primary.addEventListener("click", () => {
        for (let node = target; node; node = node.parentElement) {
          if (node instanceof HTMLDetailsElement) node.open = true;
        }
        const field = target.querySelector('textarea, input:not([type="hidden"]), select');
        if (field && !field.closest("[hidden]")) requestAnimationFrame(() => field.focus({preventScroll: true}));
      });
    }
  }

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
    window.portalFeedback.remember(url.href, text, error);
    if (url.pathname + url.search === location.pathname + location.search) {
      history.replaceState(null, "", url.href);
      location.reload();
    } else {
      location.assign(url.href);
    }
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
    form.querySelector("[data-workflow-feedback]")?.remove();
    try {
      const result = await fetch(form.action, {method: "POST", body, headers: {"X-Workflow-Form": "1"}});
      const href = result.headers.get("X-Workflow-Location") || (result.redirected && result.url);
      if (result.ok && href) {
        const url = destination(href);
        if (url) {
          main.querySelector("[data-pet-tabs]")?.dispatchEvent(new CustomEvent("workflow:destination", {detail: url}));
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
      const field = problem?.dataset.workflowField || [...form.querySelectorAll("label")]
        .map(label => label.control ? [label.firstChild?.textContent?.trim(), label.control.name] : [])
        .find(([name]) => name && (message.startsWith("请填写" + name) || message.startsWith(name + "内容无效")))?.[1];
      if (field) feedback(form, message, true, field);
      else if (form.closest("[data-pet-panel]")) feedback(form, message, true);
      else window.portalFeedback.show(message, true);
    } catch {
      const message = "暂时无法确认操作结果，请先刷新详情查看最新进度。";
      window.portalFeedback.show(message, true);
    } finally {
      delete main.dataset.workflowBusy;
      form.removeAttribute("aria-busy");
      event.submitter?.removeAttribute("aria-disabled");
    }
  });
})();
