(() => {
  let pending = false;
  document.addEventListener("submit", async event => {
    const form = event.target;
    if (!(form instanceof HTMLFormElement) || !form.closest("[data-event-panel]") ||
        !form.action.endsWith("/signup") || !window.fetch) return;
    event.preventDefault();
    if (pending) return;
    const button = event.submitter || form.querySelector('button[type="submit"]');
    const panel = form.closest("[data-event-panel]");
    const offset = button.getBoundingClientRect().top;
    const focus = document.activeElement === button;
    const body = new FormData(form, button);
    pending = true;
    button.disabled = true;
    try {
      const response = await fetch(form.action, {method: "POST", body, credentials: "same-origin"});
      const target = new URL(response.url);
      if (target.origin !== location.origin ||
          !((response.status === 200 && target.pathname === location.pathname) ||
            (response.status === 409 && target.pathname === new URL(form.action).pathname))) throw new Error();
      const page = new DOMParser().parseFromString(await response.text(), "text/html");
      if (page.documentElement.dataset.appearanceAccount !== document.documentElement.dataset.appearanceAccount) throw new Error();
      const updated = page.querySelector("[data-event-panel]");
      if (!updated) throw new Error();
      panel.replaceWith(updated);
      const next = updated.querySelector('button[type="submit"]') || updated.querySelector('[role="alert"]');
      if (next) {
        window.scrollBy({top: next.getBoundingClientRect().top - offset, behavior: "instant"});
        if (focus && next instanceof HTMLElement) {
          if (!next.matches("button")) next.tabIndex = -1;
          next.focus({preventScroll: true});
        }
      }
      updated.classList.add("event-updated");
      if (response.ok) {
        window.portalFeedback.show(body.get("join") === "true" ? "活动报名已提交。" : "已取消活动报名。");
      }
    } catch {
      let error = panel.querySelector('[role="alert"]');
      if (!error) {
        error = document.createElement("p");
        error.className = "notice error";
        error.setAttribute("role", "alert");
        panel.prepend(error);
      }
      error.textContent = "暂时无法确认操作结果，请刷新页面后查看报名状态。";
      button.disabled = false;
      if (focus) button.focus({preventScroll: true});
    } finally {
      pending = false;
    }
  });
})();
