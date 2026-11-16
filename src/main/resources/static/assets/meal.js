document.querySelectorAll("select[data-refresh]").forEach((select) => {
  select.addEventListener("change", () => select.form.requestSubmit());
});
