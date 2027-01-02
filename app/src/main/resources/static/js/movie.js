import { el } from "./dom.js";

function blankPoster(movie) {
  return el("div", { className: "poster blank", ariaHidden: "true" }, el("span", {}, movie.title));
}

/** The poster, or the title on a plain ground when there is none or it does not load. */
export function poster(movie) {
  if (!movie.posterUrl?.startsWith("https://")) return blankPoster(movie);
  // The profile can show 200 posters. `loading` only works when it is set before `src`.
  const image = el("img", {
    className: "poster", loading: "lazy", src: movie.posterUrl, alt: "", draggable: false,
  });
  image.onerror = () => image.replaceWith(blankPoster(movie));
  return image;
}

/**
 * The content of a movie card.
 * @param genreNames names by genre id, empty while they are unknown
 */
export function movieCard(movie, genreNames, position) {
  const facts = [
    movie.year,
    movie.rating > 0 && `${movie.rating.toLocaleString("tr", { maximumFractionDigits: 1 })} puan`,
  ].filter(Boolean).join(", ");
  const genres = movie.genreIds.map((id) => genreNames.get(id)).filter(Boolean).join(", ");
  return [
    poster(movie),
    el("div", { className: "ticket-body" },
      position && el("p", { className: "position facts" }, position),
      el("h2", {}, movie.title),
      facts && el("p", { className: "facts" }, facts),
      genres && el("p", { className: "facts" }, genres),
      el("p", { className: "overview" }, movie.overview || "Bu film için özet yok.")),
  ];
}
