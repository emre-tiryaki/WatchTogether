export const $ = (selector, root = document) => root.querySelector(selector);

/** Creates an element. Text goes in as text nodes, so markup in movie data or names never becomes HTML. */
export function el(tag, props = {}, ...children) {
  const node = Object.assign(document.createElement(tag), props);
  node.append(...children.filter((child) => child != null && child !== ""));
  return node;
}

/**
 * Runs an action and ignores further calls until it is done. Marks the button as busy instead of disabling it,
 * because a disabled button loses the keyboard focus.
 */
export async function whileBusy(button, action) {
  if (button.ariaDisabled === "true") return;
  button.ariaDisabled = "true";
  try {
    await action();
  } finally {
    button.ariaDisabled = null;
  }
}

/** Shows the failure of an action in the error element, which the next try clears. */
export function onSubmit(form, action) {
  const error = $(".error", form);
  form.addEventListener("submit", (event) => {
    event.preventDefault();
    whileBusy($("button:not([type])", form), async () => {
      error.textContent = "";
      try {
        await action(form.elements);
      } catch (failure) {
        error.textContent = failure.message;
      }
    });
  });
}

/** Tells screen reader users about a change that others see. */
export function announce(text) {
  $("#live").textContent = text;
}
