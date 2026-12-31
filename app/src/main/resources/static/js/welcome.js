import { api, genres } from "./api.js";
import { $, el, onSubmit, whileBusy } from "./dom.js";
import { poster } from "./movie.js";

/** The open screen: {user, app, taste: {genres, liked, watched} as sets of ids}. Each visit has its own. */
let screen = null;

/**
 * Asks a new user for favorite genres and then about movies of these genres. Both answers go to the taste profile.
 * @param app {current(): whether the user still waits for this screen, loginChanged(now): the login belongs to someone
 *            else, done(): the user has answered or skipped the questions}
 */
export async function openWelcome(user, app) {
  // The address can also be opened later, so the answers start from the saved taste instead of replacing it.
  const [allGenres, profile] = await Promise.all([genres(), api("GET", "/profile")]);
  if (!app.current()) return;
  if (profile.id !== user.id) {
    app.loginChanged(profile);
    return;
  }
  const ids = (movies) => new Set(movies.map((movie) => movie.id));
  const taste = { genres: new Set(profile.genres), liked: ids(profile.liked), watched: ids(profile.watched) };
  screen = { user, app, taste };

  $("#welcome-genres").replaceChildren(...allGenres.map(({ id, name }) => el("label", {},
    el("input", { type: "checkbox", value: id, checked: taste.genres.has(id) }), el("span", {}, name))));
  if (!allGenres.length) $("#welcome-genres").append(el("p", { className: "hint" }, "Türler şu anda yüklenemedi."));
  for (const error of document.querySelectorAll("#screen-welcome .error")) error.textContent = "";
  $("#welcome-movies").replaceChildren();
  showStep("genres");
}

function showStep(name) {
  for (const step of ["genres", "movies"]) $(`#welcome-${step}-step`).hidden = step !== name;
}

/** The server replaces the whole profile, so all three lists are always sent. */
function save({ user, taste }) {
  return api("PUT", "/profile", {
    genres: [...taste.genres], liked: [...taste.liked], watched: [...taste.watched],
  }, user);
}

async function showMovies(mine) {
  $("#welcome-status").textContent = "Filmler yükleniyor…";
  let movies;
  try {
    movies = await api("GET", `/movies/suggestions?genres=${[...mine.taste.genres].join(",")}`);
  } catch (failure) {
    if (screen === mine) $("#welcome-status").textContent = failure.message;
    return;
  }
  if (screen !== mine) return;
  $("#welcome-movies").replaceChildren(...movies.map((movie) => pick(movie, mine.taste)));
  if (movies.length) showCount(mine.taste);
  else $("#welcome-status").textContent = "Şu anda gösterilecek film bulunamadı.";
}

/** Marked movies can be out of sight after others were loaded, so their number is shown. */
function showCount({ liked, watched }) {
  const count = new Set([...liked, ...watched]).size;
  $("#welcome-status").textContent = count ? `${count} film işaretledin` : "";
}

function pick(movie, taste) {
  const toggle = (list, text) => el("button", {
    type: "button", className: "toggle", ariaLabel: `${movie.title}: ${text}`,
    ariaPressed: String(taste[list].has(movie.id)),
    onclick: ({ currentTarget }) => {
      if (!taste[list].delete(movie.id)) taste[list].add(movie.id);
      currentTarget.ariaPressed = String(taste[list].has(movie.id));
      showCount(taste);
    },
  }, text);
  return el("li", {}, poster(movie),
    el("p", { className: "title" }, movie.title),
    el("p", { className: "facts" }, movie.year ? String(movie.year) : ""),
    el("div", { className: "actions" }, toggle("liked", "Beğendim"), toggle("watched", "İzledim")));
}

onSubmit($("#welcome-genres-step"), async () => {
  const mine = screen;
  const checked = $("#welcome-genres").querySelectorAll("input:checked");
  // Without the list of genres there was nothing to choose, so the saved ones stay.
  if ($("#welcome-genres input")) mine.taste.genres = new Set([...checked].map((input) => Number(input.value)));
  await save(mine);
  if (screen !== mine || !mine.app.current()) return;
  showStep("movies");
  scrollTo(0, 0);
  $("#welcome-movies-title").focus();
  await showMovies(mine);
});
onSubmit($("#welcome-movies-step"), async () => {
  const mine = screen;
  await save(mine);
  if (mine.app.current()) mine.app.done();
});
$("#welcome-more").onclick = ({ currentTarget }) => whileBusy(currentTarget, () => showMovies(screen));
for (const button of document.querySelectorAll("#screen-welcome [data-skip]")) {
  button.onclick = () => screen.app.done();
}
