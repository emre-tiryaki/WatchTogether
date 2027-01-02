import { $, el } from "./dom.js";
import { poster } from "./movie.js";

const ROLL_MS = 4000;
/** How long the picked movie stays in the frame before the result opens. */
const HOLD_MS = 900;
/** Posters that roll past before the picked one. */
const PASSING = 24;
/** Posters beside the first and the last one in the frame, so the strip has no visible end. */
const BESIDE = 4;

/**
 * Rolls the posters of the movies through a frame and stops at the picked one. The votes have picked it already,
 * so this only shows it. Does nothing without other movies or when the user wants less motion.
 * @param movies the movies of the room, may contain the picked one
 * @param signal ends the roll at once
 */
export async function roll(movies, picked, signal) {
  const others = shuffled(movies.filter((movie) => movie.id !== picked.id));
  if (!others.length || signal.aborted || matchMedia("(prefers-reduced-motion: reduce)").matches) return;

  const cards = Array.from({ length: PASSING + BESIDE + 1 },
    (_, i) => el("div", { className: "card" }, eagerPoster(i === PASSING ? picked : others[i % others.length])));
  const track = el("div", { className: "track" }, ...cards);
  $("#reel .window").replaceChildren(track);
  $("#reel").hidden = false;

  // The track starts in the middle of the frame and moves by its own size, so resizing the window does no harm.
  const at = (card) => `translateX(${-(card.offsetLeft - cards[0].offsetLeft + card.offsetWidth / 2)}px)`;
  const motion = track.animate([{ transform: at(cards[BESIDE]) }, { transform: at(cards[PASSING]) }],
    { duration: ROLL_MS, easing: "cubic-bezier(.15, .6, .1, 1)", fill: "forwards" });

  await new Promise((resolve) => {
    signal.addEventListener("abort", resolve, { once: true });
    motion.onfinish = () => {
      cards[PASSING].classList.add("picked");
      track.classList.add("stopped");
      setTimeout(resolve, HOLD_MS);
    };
  });
  motion.cancel();
}

function eagerPoster(movie) {
  const image = poster(movie);
  image.loading = "eager"; // The posters far down the strip must be there when they roll by.
  return image;
}

function shuffled(movies) {
  return movies.map((movie) => ({ movie, key: Math.random() }))
    .sort((a, b) => a.key - b.key)
    .map(({ movie }) => movie);
}
