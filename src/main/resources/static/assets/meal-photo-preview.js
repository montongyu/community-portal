document.querySelectorAll('[data-meal-file]').forEach(input => {
  const preview = input.nextElementSibling;
  let url;
  input.addEventListener('change', () => {
    if (url) URL.revokeObjectURL(url);
    const file = input.files[0];
    url = file ? URL.createObjectURL(file) : null;
    preview.hidden = !url;
    if (url) preview.src = url;
    else preview.removeAttribute('src');
  });
});
