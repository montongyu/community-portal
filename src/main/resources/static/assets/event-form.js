const capacityForm = document.querySelector("[data-event-capacity]");
const limit = capacityForm.querySelector("[data-event-limit]");
const capacity = capacityForm.elements.capacity;

function updateCapacity() {
  const limited = capacityForm.elements.capacityMode.value === "LIMITED";
  limit.hidden = !limited;
  capacity.disabled = !limited;
  capacity.required = limited;
}

capacityForm.addEventListener("change", event => {
  if (event.target.name === "capacityMode") updateCapacity();
});
updateCapacity();
