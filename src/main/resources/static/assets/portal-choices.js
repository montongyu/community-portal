(() => {
  if (!HTMLElement.prototype.showPopover) return;
  const selector = 'select:not([multiple]):not([size]), input:is([type=date],[type=month],[type=time],[type=datetime-local])';
  let current;
  let serial = 0;

  const reducedMotion = () => window.matchMedia?.("(prefers-reduced-motion: reduce)").matches;

  function button(text, action, style = "button quiet") {
    const node = document.createElement("button");
    node.type = "button";
    node.className = style;
    node.textContent = text;
    node.onclick = event => action(event);
    return node;
  }

  function fieldLabel(field) {
    const label = field.labels?.[0];
    if (!label) return field.getAttribute("aria-label") || field.name;
    const text = label.cloneNode(true);
    text.querySelectorAll("select,input,textarea,button,.portal-choice-feedback").forEach(node => node.remove());
    return text.textContent.trim();
  }

  function pick(field) {
    if (field.hasAttribute("data-native-choice") || field.classList.contains("portal-native-choice") || field.readOnly) return;
    const label = fieldLabel(field);
    const isSelect = field instanceof HTMLSelectElement;
    const panel = document.createElement("div");
    const feedback = document.createElement("span");
    const trigger = button("", event => current === control ? close(true) : open(control, event?.detail === 0), "button quiet portal-choice-trigger");
    const triggerLabel = document.createElement("span");
    trigger.append(triggerLabel);
    panel.className = "portal-choice-panel";
    panel.id = "portal-choice-" + ++serial;
    panel.tabIndex = -1;
    panel.popover = "manual";
    panel.setAttribute("role", "dialog");
    panel.setAttribute("aria-label", label);
    trigger.setAttribute("aria-haspopup", "dialog");
    trigger.setAttribute("aria-controls", panel.id);
    trigger.setAttribute("aria-expanded", "false");
    trigger.setAttribute("aria-describedby", feedback.id = panel.id + "-feedback");
    feedback.className = "portal-choice-feedback";
    feedback.setAttribute("aria-live", "polite");
    feedback.hidden = true;
    field.classList.add("portal-native-choice");
    field.setAttribute("aria-hidden", "true");
    field.tabIndex = -1;
    field.after(trigger, feedback, panel);
    const control = {field, panel, trigger, render: isSelect ? list : calendar};

    function sync() {
      const selected = isSelect ? field.selectedOptions[0] : null;
      const display = isSelect ? (selected?.textContent.trim() || "请选择") :
        (field.value.replace("T", " ") || {date:"选择日期", month:"选择月份", time:"选择时间", "datetime-local":"选择日期和时间"}[field.type]);
      const fullLabel = selected?.getAttribute("aria-label") || display;
      const compactLabel = selected?.dataset.choiceDisplay || display;
      triggerLabel.textContent = compactLabel;
      trigger.setAttribute("aria-label", label + "：" + fullLabel);
      trigger.title = fullLabel === compactLabel ? "" : fullLabel;
      trigger.disabled = field.matches(":disabled");
      trigger.setAttribute("aria-invalid", String(!feedback.hidden && !field.validity.valid));
    }
    function validate() {
      feedback.hidden = field.validity.valid;
      feedback.textContent = field.validationMessage;
      sync();
    }
    function select(value, index) {
      if (index === undefined) field.value = value;
      else field.selectedIndex = index;
      const valid = field.validity.valid;
      close(true);
      validate();
      if (!valid) return;
      field.dispatchEvent(new Event("input", { bubbles: true }));
      field.dispatchEvent(new Event("change", { bubbles: true }));
    }

    function list() {
      const options = document.createElement("div");
      options.className = "portal-choice-options";
      options.setAttribute("aria-label", label);
      options.setAttribute("role", "listbox");
      let idx = 0;
      for (const option of field.options) {
        if (option.hidden) continue;
        const entry = button(option.textContent.trim(), () => select(option.value, option.index));
        entry.disabled = option.disabled || Boolean(option.closest("optgroup")?.disabled) ||
          (field.required && option.value === "");
        entry.setAttribute("role", "option");
        entry.setAttribute("aria-selected", String(option.selected));
        entry.style.setProperty("--choice-idx", String(Math.min(idx++, 8)));
        const fullLabel = option.getAttribute("aria-label");
        if (fullLabel) {
          entry.setAttribute("aria-label", fullLabel);
          if (fullLabel !== entry.textContent) entry.title = fullLabel;
        }
        options.append(entry);
      }
      panel.replaceChildren(options);
    }

    function calendar() {
      const type = field.type;
      const yearOnly = type === "month";
      const hasDate = type !== "time";
      const hasTime = type === "time" || type === "datetime-local";
      const now = new Date();
      const [date, clock] = type === "time" ? ["", field.value] : field.value.split("T");
      const [savedYear, savedMonth, savedDay] = date.split("-").map(Number);
      const [hour, minute, second] = (clock || "09:00").split(":");
      const pad = n => String(n).padStart(2, "0");
      const yearText = n => String(n).padStart(4, "0");
      const today = yearText(now.getFullYear()) + "-" + pad(now.getMonth() + 1) + "-" + pad(now.getDate());
      const base = field.min && today < field.min ? field.min : (field.max && today > field.max ? field.max : "");
      let year = savedYear || Number(base.slice(0, 4)) || now.getFullYear();
      let month = savedMonth || Number(base.slice(5, 7)) || now.getMonth() + 1;
      let chosenDate = date;
      const range = document.createElement("div");
      const picked = document.createElement("output");
      picked.textContent = date;

      function renderDates(focus) {
        const nav = document.createElement("div");
        nav.className = "portal-choice-nav";
        const yearInput = document.createElement("input");
        yearInput.type = "number";
        yearInput.setAttribute("form", panel.id + "-standalone");
        yearInput.min = "1";
        yearInput.max = "9999";
        yearInput.value = year;
        yearInput.setAttribute("aria-label", "年份");
        yearInput.onchange = () => {
          if (yearInput.validity.valid && yearInput.value) year = yearInput.valueAsNumber;
          renderDates("year");
        };
        function move(delta, key) {
          if (yearOnly) year = Math.max(1, Math.min(9999, year + delta));
          else if (month + delta === 0 && year > 1) { year--; month = 12; }
          else if (month + delta === 13 && year < 9999) { year++; month = 1; }
          else month = Math.max(1, Math.min(12, month + delta));
          renderDates(key);
        }
        const previous = button(yearOnly ? "上一年" : "上月", () => move(-1, "previous"));
        const next = button(yearOnly ? "下一年" : "下月", () => move(1, "next"));
        nav.append(previous, yearInput, next);
        const title = document.createElement("div");
        title.className = "portal-choice-caption";
        title.textContent = yearOnly ? "选择月份" : `${year} 年 ${month} 月`;
        const cells = document.createElement("div");
        cells.className = yearOnly ? "portal-choice-months" : "portal-choice-days";
        const cursor = new Date(0);
        cursor.setUTCFullYear(year, month, 0);
        const total = yearOnly ? 12 : cursor.getUTCDate();
        for (let n = 1; n <= total; n++) {
          const value = yearText(year) + (yearOnly ? "-" + pad(n) : "-" + pad(month) + "-" + pad(n));
          const entry = button(yearOnly ? n + "月" : String(n), () => {
            if (!hasTime) select(value);
            else {
              chosenDate = value;
              picked.textContent = value;
              for (const day of cells.children) day.setAttribute("aria-pressed", String(day === entry));
            }
          });
          entry.setAttribute("aria-label", value);
          entry.setAttribute("aria-pressed", String(value === chosenDate));
          entry.disabled = Boolean((field.min && value < field.min.slice(0,value.length)) ||
            (field.max && value > field.max.slice(0,value.length)));
          cells.append(entry);
        }
        range.replaceChildren(nav, title, cells);
        ({previous, next, year: yearInput}[focus])?.focus();
      }

      panel.replaceChildren();
      if (hasDate) {
        renderDates();
        panel.append(range);
      }
      if (hasTime) {
        const row = document.createElement("div");
        row.className = "portal-choice-time";
        function part(name, value, max, fraction = false) {
          const input = document.createElement("input");
          input.type = "number";
          input.min = "0";
          input.max = max;
          input.required = true;
          input.step = fraction ? "0.001" : "1";
          input.value = value;
          input.setAttribute("aria-label", name);
          row.append(input);
          return input;
        }
        const h = part("小时", hour, "23");
        const m = part("分钟", minute, "59");
        const useSeconds = second !== undefined || field.step === "any" ||
          (field.step && Number(field.step) % 60 !== 0) || [field.min,field.max].some(s => /:\d\d:/.test(s));
        const s = useSeconds ? part("秒", second || "0", "59.999", true) : null;
        if (hasDate) panel.append(picked);
        panel.append(row, button("确定", () => {
          if (![h,m,...(s ? [s] : [])].every(input => input.reportValidity())) return;
          if (hasDate && !chosenDate) {
            picked.textContent = "请先选择日期";
            return;
          }
          const stamp = pad(h.valueAsNumber) + ":" + pad(m.valueAsNumber) +
            (s ? ":" + pad(Math.floor(s.valueAsNumber)) + (s.value.includes(".") ? "." + s.value.split(".")[1] : "") : "");
          select(hasDate ? chosenDate + "T" + stamp : stamp);
        }, "button"));
        // These inline fields are part of a picker, not additional form constraints.
        row.querySelectorAll("input").forEach(input => {
          input.setAttribute("form", panel.id + "-standalone");
          input.addEventListener("keydown", event => {
            if (event.key === "Enter") { event.preventDefault(); panel.querySelector("button.button:not(.quiet)").click(); }
          });
        });
      }
      if (!field.required) panel.append(button("清除", () => select("")));
    }
    sync();
    field.addEventListener("portal-choice-sync", sync);
    field.addEventListener("input", sync);
    field.addEventListener("change", () => {
      if (field.validity.valid) feedback.hidden = true;
      sync();
    });
    field.addEventListener("invalid", event => {
      event.preventDefault();
      validate();
      const first = field.form?.querySelector(":invalid");
      if (!first || first === field) trigger.focus();
    });
    field.form?.addEventListener("reset", () => setTimeout(() => { feedback.hidden = true; sync(); }));
    new MutationObserver(sync).observe(field, {attributes: true, subtree: isSelect, childList: isSelect, characterData: isSelect});
    const fieldset = field.closest("fieldset");
    if (fieldset) {
      new MutationObserver(sync).observe(fieldset, {attributes: true, attributeFilter: ["disabled"]});
    }
    const hostDialog = field.closest("dialog");
    if (hostDialog) {
      hostDialog.addEventListener("close", () => {
        if (current === control) close(false);
      });
    }
  }

  function hideNow(panel) {
    clearTimeout(panel._closeTimer);
    panel._closeTimer = undefined;
    panel.classList.remove("is-closing");
    if (panel.matches(":popover-open")) panel.hidePopover();
  }

  function close(focus) {
    if (!current) return;
    const closing = current;
    const {trigger, panel} = closing;
    current = undefined;
    trigger.setAttribute("aria-expanded", "false");
    if (reducedMotion() || !panel.matches(":popover-open")) {
      hideNow(panel);
    } else {
      clearTimeout(panel._closeTimer);
      panel.classList.add("is-closing");
      panel._closeTimer = setTimeout(() => {
        if (current !== closing) hideNow(panel);
      }, 130);
    }
    if (focus) trigger.focus({preventScroll: true});
  }

  function position() {
    if (!current) return;
    const { trigger, panel } = current;
    const rect = trigger.getBoundingClientRect();
    const width = Math.min(Math.max(rect.width, 254), document.documentElement.clientWidth - 20);
    panel.style.width = width + "px";
    panel.style.left = Math.min(Math.max(rect.left,10), document.documentElement.clientWidth - width - 10) + "px";
    const available = innerHeight - rect.bottom;
    const above = available < 260 && rect.top > available;
    panel.dataset.placement = above ? "above" : "below";
    panel.style.maxHeight = Math.max(100, (above ? rect.top : available) - 10) + "px";
    panel.style.top = Math.max(5, above ? rect.top - panel.offsetHeight - 4 : rect.bottom + 4) + "px";
  }

  function open(control, focusOption = false) {
    close(false);
    current = control;
    const {panel, trigger, render} = control;
    hideNow(panel);
    render();
    panel.showPopover();
    trigger.setAttribute("aria-expanded", "true");
    position();
    if (focusOption) {
      (panel.querySelector('[aria-selected="true"]:not(:disabled), [aria-pressed="true"]:not(:disabled)') ||
        panel.querySelector("button:not(:disabled), input"))?.focus({preventScroll: true});
    } else {
      panel.focus({preventScroll: true});
    }
  }

  document.addEventListener("pointerdown", event => {
    if (current && !current.panel.contains(event.target) && !current.trigger.contains(event.target)) close(false);
  });
  document.addEventListener("keydown", event => {
    if (!current) return;
    if (event.key === "Escape") {
      event.preventDefault();
      event.stopImmediatePropagation();
      close(true);
    } else if (event.key === "Tab" && current.panel.contains(document.activeElement)) {
      const focusable = [...current.panel.querySelectorAll("button:not(:disabled), input")];
      const edge = event.shiftKey ? focusable[0] : focusable.at(-1);
      if (document.activeElement === edge) { event.preventDefault(); close(true); }
    } else if (["ArrowDown","ArrowUp","Home","End"].includes(event.key) && current.panel.querySelector('[role="listbox"]')) {
      const choices = [...current.panel.querySelectorAll('[role="option"]:not(:disabled)')];
      const index = choices.indexOf(document.activeElement);
      const next = {ArrowDown: index + 1, ArrowUp: index - 1, Home: 0, End: choices.length - 1}[event.key];
      if (choices.length) {
        event.preventDefault();
        choices[(next + choices.length) % choices.length].focus();
      }
    }
  }, true);
  addEventListener("resize", position);
  addEventListener("scroll", position, true);
  window.addEventListener("pagehide", () => close(false));
  document.querySelectorAll(selector).forEach(pick);
  new MutationObserver(records => {
    if (current && !current.field.isConnected) close(false);
    for (const record of records) for (const node of record.addedNodes) {
      if (!(node instanceof Element)) continue;
      if (node.matches(selector)) pick(node);
      node.querySelectorAll(selector).forEach(pick);
    }
  }).observe(document.body, {childList: true, subtree: true});
})();
