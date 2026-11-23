(() => {
  const menu = document.querySelector("[data-meal-menu]");
  if (!menu) return;
  const context = menu.querySelector("[data-meal-context]");
  context?.addEventListener("change", event => {
    if (event.target.matches("[data-restaurant-switch]")) {
      context.elements.namedItem("slotId")?.setAttribute("disabled", "");
    }
    context.requestSubmit();
  });

  const money = amount => "¥" + Number(amount).toFixed(2);
  const quantityText = (price, quantity) => money(price) + "／份 · 合计 " + money(price * quantity);
  const details = menu.querySelector("[data-dish-dialog]");
  const booking = menu.querySelector("[data-meal-dialog]");
  for (const card of menu.querySelectorAll("[data-dish]")) {
    const variant = card.querySelector("[data-card-variant]");
    const quantity = card.querySelector("[data-card-quantity]");
    const update = () => {
      if (!variant) return;
      const valid = quantity.checkValidity() && !!quantity.value;
      card.querySelector("[data-book-dish]").disabled = !valid;
      card.querySelector("[data-card-price]").textContent = valid
        ? quantityText(variant.selectedOptions[0].dataset.price, Number(quantity.value)) : "请输入有效份数";
      for (const step of card.querySelectorAll("[data-step]")) {
        step.disabled = step.dataset.step === "-1"
          ? Number(quantity.value) <= 1 : Number(quantity.value) >= Number(quantity.max);
      }
    };
    for (const button of card.querySelectorAll("[data-dish-details]")) {
      button.addEventListener("click", () => {
        details.querySelector("[data-dish-dialog-content]").replaceChildren(
          card.querySelector("[data-dish-content]").content.cloneNode(true));
        window.portalDialog.open(details, button);
      });
    }
    card.addEventListener("input", update);
    card.addEventListener("change", update);
    for (const step of card.querySelectorAll("[data-step]")) {
      step.addEventListener("click", () => {
        if (step.dataset.step === "-1") quantity.stepDown();
        else quantity.stepUp();
        update();
      });
    }
    card.querySelector("[data-book-dish]").addEventListener("click", event => {
      if (booking && variant && quantity.reportValidity()) openBooking(card, event.currentTarget, variant.value, quantity.value);
    });
    update();
  }
  if (!booking) return;

  const review = booking.querySelector("[data-meal-review]");
  const confirm = booking.querySelector("[data-meal-confirm]");
  const error = booking.querySelector("[data-booking-error]");
  const timing = review.querySelector("[data-booking-timing]");
  const timingNote = review.querySelector("[data-booking-timing-note]");
  const slots = [...review.querySelector("[data-booking-slots]").content.children];
  const slot = review.elements.slotId;
  const variant = review.elements.variantId;
  const quantity = review.elements.quantity;
  const reviewButton = review.querySelector("[data-review-submit]");
  const address = review.elements.deliveryAddress;
  const price = review.querySelector("[data-booking-price]");
  let dish;
  let available = false;
  let busy = false;
  let refresh;

  function showError(message, field) {
    error.textContent = message || "";
    error.hidden = !message;
    if (message) review.elements.namedItem(field || "")?.focus();
  }

  function modeLabels() {
    const delivery = review.elements.mode.value === "DELIVERY";
    timing.options[0].textContent = delivery ? "预约送餐时间" : "预约时间取餐";
    timing.options[1].textContent = delivery ? "立即送达" : "立即取餐";
    timingNote.textContent = timing.options[1].disabled ? "当前没有正在供餐的时段，无法立即预订。"
      : timing.value === "IMMEDIATE" ? (delivery ? "提交后将尽快安排配送。" : "提交后由餐厅接单并备餐。") : "";
    address.disabled = !delivery;
    address.required = delivery;
    address.closest("label").hidden = !delivery;
    review.querySelector("[data-pickup-address]").hidden = delivery;
    review.elements.bookingKind.value = (delivery ? "DELIVERY_" : "PICKUP_") + timing.value;
  }

  function updatePrice() {
    const unit = variant.selectedOptions[0]?.dataset.price;
    const valid = available && Number(quantity.value) > 0 && quantity.checkValidity() && unit !== undefined;
    reviewButton.disabled = busy || !valid;
    price.textContent = valid ? quantityText(unit, Number(quantity.value)) : "";
  }

  async function responseData(response, fallback) {
    if (response.ok && !response.redirected && response.headers.get("content-type")?.includes("application/json")) {
      return response.json();
    }
    if (response.redirected) throw new Error("请重新登录后再操作。");
    const page = new DOMParser().parseFromString(await response.text(), "text/html");
    const problem = page.querySelector("[data-workflow-problem]");
    const failure = new Error(problem?.textContent.trim() || fallback);
    failure.field = problem?.dataset.workflowField;
    failure.status = response.status;
    throw failure;
  }

  async function updateOptions(wantedVariant) {
    refresh?.abort();
    const controller = new AbortController();
    refresh = controller;
    available = false;
    variant.replaceChildren();
    showError();
    updatePrice();
    if (!slot.value) {
      showError("当前没有符合条件的供餐时间。");
      return;
    }
    const url = new URL(booking.dataset.optionsUrl, location.href);
    url.searchParams.set("slotId", slot.value);
    url.searchParams.set("dishId", dish.dataset.dish);
    try {
      const response = await fetch(url, {signal: controller.signal, cache: "no-store"});
      const data = await responseData(response, "无法获取该时段的供应信息，请重试。");
      if (controller.signal.aborted) return;
      for (const entry of data.options) {
        const option = new Option(entry.label + " · " + money(entry.price), entry.id);
        option.dataset.price = entry.price;
        option.disabled = !entry.available;
        variant.add(option);
      }
      const choices = [...variant.options].filter(option => !option.disabled);
      variant.value = (choices.find(option => option.value === wantedVariant) || choices[0])?.value || "";
      quantity.max = Math.max(1, data.maximum);
      available = !data.unavailable && data.maximum > 0 && choices.length > 0;
      if (!available) showError(data.unavailable || "所选时段没有可订规格。");
      else if (Number(quantity.value) > data.maximum) {
        showError("所选时段最多可订 " + data.maximum + " 份，请调整购买份数。");
      }
      updatePrice();
    } catch (failure) {
      if (!controller.signal.aborted) showError(failure.message || "暂时无法读取供应信息。");
    }
  }

  function selectTiming(wantedSlot, wantedVariant) {
    modeLabels();
    const offered = slots.filter(option => option.dataset.timing === timing.value);
    slot.replaceChildren(...offered.map(option => option.cloneNode(true)));
    if (offered.some(option => option.value === wantedSlot)) slot.value = wantedSlot;
    updateOptions(wantedVariant);
  }

  function openBooking(card, button, initialVariant, initialQuantity) {
    dish = card;
    review.reset();
    review.hidden = false;
    confirm.hidden = true;
    quantity.value = initialQuantity;
    booking.querySelector("[data-booking-dish]").textContent = card.dataset.dishName;
    const currentSlot = context.elements.slotId?.value;
    timing.value = slots.find(option => option.value === currentSlot)?.dataset.timing
      || (timing.options[0].disabled ? "IMMEDIATE" : "SCHEDULED");
    selectTiming(currentSlot, initialVariant);
    window.portalDialog.open(booking, button);
  }

  review.elements.mode.addEventListener("change", modeLabels);
  timing.addEventListener("change", () => selectTiming(slot.value, variant.value));
  slot.addEventListener("change", () => updateOptions(variant.value));
  review.addEventListener("input", updatePrice);
  review.addEventListener("change", updatePrice);
  booking.addEventListener("close", () => refresh?.abort());
  confirm.querySelector("[data-edit-booking]").addEventListener("click", () => {
    confirm.hidden = true;
    review.hidden = false;
    showError();
    reviewButton.focus();
  });

  function setBusy(form, value) {
    busy = value;
    form.setAttribute("aria-busy", String(value));
    booking.querySelector("[data-dialog-close]").disabled = value;
    confirm.querySelector("[data-edit-booking]").disabled = value;
    const button = form.querySelector('button[type="submit"]');
    button.disabled = value;
    if (form === review) updatePrice();
  }

  async function send(form) {
    const body = new URLSearchParams(new FormData(form));
    return responseData(await fetch(form.action, {method: "POST", body}),
      "暂时无法确认操作结果，请查看当前订单，或在此重试。");
  }

  review.addEventListener("submit", async event => {
    event.preventDefault();
    if (busy || !available) return;
    showError();
    setBusy(review, true);
    try {
      const quote = await send(review);
      const summary = confirm.querySelector("[data-booking-summary]");
      const line = quote.line;
      const rows = [
        ["餐厅", booking.dataset.restaurant], ["菜品", line.dishName],
        ["规格", line.portion + " · " + line.texture], ["购买份数", line.quantity],
        ["金额", quantityText(line.unitPrice, line.quantity)], ["就餐人", quote.diner],
        ["方式", review.elements.mode.selectedOptions[0].textContent + " · " + timing.selectedOptions[0].textContent],
        ["供餐时间", quote.time], ["地址", quote.address], ["联系人", quote.contact + " · " + quote.phone],
        ["饮食偏好", quote.preferences], ["忌口", quote.restrictions]
      ];
      summary.replaceChildren();
      for (const [label, value] of rows) {
        if (!value) continue;
        const term = document.createElement("dt");
        const description = document.createElement("dd");
        term.textContent = label;
        description.textContent = value;
        summary.append(term, description);
      }
      confirm.elements.token.value = quote.token;
      review.hidden = true;
      confirm.hidden = false;
      booking.scrollTop = 0;
      confirm.querySelector('[type="submit"]').focus();
    } catch (failure) {
      showError(failure.message, failure.field);
    } finally {
      setBusy(review, false);
    }
  });

  confirm.addEventListener("submit", async event => {
    event.preventDefault();
    if (busy) return;
    showError();
    setBusy(confirm, true);
    try {
      const result = await send(confirm);
      window.portalFeedback.remember(location.href, "预约 #" + result.id + " 已提交。", false, result.orderPath);
      booking.close();
      location.reload();
    } catch (failure) {
      setBusy(confirm, false);
      showError(failure.message);
    }
  });
})();
