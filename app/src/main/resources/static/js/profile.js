import { api, genres } from "./api.js";
import { $, el } from "./dom.js";
import { poster } from "./movie.js";

const SEARCH_DELAY_MS = 300;
const SEARCH_MIN = 2;
const LISTS = { liked: "beğendiklerimden", watched: "izlediklerimden" };

let saving = Promise.resolve();

/** Resolves when no change is waiting to be saved. */
export const profileSaved = () => saving;

/**
 * Shows the taste profile. Every change is saved at once.
 * @returns a function that stops the screen
 */
export async function openProfile() {
  await saving; // Otherwise the profile read below could be older than a change made just before.
  const [allGenres, profile] = await Promise.all([genres(), api("GET", "/profile")]);
  const byId = (movies) => new Map(movies.map((movie) => [movie.id, movie]));
  let taste = { genres: new Set(profile.genres), liked: byId(profile.liked), watched: byId(profile.watched) };
  let saved = copy(taste);
  let found = [];
  let busy = false;
  let changed = false;
  let searchTimer;
  let searchNumber = 0;
  const listeners = new AbortController();
  const on = (selector, event, action) => $(selector).addEventListener(event, action, { signal: listeners.signal });

  function copy(source) {
    return { genres: new Set(source.genres), liked: new Map(source.liked), watched: new Map(source.watched) };
  }

  /** The server replaces the whole profile, so all three lists are always sent, one request at a time. */
  async function save() {
    busy = true;
    $("#profile-error").textContent = "";
    $("#profile-retry").hidden = true;
    $("#save-status").textContent = "Kaydediliyor…";
    try {
      while (changed) {
        changed = false;
        const sent = copy(taste);
        await api("PUT", "/profile", {
          genres: [...sent.genres], liked: [...sent.liked.keys()], watched: [...sent.watched.keys()],
        });
        saved = sent;
      }
      $("#save-status").textContent = "Kaydedildi";
    } catch (failure) {
      $("#save-status").textContent = "Değişiklikler kaydedilmedi.";
      $("#profile-error").textContent = failure.message;
      if (failure.status === 400) { // The server will never accept these choices.
        taste = copy(saved);
        render();
      } else {
        $("#profile-retry").hidden = false;
      }
    } finally {
      busy = false;
    }
  }

  function change() {
    render();
    changed = true;
    if (!busy) saving = save();
  }

  function toggle(list, movie) {
    if (!taste[list].delete(movie.id)) taste[list].set(movie.id, movie);
    change();
  }

  function row(movie, ...buttons) {
    return el("li", {}, poster(movie),
      el("div", {},
        el("p", { className: "title" }, movie.title),
        el("p", { className: "facts" }, movie.year ? String(movie.year) : ""),
        el("div", { className: "actions" }, ...buttons)));
  }

  function remove(list, movie) {
    const index = [...taste[list].keys()].indexOf(movie.id);
    toggle(list, movie);
    const buttons = $(`#${list}`).querySelectorAll("button");
    (buttons[Math.min(index, buttons.length - 1)] ?? $(`#${list}-title`)).focus();
  }

  function render() {
    for (const input of $("#genres").querySelectorAll("input")) input.checked = taste.genres.has(Number(input.value));
    for (const list of Object.keys(LISTS)) {
      $(`#${list}`).replaceChildren(...[...taste[list].values()].map((movie) => row(movie, el("button", {
        type: "button", className: "quiet", ariaLabel: `${movie.title}: ${LISTS[list]} çıkar`,
        onclick: () => remove(list, movie),
      }, "Çıkar"))));
      $(`#${list}-empty`).hidden = taste[list].size > 0;
    }
    for (const button of $("#search-results").querySelectorAll("button")) {
      button.ariaPressed = String(taste[button.dataset.list].has(Number(button.dataset.movie)));
    }
  }

  function renderFound() {
    const button = (list, movie, text) => {
      const node = el("button", {
        type: "button", className: "toggle", ariaLabel: `${movie.title}: ${text}`, onclick: () => toggle(list, movie),
      }, text);
      Object.assign(node.dataset, { list, movie: movie.id });
      return node;
    };
    $("#search-results").replaceChildren(...found.map((movie) =>
      row(movie, button("liked", movie, "Beğendim"), button("watched", movie, "İzledim"))));
    render();
  }

  async function search() {
    const query = $("#movie-search").value.trim();
    const number = ++searchNumber;
    let status = "";
    found = [];
    if (query.length >= SEARCH_MIN) {
      $("#search-status").textContent = "Aranıyor…";
      try {
        const movies = await api("GET", `/movies/search?q=${encodeURIComponent(query)}`);
        if (number !== searchNumber) return;
        found = movies;
        status = found.length ? `${found.length} film bulundu` : "Bu adla bir film bulunamadı.";
      } catch (failure) {
        if (number !== searchNumber) return;
        status = failure.message;
      }
    }
    $("#search-status").textContent = status;
    renderFound();
  }

  $("#genres").replaceChildren(...allGenres.map(({ id, name }) => el("label", {},
    el("input", { type: "checkbox", value: id }), el("span", {}, name))));
  $("#movie-search").value = "";
  $("#search-status").textContent = "";
  $("#profile-error").textContent = "";
  $("#profile-retry").hidden = true;
  $("#save-status").textContent = "Değişiklikler kendiliğinden kaydedilir.";
  renderFound();

  on("#genres", "change", ({ target }) => {
    const id = Number(target.value);
    if (target.checked) taste.genres.add(id);
    else taste.genres.delete(id);
    change();
  });
  on("#movie-search", "input", () => {
    clearTimeout(searchTimer);
    searchTimer = setTimeout(search, SEARCH_DELAY_MS);
  });
  on("#profile-retry", "click", change);
  return () => {
    clearTimeout(searchTimer);
    searchNumber++;
    listeners.abort();
  };
}
