(() => {
  const root = document.documentElement;
  const systemDark = matchMedia("(prefers-color-scheme: dark)");
  const serverTheme = {
    mode: root.dataset.appearanceMode,
    hue: root.hasAttribute("data-appearance-hue") ? Number(root.dataset.appearanceHue) : null,
  };
  let saved = serverTheme;
  let desired = serverTheme;
  let preview = serverTheme;
  let saving = false;

  function apply(theme) {
    preview = theme;
    root.dataset.colorMode = theme.mode === "DARK" || (theme.mode === "SYSTEM" && systemDark.matches)
      ? "dark" : "light";
    root.toggleAttribute("data-custom-hue", theme.hue !== null);
    root.style.setProperty("--theme-hue", theme.hue ?? 220);
  }

  apply(serverTheme);
  systemDark.addEventListener("change", () => apply(preview));

  document.addEventListener("DOMContentLoaded", () => {
    const toggle = document.querySelector("#appearance-toggle");
    const panel = document.querySelector("#appearance-panel");
    const form = document.querySelector("#appearance-form");
    const slider = document.querySelector("#theme-hue");
    const value = document.querySelector("#theme-value");
    const status = form.querySelector("[data-appearance-status]");

    function syncControls() {
      form.elements.mode.value = preview.mode;
      slider.value = preview.hue ?? 220;
      value.textContent = preview.hue === null ? "默认" : `${preview.hue}°`;
      slider.setAttribute("aria-valuetext", preview.hue === null ? "默认色" : `${preview.hue} 度`);
    }

    function openPanel(open, restoreFocus = false) {
      panel.hidden = !open;
      toggle.setAttribute("aria-expanded", String(open));
      if (open) form.querySelector("input:checked").focus();
      else if (restoreFocus) toggle.focus();
    }

    async function save(theme) {
      desired = theme;
      if (saving) return;
      saving = true;
      status.textContent = "正在保存…";
      try {
        while (desired !== saved) {
          const next = desired;
          const body = new URLSearchParams(new FormData(form));
          body.set("mode", next.mode);
          if (next.hue !== null) body.set("hue", next.hue);
          const response = await fetch(form.action, { method: "POST", body, keepalive: true, redirect: "error" });
          if (response.status !== 204) throw new Error("Appearance preference was not saved");
          saved = next;
        }
        status.textContent = "已保存";
      } catch {
        desired = saved;
        apply(saved);
        syncControls();
        status.textContent = "保存失败，已还原。请重试。";
      } finally {
        saving = false;
      }
    }

    syncControls();
    toggle.addEventListener("click", () => openPanel(panel.hidden));
    panel.querySelector("[data-close-appearance]").addEventListener("click", () => openPanel(false, true));
    document.addEventListener("keydown", (event) => {
      if (!panel.hidden && event.key === "Escape") {
        event.preventDefault();
        openPanel(false, true);
      }
    });
    document.addEventListener("click", (event) => {
      if (!panel.hidden && !toggle.parentElement.contains(event.target)) {
        openPanel(false, document.activeElement === document.body || panel.contains(document.activeElement));
      }
    });
    form.addEventListener("submit", (event) => event.preventDefault());
    form.addEventListener("change", (event) => {
      if (event.target.name !== "mode") return;
      apply({ ...preview, mode: event.target.value });
      void save(preview);
    });
    slider.addEventListener("input", () => {
      apply({ ...preview, hue: Number(slider.value) });
      syncControls();
    });
    slider.addEventListener("change", () => void save(preview));
    form.querySelector("[data-reset-appearance]").addEventListener("click", () => {
      apply({ mode: "LIGHT", hue: null });
      syncControls();
      void save(preview);
    });

    const avatarForm = document.querySelector("[data-avatar-form]");
    if (avatarForm) {
      const updateAvatarPreview = () => {
        const choice = avatarForm.querySelector("input:checked").nextElementSibling;
        document.querySelector(".profile-avatar").replaceChildren(choice.querySelector(".account-avatar").cloneNode(true));
      };
      avatarForm.addEventListener("change", updateAvatarPreview);
      avatarForm.querySelector("[data-reset-avatar]").addEventListener("click", () => {
        avatarForm.querySelector('input[value="initial"]').checked = true;
        updateAvatarPreview();
      });
    }

    // A browser may restore the previous document and its old account settings from history.
    window.addEventListener("pageshow", (event) => {
      if (!event.persisted) return;
      const url = new URL(form.action);
      fetch(url, { cache: "no-store" })
        .then((response) => response.ok && !response.redirected ? response.json() : null)
        .then((account) => {
          if (!account || String(account.accountId) !== root.dataset.appearanceAccount) {
            location.reload();
            return;
          }
          if (document.querySelector(".account-link .account-avatar")?.dataset.avatar !== account.avatarId) {
            location.reload();
          } else if (!saving) {
            saved = desired = { mode: account.mode, hue: account.hue };
            apply(saved);
            syncControls();
          }
        })
        .catch(() => {});
    });
  });
})();
