import { api, genres } from "./api.js";
import { $, el } from "./dom.js";
import { poster } from "./movie.js";

const SEARCH_DELAY_MS = 300;
const SEARCH_MIN = 2;
const LISTS = { liked: "beğendiklerimden", watched: "izlediklerimden" };

const NOT_SAVED = "Değişiklikler kaydedilmedi.";

/**
 * What outlives the screen: `saving` resolves with the failure of the last save when its choices can be saved later, and
 * `taste` holds the choices that are not saved yet. It belongs to one user, so that nobody else sees or saves these
 * choices.
 */
let work = null;

function workOf(user) {
  if (work?.userId !== user.id) work = { userId: user.id, saving: Promise.resolve(), taste: null };
  return work;
}

/** Waits for the last save. Rejects once when it left unsaved choices. Asking again gives up the unsaved choices. */
export async function profileSaved(user) {
  const mine = workOf(user);
  const failure = await mine.saving;
  mine.saving = Promise.resolve();
  if (failure) {
    throw new Error("Zevk profilindeki son değişiklikler kaydedilmedi. Yine de çıkmak için tekrar çıkış yap.");
  }
  mine.taste = null;
}

/**
 * Shows the taste profile. Every change is saved at once.
 * @param app {current(): whether the user still waits for this screen, loginChanged(now): the login belongs to someone
 *            else, failedLater(message): a save failed after the screen was left}
 * @returns a function that stops the screen, or nothing when the screen was not opened
 */
export async function openProfile(user, app) {
  const mine = workOf(user);
  const lastFailure = await mine.saving; // Without waiting, the profile read below could be older than the last change.
  const [allGenres, profile] = await Promise.all([genres(), api("GET", "/profile")]);
  if (!app.current()) return; // A later visit can own the page by now.
  if (profile.id !== user.id) {
    app.loginChanged(profile);
    return;
  }
  const byId = (movies) => new Map(movies.map((movie) => [movie.id, movie]));
  const tasteOf = (view) => ({ genres: new Set(view.genres), liked: byId(view.liked), watched: byId(view.watched) });
  let saved = tasteOf(profile);
  let taste = mine.taste ?? copy(saved);
  let found = [];
  let busy = false;
  let changed = false;
  let closed = false;
  let searchTimer;
  let searchNumber = 0;
  const listeners = new AbortController();
  const on = (selector, event, action) => $(selector).addEventListener(event, action, { signal: listeners.signal });

  function copy(source) {
    return { genres: new Set(source.genres), liked: new Map(source.liked), watched: new Map(source.watched) };
  }

  /** The server replaces the whole profile, so all three lists are always sent, one request at a time. */
  async function save() { // Goes on after the screen was left, and then must not touch the page.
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
        }, user);
        saved = sent;
      }
      mine.taste = null;
      if (!closed) $("#save-status").textContent = "Kaydedildi";
    } catch (failure) {
      const refused = failure.status === 400; // The server will never accept these choices.
      if (refused) {
        taste = copy(saved);
        mine.taste = null;
      }
      if (closed) {
        app.failedLater(`Zevk profilindeki son değişiklikler kaydedilmedi. ${failure.message}`);
      } else {
        showFailure(failure.message, !refused);
        if (refused) render();
      }
      if (!refused) return failure;
    } finally {
      busy = false;
    }
  }

  function showFailure(message, canRetry) {
    $("#save-status").textContent = NOT_SAVED;
    $("#profile-error").textContent = message;
    $("#profile-retry").hidden = !canRetry;
  }

  function change() {
    render();
    changed = true;
    mine.taste = taste;
    if (!busy) mine.saving = save();
  }

  /** Another tab or device can have changed the profile, and the next save would undo that. */
  async function refresh() {
    if (document.hidden || mine.taste) return;
    const before = saved;
    try {
      const view = await api("GET", "/profile");
      if (closed || mine.taste || saved !== before || view.id !== user.id) return;
      const now = tasteOf(view);
      const same = (list) => now[list].size === saved[list].size
        && [...now[list].keys()].every((id) => saved[list].has(id));
      if (Object.keys(now).every(same)) return; // Rendering would take the focus from the buttons.
      saved = now;
      taste = copy(saved);
      render();
    } catch { /* The page stays as it is. */ }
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
  if (!allGenres.length) $("#genres").append(el("p", { className: "hint" }, "Türler şu anda yüklenemedi."));
  $("#movie-search").value = "";
  $("#search-status").textContent = "";
  $("#profile-error").textContent = "";
  $("#profile-retry").hidden = true;
  $("#save-status").textContent = "Değişiklikler kendiliğinden kaydedilir.";
  if (mine.taste) showFailure(lastFailure?.message ?? "", true);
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
  document.addEventListener("visibilitychange", refresh, { signal: listeners.signal });
  // shortcut: a click that also focuses the window saves before the refresh, and undoes changes made in another window,
  // upgrade to a version check on the server if people edit side by side.
  addEventListener("focus", refresh, { signal: listeners.signal });
  return () => {
    closed = true;
    clearTimeout(searchTimer);
    searchNumber++;
    listeners.abort();
  };
}
