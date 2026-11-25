(() => {
  const button = document.querySelector('[data-print-business]');
  if (!button) return;
  let expanded = [];
  const prepare = () => {
    if (button.dataset.printBusiness === 'receipt') document.body.classList.add('print-receipt');
    expanded = [...document.querySelectorAll('main details:not([open])')]
      .filter(details => !details.querySelector(':scope > form'));
    expanded.forEach(details => { details.open = true; });
  };
  const restore = () => {
    expanded.forEach(details => { details.open = false; });
    expanded = [];
    document.body.classList.remove('print-receipt');
  };
  window.addEventListener('beforeprint', prepare);
  window.addEventListener('afterprint', restore);
  button.addEventListener('click', () => window.print());
})();
