(() => {
  document.addEventListener("DOMContentLoaded", () => {
    const nav = document.querySelector("[data-profile-tabs]");
    if (!nav) return;

    const slider = window.portalTabSlider?.(nav);
    const tabs = [...nav.querySelectorAll("[data-profile-tab]")];
    const panels = [...document.querySelectorAll("[data-profile-panel]")];
    const reduced = matchMedia("(prefers-reduced-motion: reduce)");

    const serializeForm = (form) => {
      const fields = [...form.querySelectorAll("input:not([type=hidden]), select, textarea")];
      return fields
        .map((field) => {
          if (field.type === "file") return String(field.files?.length || 0);
          if (field.type === "checkbox" || field.type === "radio") return field.checked ? "1" : "0";
          return field.value;
        })
        .join("\u0000");
    };

    const dirtySnapshots = new Map();
    for (const form of document.querySelectorAll("[data-dirty-track]")) {
      dirtySnapshots.set(form, serializeForm(form));
    }

    const activePanel = () => panels.find((panel) => !panel.hidden);

    const hasUnsavedChanges = () => {
      const current = activePanel();
      if (!current) return false;
      for (const form of current.querySelectorAll("[data-dirty-track]")) {
        if (dirtySnapshots.get(form) !== serializeForm(form)) return true;
      }
      return false;
    };

    const activateTab = (tabName, pushHistory) => {
      const link = tabs.find((item) => item.dataset.profileTab === tabName) || tabs[0];
      if (!link) return;
      const targetName = link.dataset.profileTab;

      tabs.forEach((item) => {
        if (item === link) item.setAttribute("aria-current", "page");
        else item.removeAttribute("aria-current");
      });
      slider?.select(link);

      panels.forEach((panel) => {
        const show = panel.dataset.profilePanel === targetName;
        panel.hidden = !show;
        if (show && !reduced.matches) {
          panel.classList.remove("page-tab-swap-in");
          void panel.offsetWidth;
          panel.classList.add("page-tab-swap-in");
        }
      });

      if (pushHistory) {
        const url = new URL(link.href, location.href);
        if (url.href !== location.href) {
          history.pushState({ profileTab: targetName }, "", url);
        }
      }
    };

    nav.addEventListener("click", (event) => {
      const link = event.target.closest("[data-profile-tab]");
      if (!link || event.defaultPrevented || event.button || event.ctrlKey || event.metaKey ||
          event.shiftKey || event.altKey) {
        return;
      }
      event.preventDefault();
      const targetTab = link.dataset.profileTab;
      if (link.getAttribute("aria-current") === "page") return;
      if (hasUnsavedChanges() && !window.confirm("当前分组有未保存的修改，切换后不会自动保存。确定切换吗？")) {
        return;
      }
      activateTab(targetTab, true);
    });

    window.addEventListener("popstate", () => {
      const tab = new URL(location.href).searchParams.get("tab") || "basic";
      activateTab(tab, false);
    });

    for (const toggle of document.querySelectorAll("[data-password-toggle]")) {
      toggle.addEventListener("click", () => {
        const input = toggle.closest(".password-field")?.querySelector("input");
        if (!input) return;
        const show = input.type === "password";
        input.type = show ? "text" : "password";
        toggle.textContent = show ? "隐藏" : "显示";
        toggle.setAttribute("aria-pressed", show ? "true" : "false");
      });
    }

    const passwordForm = document.querySelector("[data-password-form]");
    if (passwordForm) {
      const currentInput = passwordForm.elements.currentPassword;
      const newInput = passwordForm.elements.newPassword;
      const confirmInput = passwordForm.elements.confirmPassword;
      const ruleLength = passwordForm.querySelector('[data-pw-rule="length"]');
      const ruleMatch = passwordForm.querySelector('[data-pw-rule="match"]');
      const ruleDifferent = passwordForm.querySelector('[data-pw-rule="different"]');

      const applyRule = (el, state) => {
        if (!el) return;
        el.classList.toggle("is-valid", state === "valid");
        el.classList.toggle("is-invalid", state === "invalid");
      };

      const syncChecklist = () => {
        const cur = currentInput?.value || "";
        const next = newInput?.value || "";
        const confirm = confirmInput?.value || "";

        applyRule(ruleLength, !next ? "idle" : next.length >= 8 ? "valid" : "invalid");
        applyRule(ruleMatch, !next && !confirm ? "idle" : confirm && next === confirm ? "valid" : confirm ? "invalid" : "idle");
        applyRule(ruleDifferent, !next || !cur ? "idle" : next !== cur ? "valid" : "invalid");
      };

      passwordForm.addEventListener("input", syncChecklist);
      syncChecklist();
    }

    const previewHost = document.querySelector("[data-avatar-preview]");
    const avatarForm = document.querySelector("[data-avatar-form]");
    const uploadForm = document.querySelector("[data-avatar-upload]");
    let uploadPreviewUrl = null;

    const showPresetPreview = () => {
      if (!previewHost || !avatarForm) return;
      const checked = avatarForm.querySelector("input:checked");
      const sourceAvatar = checked?.nextElementSibling?.querySelector(".account-avatar");
      if (!sourceAvatar) return;
      previewHost.replaceChildren(sourceAvatar.cloneNode(true));
    };

    if (avatarForm) {
      avatarForm.addEventListener("change", () => {
        showPresetPreview();
      });
      avatarForm.querySelector("[data-reset-avatar]")?.addEventListener("click", () => {
        const initialInput = avatarForm.querySelector('input[value="initial"]');
        if (initialInput) {
          initialInput.checked = true;
          showPresetPreview();
        }
      });
    }

    if (uploadForm && previewHost) {
      const fileInput = uploadForm.elements.image;
      const fallbackHtml = previewHost.innerHTML;
      fileInput?.addEventListener("change", () => {
        if (uploadPreviewUrl) {
          URL.revokeObjectURL(uploadPreviewUrl);
          uploadPreviewUrl = null;
        }
        if (fileInput.files?.length) {
          uploadPreviewUrl = URL.createObjectURL(fileInput.files[0]);
          const wrapper = document.createElement("span");
          wrapper.className = "account-avatar";
          wrapper.dataset.avatar = "upload-preview";
          const img = document.createElement("img");
          img.alt = "所选头像预览";
          img.src = uploadPreviewUrl;
          wrapper.append(img);
          previewHost.replaceChildren(wrapper);
        } else if (avatarForm?.querySelector("input:checked")) {
          showPresetPreview();
        } else {
          previewHost.innerHTML = fallbackHtml;
        }
      });
    }
  });
})();
