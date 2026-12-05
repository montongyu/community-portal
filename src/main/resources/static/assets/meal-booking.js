(() => {
  const reduced = window.matchMedia?.("(prefers-reduced-motion: reduce)");
  let switchController;
  let activeMenu;

  function applyCardStagger(menu) {
    const cards = menu?.querySelectorAll(".meal-menu-grid > .meal-menu-card") || [];
    cards.forEach((card, index) => {
      card.style.setProperty("--stagger", String(Math.min(index, 7)));
    });
  }

  function bindMealMenu(menu) {
    if (!menu) return;
    activeMenu = menu;
    applyCardStagger(menu);

    const context = menu.querySelector("[data-meal-context]");
    const money = amount => "¥" + Number(amount).toFixed(2);
    const amountText = (price, quantity) => money(price) + "／份 · 合计 " + money(price * quantity);
    const details = menu.querySelector("[data-dish-dialog]");
    const booking = menu.querySelector("[data-meal-dialog]");

    async function switchContext(targetUrl, push = true) {
      switchController?.abort();
      const controller = new AbortController();
      switchController = controller;
      menu.classList.remove("is-swapped");
      menu.classList.add("is-switching");
      menu.setAttribute("aria-busy", "true");
      try {
        const response = await fetch(targetUrl, { signal: controller.signal, cache: "no-store" });
        if (!response.ok || response.redirected) throw new Error("Reload required");
        const page = new DOMParser().parseFromString(await response.text(), "text/html");
        const nextMenu = page.querySelector("[data-meal-menu]");
        if (!nextMenu) throw new Error("Missing menu fragment");
        if (controller.signal.aborted) return;

        nextMenu.querySelectorAll("script").forEach(node => node.remove());
        const swap = () => {
          menu.replaceChildren(...nextMenu.childNodes);
          menu.classList.remove("is-switching");
          menu.removeAttribute("aria-busy");
          void menu.offsetWidth;
          menu.classList.add("is-swapped");
          if (push && targetUrl.href !== location.href) {
            history.pushState({ mealMenuUrl: targetUrl.href }, "", targetUrl);
          }
          document.title = page.title;
          bindMealMenu(menu);
        };

        if (!reduced?.matches && "startViewTransition" in document && false) {
          swap();
        } else {
          swap();
        }
      } catch (err) {
        if (controller.signal.aborted) return;
        menu.classList.remove("is-switching");
        menu.removeAttribute("aria-busy");
        if (push) location.assign(targetUrl);
        else location.reload();
      } finally {
        if (switchController === controller) {
          switchController = undefined;
        }
      }
    }

    menu._switchContext = switchContext;

    context?.addEventListener("submit", event => {
      event.preventDefault();
      const url = new URL(context.action, location.href);
      url.search = new URLSearchParams(new FormData(context));
      void switchContext(url, true);
    });

    context?.addEventListener("change", event => {
      if (event.target.matches("[data-restaurant-switch]")) {
        context.elements.namedItem("slotId")?.setAttribute("disabled", "");
      }
      const url = new URL(context.action, location.href);
      url.search = new URLSearchParams(new FormData(context));
      void switchContext(url, true);
    });

    function bindCards(grid) {
      for (const card of grid?.querySelectorAll("[data-dish]") || []) {
        const variant = card.querySelector("[data-card-variant]");
        const quantity = card.querySelector("[data-card-quantity]");
        const button = card.querySelector("[data-book-dish]");
        const update = () => {
          const valid = quantity.checkValidity() && !!quantity.value;
          button.disabled = !valid;
          card.querySelector("[data-card-price]").textContent = valid
            ? amountText(variant.selectedOptions[0].dataset.price, Number(quantity.value)) : "请输入有效份数";
          for (const step of card.querySelectorAll("[data-step]")) {
            step.disabled = step.dataset.step === "-1"
              ? Number(quantity.value) <= 1 : Number(quantity.value) >= Number(quantity.max);
          }
        };
        for (const trigger of card.querySelectorAll("[data-dish-details]")) {
          trigger.addEventListener("click", () => {
            details.querySelector("[data-dish-dialog-content]").replaceChildren(
              card.querySelector("[data-dish-content]").content.cloneNode(true));
            window.portalDialog.open(details, trigger);
          });
        }
        if (!variant) continue;
        card.addEventListener("input", update);
        card.addEventListener("change", update);
        for (const step of card.querySelectorAll("[data-step]")) {
          step.addEventListener("click", () => {
            if (step.dataset.step === "-1") quantity.stepDown();
            else quantity.stepUp();
            update();
          });
        }
        button.addEventListener("click", () => {
          if (booking && quantity.reportValidity()) openBooking(card, button, variant, quantity);
        });
        update();
      }
    }
    bindCards(menu.querySelector(".meal-menu-grid"));
    if (!booking) return;

    const form = booking.querySelector("[data-meal-review]");
    const reserve = booking.querySelector("[data-meal-confirm]");
    const fields = form.querySelector("[data-booking-fields]");
    const error = booking.querySelector("[data-booking-error]");
    const retry = booking.querySelector("[data-booking-refresh]");
    const times = form.querySelector("[data-booking-times]");
    const slot = form.elements.slotId;
    const variant = form.elements.variantId;
    const quantity = form.elements.quantity;
    const address = form.elements.deliveryAddress;
    const mode = form.elements.mode;
    const button = form.querySelector("[data-review-submit]");
    const close = booking.querySelector("[data-dialog-close]");
    const syncChoice = el => el?.dispatchEvent(new Event("portal-choice-sync"));
    let dish;
    let loading = false;
    let busy = false;
    let supply;
    let refresh;
    let pendingToken;

    function showError(message, field) {
      error.textContent = message || "";
      error.hidden = !message;
      if (message && field) {
        const el = form.elements.namedItem(field);
        const focusTarget = el?.nextElementSibling?.classList?.contains("portal-choice-trigger")
          ? el.nextElementSibling : el;
        focusTarget?.focus();
      }
    }

    function render() {
      const delivery = mode.value === "DELIVERY";
      const selectedSlot = slot.selectedOptions[0];
      const timing = supply ? supply.timing : selectedSlot?.dataset.timing;
      const selectedVariant = variant.selectedOptions[0];
      const unit = selectedVariant?.dataset.price;
      const valid = supply?.maximum > 0 && !supply.unavailable && !!timing && unit !== undefined
        && Number(quantity.value) > 0 && quantity.checkValidity();
      address.disabled = !delivery;
      address.required = delivery;
      address.closest("label").hidden = !delivery;
      form.querySelector("[data-booking-similar]").hidden = !supply?.similarBooking;
      form.elements.bookingKind.value = timing ? (delivery ? "DELIVERY_" : "PICKUP_") + timing : "";
      const display = {
        spec: [selectedVariant?.textContent, quantity.value && quantity.value + " 份"].filter(Boolean).join(" · "),
        mode: timing ? (timing === "IMMEDIATE" ? "立即" : "预约") + (delivery ? "配送" : "取餐")
          : (delivery ? "配送" : "取餐"),
        time: supply?.time || selectedSlot?.dataset.time || "请选择可订时段",
        address: (delivery ? address.value : supply?.pickupAddress || booking.dataset.pickup) || "请填写配送地址",
        contact: [form.elements.contactName.value, form.elements.contactPhone.value].filter(Boolean).join(" · "),
        price: unit !== undefined && Number(quantity.value) > 0 ? amountText(unit, Number(quantity.value)) : "",
        stock: loading ? "正在更新供应信息…" : supply?.unavailable
          || (supply?.remaining != null ? "本时段余 " + supply.remaining + " 份"
            : supply ? "每单最多可订 " + supply.maximum + " 份" : "")
      };
      for (const [key, value] of Object.entries(display)) {
        form.querySelector("[data-booking-" + key + "]").textContent = value;
      }
      fields.disabled = busy || !!pendingToken;
      close.disabled = busy || !!pendingToken;
      button.disabled = busy || (pendingToken ? false : loading || !valid);
      button.textContent = pendingToken ? "重试提交预约" : "提交预约";
      form.setAttribute("aria-busy", String(busy || loading));
    }

    async function responseData(response, fallback) {
      if (response.ok && !response.redirected && response.headers.get("content-type")?.includes("application/json")) {
        return response.json();
      }
      const page = new DOMParser().parseFromString(await response.text(), "text/html");
      const problem = page.querySelector("[data-workflow-problem]");
      const message = response.redirected ? "登录已失效，请重新登录后查看助餐订单。" : problem?.textContent.trim();
      const failure = new Error(message || fallback);
      failure.field = problem?.dataset.workflowField;
      failure.status = response.redirected ? 401 : response.status;
      throw failure;
    }

    async function syncMenu(signal) {
      const params = new URLSearchParams(new FormData(context));
      params.set("slotId", slot.value);
      const url = new URL(context.action);
      url.search = params;
      const response = await fetch(url, {signal, cache: "no-store"});
      if (!response.ok || response.redirected) throw new Error("菜单未能同步，请重试。");
      const page = new DOMParser().parseFromString(await response.text(), "text/html");
      const grid = page.querySelector(".meal-menu-grid");
      if (!grid) throw new Error("菜单未能同步，请重试。");
      if (signal.aborted) return;
      menu.querySelector(".meal-menu-grid").replaceWith(grid);
      applyCardStagger(menu);
      bindCards(grid);
      const currentNotice = menu.querySelector("[data-menu-availability]");
      const nextNotice = page.querySelector("[data-menu-availability]");
      if (currentNotice && nextNotice) currentNotice.replaceWith(nextNotice);
      else if (nextNotice) context.insertAdjacentElement("afterend", nextNotice);
      else currentNotice?.remove();
      const menuSlot = context.elements.slotId;
      menuSlot.replaceChildren(...page.querySelector("[data-meal-context] select[name=slotId]").options);
      menuSlot.value = slot.value;
      menuSlot.dispatchEvent(new Event("input"));
      syncChoice(menuSlot);
      const modalSlot = page.querySelector("[data-meal-review] select[name=slotId]");
      if (modalSlot?.querySelector('option[value="' + slot.value + '"]')) {
        const selected = slot.value;
        slot.replaceChildren(...modalSlot.options);
        slot.value = selected;
        syncChoice(slot);
      }
      history.replaceState(history.state, "", url);
    }

    async function updateOptions(wantedVariant, {sync = false, notice = ""} = {}) {
      refresh?.abort();
      const controller = new AbortController();
      refresh = controller;
      supply = undefined;
      loading = true;
      retry.hidden = true;
      showError(notice);
      render();
      const url = new URL(booking.dataset.optionsUrl, location.href);
      url.searchParams.set("slotId", slot.value);
      url.searchParams.set("dishId", dish);
      url.searchParams.set("dinerId", form.elements.itemId.value);
      try {
        const response = await fetch(url, {signal: controller.signal, cache: "no-store"});
        const data = await responseData(response, "无法获取该时段的供应信息，请重试。");
        if (controller.signal.aborted) return;
        if (sync) await syncMenu(controller.signal);
        if (controller.signal.aborted) return;
        supply = data;
        slot.selectedOptions[0].dataset.time = data.time;
        slot.selectedOptions[0].dataset.timing = data.timing || "";
        slot.selectedOptions[0].textContent = data.time + " · "
          + (data.timing === "IMMEDIATE" ? "供餐中" : data.timing === "SCHEDULED" ? "可预约" : "不可预约");
        const choices = data.options.filter(entry => entry.available);
        const options = choices.map(entry => {
          const option = new Option(entry.label, entry.id);
          option.dataset.price = entry.price;
          return option;
        });
        const preserved = options.some(option => option.value === wantedVariant);
        if (!preserved && options.length > 1) options.unshift(new Option("请选择规格", ""));
        const previousPrice = variant.selectedOptions[0]?.dataset.price;
        variant.replaceChildren(...options);
        variant.value = preserved ? wantedVariant : options[0]?.value || "";
        variant.closest("label").hidden = options.length <= 1;
        syncChoice(slot);
        syncChoice(variant);
        quantity.max = Math.max(1, data.maximum);
        const changedPrice = preserved && previousPrice !== undefined
          && Number(previousPrice) !== Number(variant.selectedOptions[0]?.dataset.price);
        showError(data.unavailable || (!choices.length && "所选时段没有可订规格。")
          || (Number(quantity.value) > data.maximum && "所选时段最多可订 " + data.maximum + " 份，请调整购买份数。")
          || notice || (changedPrice && "该时段价格已更新，请核对摘要。"));
      } catch (failure) {
        if (!controller.signal.aborted) {
          retry.hidden = false;
          showError(failure.message || "暂时无法读取供应信息。");
        }
      } finally {
        if (!controller.signal.aborted) {
          loading = false;
          render();
        }
      }
    }

    function openBooking(card, trigger, initialVariant, initialQuantity) {
      dish = card.dataset.dish;
      pendingToken = undefined;
      form.reset();
      times.open = false;
      slot.value = context.elements.slotId.value;
      variant.replaceChildren(...Array.from(initialVariant.options, entry => entry.cloneNode(true)));
      variant.value = initialVariant.value;
      variant.closest("label").hidden = variant.length <= 1;
      syncChoice(mode);
      syncChoice(slot);
      syncChoice(variant);
      quantity.value = initialQuantity.value;
      quantity.max = initialQuantity.max;
      form.querySelector("[data-booking-dish]").textContent = card.dataset.dishName;
      updateOptions(variant.value);
      window.portalDialog.open(booking, trigger);
    }

    slot.addEventListener("change", () => updateOptions(variant.value, {sync: true}));
    retry.addEventListener("click", () => updateOptions(variant.value, {sync: true}));
    form.addEventListener("input", render);
    form.addEventListener("change", render);
    booking.addEventListener("close", () => {
      refresh?.abort();
      if (!menu.contains(document.activeElement)) context.elements.slotId?.focus();
    });
    booking.addEventListener("cancel", event => {
      if (busy || pendingToken) event.preventDefault();
    });

    async function send(target, body) {
      return responseData(await fetch(target.action, {method: "POST", body}),
        "暂时无法确认操作结果，请重试。");
    }

    form.addEventListener("submit", async event => {
      event.preventDefault();
      if (busy || (!pendingToken && (loading || !supply))) return;
      const request = new URLSearchParams(new FormData(form));
      const consent = {
        variant: variant.value, quantity: Number(quantity.value),
        price: Number(variant.selectedOptions[0]?.dataset.price), time: supply?.time,
        address: mode.value === "DELIVERY" ? address.value.trim() : supply?.pickupAddress
      };
      showError();
      busy = true;
      render();
      try {
        if (!pendingToken) {
          const quote = await send(form, request);
          if (quote.time !== consent.time || quote.address !== consent.address || String(quote.line.variantId) !== consent.variant
            || Number(quote.line.unitPrice) !== consent.price || quote.line.quantity !== consent.quantity) {
            await updateOptions(consent.variant, {sync: true, notice: "预约条件已变化。请核对更新后的摘要，再提交预约。"});
            return;
          }
          pendingToken = quote.token;
        }
        const body = new URLSearchParams(new FormData(reserve));
        body.set("token", pendingToken);
        const result = await send(reserve, body);
        window.portalFeedback.remember(location.href, "预约 #" + result.id + " 已提交。", false, result.orderPath);
        pendingToken = undefined;
        booking.close();
        location.reload();
      } catch (failure) {
        if (failure.status >= 400 && failure.status < 500) {
          pendingToken = undefined;
          if (failure.status === 409 || failure.status === 400) {
            await updateOptions(consent.variant, {sync: true, notice: failure.message});
          } else showError(failure.message, failure.field);
        } else {
          showError(pendingToken
            ? "暂未收到提交结果。请用同一笔预约重试，避免重复下单。" : failure.message);
        }
      } finally {
        busy = false;
        render();
      }
    });
  }

  const initialMenu = document.querySelector("[data-meal-menu]");
  if (!initialMenu) return;
  bindMealMenu(initialMenu);

  window.addEventListener("popstate", () => {
    if (activeMenu?.isConnected && activeMenu._switchContext) {
      void activeMenu._switchContext(new URL(location.href), false);
    }
  });
})();
