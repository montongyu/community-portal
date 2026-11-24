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
    const form = document.querySelector("#appearance-form");
    const controls = [...form.querySelectorAll("[data-appearance-toggle]")].map(button => ({
      button,
      panel: document.getElementById(button.getAttribute("aria-controls")),
    }));
    const slider = document.querySelector("#theme-hue");
    const value = document.querySelector("#theme-value");
    let opened;

    function syncControls() {
      form.elements.mode.value = preview.mode;
      form.querySelectorAll("[data-mode-icon]").forEach(icon => {
        icon.hidden = icon.dataset.modeIcon !== preview.mode;
      });
      slider.value = preview.hue ?? 220;
      value.textContent = preview.hue === null ? "默认" : `${preview.hue}°`;
      slider.setAttribute("aria-valuetext", preview.hue === null ? "默认色" : `${preview.hue} 度`);
    }

    function closePanel(restoreFocus = false) {
      if (!opened) return;
      opened.panel.hidden = true;
      opened.button.setAttribute("aria-expanded", "false");
      if (restoreFocus) opened.button.focus();
      opened = undefined;
    }

    function setStatus(message) {
      form.querySelectorAll("[data-appearance-status]").forEach(status => {
        status.textContent = message;
      });
    }

    async function save(theme) {
      desired = theme;
      if (saving) return;
      saving = true;
      setStatus("正在保存…");
      try {
        while (desired !== saved) {
          const next = desired;
          const body = new URLSearchParams(new FormData(form));
          body.set("mode", next.mode);
          if (next.hue !== null) body.set("hue", next.hue);
          else body.delete("hue");
          const response = await fetch(form.action, { method: "POST", body, keepalive: true, redirect: "error" });
          if (response.status !== 204) throw new Error("Appearance preference was not saved");
          saved = next;
        }
        setStatus("已保存");
      } catch {
        desired = saved;
        apply(saved);
        syncControls();
        setStatus("保存失败，已还原。请重试。");
      } finally {
        saving = false;
      }
    }

    syncControls();
    controls.forEach(control => {
      control.button.addEventListener("click", () => {
        const wasOpen = opened === control;
        closePanel(wasOpen);
        if (wasOpen) return;
        opened = control;
        control.panel.hidden = false;
        control.button.setAttribute("aria-expanded", "true");
        control.panel.querySelector("input:checked, input[type=range]").focus();
      });
      control.panel.querySelector("[data-close-appearance]").addEventListener("click", () => closePanel(true));
    });
    document.addEventListener("keydown", (event) => {
      if (opened && event.key === "Escape") {
        event.preventDefault();
        closePanel(true);
      }
    });
    document.addEventListener("click", (event) => {
      if (opened && !form.contains(event.target)) {
        closePanel(document.activeElement === document.body || opened.panel.contains(document.activeElement));
      }
    });
    form.addEventListener("submit", (event) => event.preventDefault());
    form.addEventListener("change", (event) => {
      if (event.target.name !== "mode") return;
      apply({ ...preview, mode: event.target.value });
      syncControls();
      void save(preview);
    });
    slider.addEventListener("input", () => {
      apply({ ...preview, hue: Number(slider.value) });
      syncControls();
    });
    slider.addEventListener("change", () => void save(preview));
    form.querySelector("[data-reset-appearance]").addEventListener("click", () => {
      apply({ ...preview, hue: null });
      syncControls();
      void save(preview);
    });

    const avatarForm = document.querySelector("[data-avatar-form]");
    if (avatarForm) {
      const updateAvatarPreview = () => {
        const choice = avatarForm.querySelector("input:checked").nextElementSibling;
        document.querySelector(".profile-avatar .account-avatar")
          .replaceWith(choice.querySelector(".account-avatar").cloneNode(true));
      };
      avatarForm.addEventListener("change", updateAvatarPreview);
      avatarForm.querySelector("[data-reset-avatar]").addEventListener("click", () => {
        avatarForm.querySelector('input[value="initial"]').checked = true;
        updateAvatarPreview();
      });
    }
    const upload = document.querySelector("[data-avatar-upload]");
    if (upload) {
      const input = upload.elements.image;
      const preview = upload.querySelector(".upload-preview");
      const image = preview.querySelector("img");
      let previewUrl;
      input.addEventListener("change", () => {
        if (previewUrl) URL.revokeObjectURL(previewUrl);
        preview.hidden = !input.files.length;
        if (input.files.length) {
          previewUrl = URL.createObjectURL(input.files[0]);
          image.src = previewUrl;
        } else {
          image.removeAttribute("src");
        }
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
          if (account.displayName !== root.dataset.appearanceName ||
              document.querySelector(".account-link .account-avatar")?.dataset.avatar !== account.avatarId) {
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
