document.querySelectorAll("select[data-refresh]").forEach((select) => {
  select.addEventListener("change", () => select.form.requestSubmit());
});

const booking = document.querySelector("[data-meal-booking]");
if (booking) {
  const mode = booking.querySelector('select[name="mode"]');
  const delivery = booking.querySelector("[data-meal-delivery-address]");
  const restaurant = booking.querySelector("[data-meal-restaurant-address]");
  const address = delivery.querySelector('input[name="deliveryAddress"]');
  function updateAddress() {
    const delivers = mode.value === "DELIVERY";
    delivery.hidden = !delivers;
    restaurant.hidden = delivers;
    address.disabled = !delivers;
    address.required = delivers;
  }
  mode.addEventListener("change", updateAddress);
  addEventListener("pageshow", updateAddress);
  booking.querySelector("[data-meal-use-profile]")?.addEventListener("click", () => {
    address.value = address.defaultValue;
    address.focus();
  });
  updateAddress();
}

const workList = document.querySelector("[data-meal-work-list]");
if (workList) {
  const params = new URLSearchParams();
  for (const name of ["stage", "date", "restaurantId", "mode"]) {
    const value = new URL(location.href).searchParams.get(name);
    if (value) params.set(name, value);
  }
  const key = "meal-work-position:" + params;
  workList.addEventListener("click", (event) => {
    const link = event.target.closest("[data-meal-work-link]");
    if (!link || event.button || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
    const row = link.closest("li");
    try {
      sessionStorage.setItem(key, JSON.stringify({
        id: row.id, offset: row.getBoundingClientRect().top, y: scrollY
      }));
    } catch {}
  });
  if (location.hash.startsWith("#meal-order-")) {
    addEventListener("pageshow", () => {
      try {
        const position = JSON.parse(sessionStorage.getItem(key));
        if (!position || "#" + position.id !== location.hash) return;
        const row = document.getElementById(position.id);
        scrollTo({top: row ? scrollY + row.getBoundingClientRect().top - position.offset : position.y,
          behavior: "instant"});
      } catch {}
    });
  }
}
