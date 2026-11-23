(() => {
  document.addEventListener("submit", async event => {
    const form = event.target;
    if (!(form instanceof HTMLFormElement) || !form.matches("[data-pet-message]") || !window.fetch) return;
    event.preventDefault();
    const button = event.submitter || form.querySelector('button[type="submit"]');
    if (button.disabled) return;
    const thread = form.closest("[data-pet-thread]");
    const offset = button.getBoundingClientRect().top;
    const focused = document.activeElement === button;
    const error = form.querySelector('[role="alert"]');
    const body = new FormData(form, button);
    button.disabled = true;
    error.hidden = true;
    try {
      const response = await fetch(form.action, {method: "POST", body, credentials: "same-origin"});
      const target = new URL(response.url);
      if (!response.ok || target.origin !== location.origin || target.pathname !== location.pathname) throw new Error();
      const page = new DOMParser().parseFromString(await response.text(), "text/html");
      if (page.documentElement.dataset.appearanceAccount !== document.documentElement.dataset.appearanceAccount) throw new Error();
      const next = page.querySelector(`[data-pet-thread="${CSS.escape(thread.dataset.petThread)}"] [data-pet-messages]`);
      if (!next) throw new Error();
      thread.querySelector("[data-pet-messages]").replaceWith(next);
      form.elements.note.value = "";
      window.scrollBy({top: button.getBoundingClientRect().top - offset, behavior: "instant"});
      button.disabled = false;
      if (focused) button.focus({preventScroll: true});
      next.classList.add("event-updated");
      window.portalFeedback.show("消息已发送。");
    } catch {
      error.textContent = "暂时无法确认发送结果，请刷新任务查看；输入内容已保留。";
      error.hidden = false;
    } finally {
      button.disabled = false;
    }
  });
})();
