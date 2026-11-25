document.querySelectorAll('[data-schedule-check]').forEach(form => {
  const names = form.dataset.scheduleFields.split(' ');
  const warning = form.querySelector('[data-schedule-warning]');
  let pending;
  let previous;
  const check = async () => {
    previous?.abort();
    const url = new URL(form.dataset.scheduleCheck, location.href);
    for (const name of names) {
      const value = form.elements.namedItem(name).value;
      if (!value) {
        warning.hidden = true;
        return;
      }
      url.searchParams.set(name, value);
    }
    const request = new AbortController();
    previous = request;
    try {
      const response = await fetch(url, {signal: request.signal, cache: 'no-store'});
      if (!response.ok || response.redirected) return;
      const {message} = await response.json();
      if (request.signal.aborted) return;
      warning.textContent = message || '';
      warning.hidden = !message;
    } catch {
      // The existing submission still checks all scheduling conditions.
    }
  };
  form.addEventListener('input', event => {
    if (!names.includes(event.target.name)) return;
    previous?.abort();
    warning.hidden = true;
    clearTimeout(pending);
    pending = setTimeout(check, 250);
  });
});
