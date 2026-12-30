const MIN_FLICK_PX = 30;
const FLICK_PX_PER_MS = 0.5;
const MAX_DISTANCE_PX = 110;

/**
 * Lets a finger drag the card sideways. Far enough or fast enough counts as a decision, otherwise the card returns.
 * The mouse is left alone, so the text can be selected. CSS touch-action leaves vertical moves to the browser.
 */
export function trackSwipes(card, onDecision, signal) {
  let startX = null;
  let startTime = 0;
  const on = (event, action) => card.addEventListener(event, action, { signal });

  function release() {
    startX = null;
    card.classList.remove("dragging");
    card.style.transform = "";
  }

  on("pointerdown", (event) => {
    if (event.pointerType === "mouse" || !event.isPrimary) return;
    startX = event.clientX;
    startTime = event.timeStamp;
    card.setPointerCapture(event.pointerId);
    card.classList.add("dragging");
  });
  on("pointermove", (event) => {
    if (startX === null || !event.isPrimary) return;
    const distance = event.clientX - startX;
    card.style.transform = `translateX(${distance}px) rotate(${distance / 30}deg)`;
  });
  on("pointerup", (event) => {
    if (startX === null || !event.isPrimary) return;
    const distance = event.clientX - startX;
    const speed = Math.abs(distance) / Math.max(1, event.timeStamp - startTime);
    release();
    const far = Math.abs(distance) > Math.min(MAX_DISTANCE_PX, card.clientWidth / 3);
    const fast = Math.abs(distance) > MIN_FLICK_PX && speed > FLICK_PX_PER_MS;
    if (far || fast) onDecision(distance > 0);
  });
  on("pointercancel", release);
}
