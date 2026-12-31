import { api, genres } from "./api.js";
import { $, announce, el, whileBusy } from "./dom.js";
import { movieCard } from "./movie.js";
import { roll } from "./reel.js";
import { subscribe } from "./stomp.js";
import { trackSwipes } from "./swipe.js";

const RETRY_MAX_MS = 15000;
/** Live updates do not extend the login, which ends after 30 idle minutes. Requests do. */
const KEEP_ALIVE_MS = 5 * 60 * 1000;
/** Shortest time a card takes to leave. */
const CARD_EXIT_MS = 300;
/** Systems accept double clicks up to about this slow. The second click must not vote for the next movie. */
const DOUBLE_CLICK_MS = 500;
const MIN_MEMBERS = 2;
const PHASES = { LOBBY: "lobby", SWIPING: "swiping", FINISHED: "result" };
const TITLES = { LOBBY: "Grup toplanıyor", SWIPING: "Hangisini izlersin?", FINISHED: "Bu akşamın sonucu" };

/**
 * Joins and shows a room, and keeps it up to date.
 * @param app {fail(error): the room cannot be shown, shown(): the first view is on the page, left(): the user has left}
 * @returns a function that leaves the screen
 */
export function openRoom(code, user, app) {
  const path = `/rooms/${code}`;
  let room = null;
  let deck = null; // Movies still to vote for. Null until loaded.
  const seen = new Map(); // Movies of the deck by id, to roll before the result.
  let genreNames = new Map();
  let closed = false;
  let voting = false;
  let leaving = false;
  let disconnect = null;
  let retryTimer = null;
  let failures = 0;
  const listeners = new AbortController();
  const on = (target, event, action) => target.addEventListener(event, action, { signal: listeners.signal });

  /* Connection */

  /**
   * Joining again is a no-op that returns the room. So every attempt also brings the page up to date, even when
   * live updates do not work at all, and notices when another tab ended or switched the login.
   */
  async function connect() {
    retryTimer = null;
    try {
      accept(await api("POST", `${path}/join`));
    } catch (error) {
      if (closed) return;
      if (!room || (error.status >= 400 && error.status < 500)) app.fail(error);
      else retry();
      return;
    }
    if (closed || room.status === "FINISHED") return;
    disconnect = subscribe(`/topic/rooms/${room.code}`, {
      onReady: catchUp,
      onMessage: (event) => accept(event.room),
      onClose: lostConnection,
    });
  }

  /** Events sent before the subscription are not repeated. */
  async function catchUp() {
    failures = 0;
    showOffline(null);
    if (!await refresh() && !closed && disconnect) {
      disconnect();
      lostConnection({ rejected: false });
    }
  }

  async function lostConnection({ rejected, code: closeCode }) {
    disconnect = null;
    if (!rejected) {
      retry(closeCode === 1008); // The login ended. The next attempt starts with checking it.
      return;
    }
    await refresh(); // Goes to the login screen if the login ended during the handshake.
    if (!closed && room.status !== "FINISHED") showOffline("Canlı güncellemeler alınamıyor.", true);
  }

  function retry(now = false) {
    if (closed || room.status === "FINISHED") return;
    showOffline("Bağlantı koptu, yeniden bağlanılıyor…");
    const delay = now ? 0 : Math.min(RETRY_MAX_MS, 1000 * 2 ** failures) * (0.75 + Math.random() / 2);
    failures++;
    retryTimer = setTimeout(connect, delay);
  }

  function showOffline(text, manual = false) {
    $("#offline").hidden = !text;
    $("#offline-text").textContent = text ?? "";
    $("#reconnect").hidden = !manual;
  }

  /** After sleep or in a tab that was hidden, do not wait for the next attempt. */
  function wake() {
    if (document.hidden || !room || room.status === "FINISHED") return;
    if (retryTimer) {
      clearTimeout(retryTimer);
      connect();
    } else {
      refresh();
    }
  }

  /** @returns whether it worked */
  async function refresh() {
    try {
      accept(await api("GET", path));
      return true;
    } catch {
      return false;
    }
  }

  /* State */

  function accept(view) {
    if (closed || (room && view.revision < room.revision)) return;
    if (!view.members.some((member) => member.username === user.username)) {
      if (!leaving) app.fail(new Error("Artık bu odada değilsin."));
      return;
    }
    const previous = room;
    room = view;
    if (room.status === "FINISHED") {
      disconnect?.();
      disconnect = null;
      showOffline(null);
    }
    if (!previous) app.shown();
    render(previous?.status !== room.status);
    if (previous) announceNews(previous);
    if (room.status === "SWIPING" && previous?.status !== "SWIPING" && !me().finished) loadDeck();
  }

  function announceNews(previous) {
    const known = new Set(previous.members.map((member) => member.username));
    const joined = room.members.map((member) => member.username).filter((name) => !known.has(name));
    if (joined.length) announce(`${joined.join(", ")} odaya katıldı`);
    const present = new Set(room.members.map((member) => member.username));
    const gone = previous.members.map((member) => member.username).filter((name) => !present.has(name));
    if (gone.length) announce(`${gone.join(", ")} odadan ayrıldı`);
  }

  const me = () => room.members.find((member) => member.username === user.username);

  async function loadDeck() {
    deck = null;
    showVoting("deck-loading");
    try {
      const movies = await api("GET", `${path}/deck`);
      if (closed) return;
      deck = movies;
      for (const movie of movies) seen.set(movie.id, movie);
      renderVoting();
    } catch (error) {
      if (!closed) showDeckError(error.message);
    }
  }

  /** @param choice WANT, MAYBE, WATCHED or NO */
  async function vote(choice) {
    if (voting || room.status !== "SWIPING" || !deck?.length) return;
    voting = true;
    $("#vote-error").textContent = "";
    const ticket = $("#ticket");
    ticket.style.transform = "";
    ticket.classList.add(choice === "WANT" || choice === "MAYBE" ? "leave-right" : "leave-left");
    ticket.ariaBusy = "true";
    const pause = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
    const exit = pause(CARD_EXIT_MS);
    const doubleClick = pause(DOUBLE_CLICK_MS);
    try {
      const outcome = await api("POST", `${path}/swipe`, { movieId: deck[0].id, choice });
      await exit;
      if (closed) return;
      deck.shift();
      accept(outcome.room);
      renderVoting();
      scrollToCard();
    } catch (error) {
      await exit;
      if (closed) return;
      if (error.status === 409) { // The room finished, or this movie got a vote in another tab.
        await refresh();
        if (!closed && room.status === "SWIPING") {
          scrollToCard();
          await loadDeck();
        }
      } else {
        $("#vote-error").textContent = error.message;
      }
    } finally {
      ticket.classList.remove("leave-right", "leave-left");
      // Without this the next card would fly in from where the last one went.
      ticket.animate([{ opacity: 0, transform: "none" }, { opacity: 1, transform: "none" }], CARD_EXIT_MS);
      await doubleClick;
      ticket.ariaBusy = null;
      voting = false;
    }
  }

  /** On a phone the vote buttons also work at the end of a long description, far below the title. */
  function scrollToCard() {
    const area = $("#swiping"); // Not the card itself, which is still moved by its leaving animation.
    if (area.getBoundingClientRect().top < 0) area.scrollIntoView();
  }

  /* Rendering */

  function render(phaseChanged) {
    renderMembers();
    if (room.status === "LOBBY") renderLobby();
    if (room.status === "SWIPING") renderVoting();
    if (!phaseChanged) return;
    if (room.status === "FINISHED") renderResult();
    for (const [status, id] of Object.entries(PHASES)) $(`#${id}`).hidden = status !== room.status;
    $("#room-code").textContent = room.code;
    $("#room-title").textContent = TITLES[room.status];
    document.title = `${TITLES[room.status]} | WatchTogether`;
    $("#room-title").focus();
    if (room.status === "FINISHED") revealResult(); // Last, because the roll measures what is on the page.
  }

  function renderMembers() {
    $("#members").replaceChildren(...room.members.map((member) => {
      const share = room.deckSize ? member.swipes / room.deckSize : 0;
      const bar = el("span", { className: "bar", ariaHidden: "true" }, el("span"));
      bar.firstChild.style.width = `${share * 100}%`;
      const tags = [member.host && "odayı kuran", member.username === user.username && "sen"].filter(Boolean);
      return el("li", {},
        el("span", { className: `seat ${room.status === "SWIPING" && !member.finished ? "empty" : "like"}`,
          ariaHidden: "true" }, [...member.username][0].toLocaleUpperCase("tr")),
        el("span", { className: "who" },
          el("span", { className: "name" }, member.username),
          tags.length ? el("span", { className: "facts" }, ` (${tags.join(", ")})`) : null),
        room.status === "LOBBY" ? null
          : el("span", { className: "state" }, member.finished ? "bitirdi" : `${member.swipes} / ${room.deckSize}`),
        room.host === user.username && member.username !== user.username && room.status !== "FINISHED"
          ? el("button", { type: "button", className: "quiet remove", ariaLabel: `${member.username} odadan çıkar`,
            onclick: ({ currentTarget }) => whileBusy(currentTarget, () => removeMember(member.username)) }, "Çıkar")
          : null,
        room.status === "LOBBY" ? null : bar);
    }));
    $("#leave-room").hidden = room.status === "FINISHED";
  }

  function renderLobby() {
    const enough = room.members.length >= MIN_MEMBERS;
    const isHost = room.host === user.username;
    $("#start").hidden = !isHost;
    $("#start").disabled = !enough;
    $("#lobby-note").textContent = !enough ? "Başlamak için en az iki kişi gerekiyor."
      : isHost ? "Herkes geldiyse başlat. Oylama başlayınca odaya kimse katılamaz."
        : `${room.host} başlatınca oylama burada açılacak.`;
  }

  function showVoting(id) {
    for (const part of ["deck-loading", "deck-error", "voting", "waiting"]) $(`#${part}`).hidden = part !== id;
  }

  function showDeckError(message) {
    $("#deck-error-text").textContent = message;
    showVoting("deck-error");
  }

  function renderVoting() {
    if (room.status !== "SWIPING") return;
    if (me().finished) {
      const others = room.members.filter((member) => !member.finished).map((member) => member.username);
      $("#waiting-for").textContent = `Beklenenler: ${others.join(", ")}`;
      if ($("#waiting").hidden) announce("Oyların tamam, diğerleri bekleniyor");
      showVoting("waiting");
    } else if (deck?.length) {
      renderCard(deck[0]);
      showVoting("voting");
    } else if (deck) { // The catalog left out movies that it could not load.
      showDeckError("Kalan filmler yüklenemedi. Biraz sonra tekrar dene.");
    }
  }

  function renderCard(movie) {
    const ticket = $("#ticket");
    const position = `${room.deckSize - deck.length + 1} / ${room.deckSize}`;
    const key = `${room.code} ${movie.id} ${position} ${genreNames.size}`;
    if (ticket.dataset.key === key) return; // Progress of others must not disturb the card.
    ticket.dataset.key = key;
    ticket.replaceChildren(...movieCard(movie, genreNames, position));
    announce(`${movie.title}, film ${position}`);
    if (deck[1]?.posterUrl) new Image().src = deck[1].posterUrl; // Load the next poster early.
  }

  function renderResult() {
    const { result, unanimous } = room;
    // Without a movie, everyone objected to all of them or the catalog could not load it. Only `unanimous` tells which.
    $("#result-verdict").textContent = !result && unanimous ? "Filminiz seçildi, ama bilgisi yüklenemedi."
      : !result ? "Uygun bir film çıkmadı. İzlemek istediğiniz bir film olduysa bilgisi yüklenememiştir, tekrar dene. "
        + "Olmadıysa yeni bir oda kurun."
        : unanimous ? "Hepinizin zevkine en uygun film bu!"
          : "Herkese uyan bir film çıkmadı. Zevkinize en yakın film bu:";
    $("#result-movie").hidden = !result;
    $("#result-movie").replaceChildren(...(result ? movieCard(result, genreNames) : []));
    $("#result-retry").hidden = Boolean(result);
  }

  /** Someone who opens a finished room has seen no movies, so they get the result at once. */
  async function revealResult() {
    if (room.result) {
      const skip = new AbortController();
      on($("#reel-skip"), "click", () => skip.abort());
      $("#outcome").hidden = true;
      await roll([...seen.values()], room.result, AbortSignal.any([skip.signal, listeners.signal]));
      if (closed) return;
    }
    const skipped = document.activeElement === $("#reel-skip");
    showOutcome();
    if (skipped) $("#room-title").focus(); // The button is gone.
    // The heading often has the focus already, so focusing it again says nothing.
    announce([$("#result-verdict").textContent, room.result?.title].filter(Boolean).join(" "));
  }

  function showOutcome() {
    $("#reel").hidden = true;
    $("#outcome").hidden = false;
  }

  /* Controls */

  async function start() {
    $("#start-error").textContent = "";
    try {
      accept(await api("POST", `${path}/start`));
    } catch (error) {
      if (closed) return;
      if (error.status === 409) await refresh();
      $("#start-error").textContent = error.message;
    }
  }

  async function removeMember(username) {
    const self = username === user.username;
    const question = self ? "Odadan ayrılmak istiyor musun?" : `${username} odadan çıkarılsın mı?`;
    const warning = room.status === "SWIPING" ? " Verilen oylar sayılmaz ve odaya geri dönülemez." : "";
    if (!confirm(question + warning)) return;
    $("#member-error").textContent = "";
    leaving = self;
    try {
      await api("DELETE", `${path}/members/${encodeURIComponent(username)}`);
      if (closed) return;
      if (self) app.left();
      else await refresh();
    } catch (error) {
      if (closed) return;
      leaving = false;
      await refresh();
      if (!closed) $("#member-error").textContent = error.message;
    }
  }

  async function copyLink() {
    const link = $("#invite-link");
    try {
      await navigator.clipboard.writeText(link.value);
      $("#copy-status").textContent = "Bağlantı kopyalandı.";
    } catch { // Browsers refuse without https.
      link.focus();
      link.select();
      $("#copy-status").textContent = "Kopyalanamadı. Bağlantı seçili, elle kopyala.";
    }
  }

  function onKey(event) {
    if (event.repeat || event.altKey || event.ctrlKey || event.metaKey || event.shiftKey) return;
    if (event.key !== "ArrowLeft" && event.key !== "ArrowRight") return;
    vote(event.key === "ArrowRight" ? "WANT" : "NO");
  }

  $("#invite-link").value = `${location.origin}/#/room/${code}`;
  for (const id of ["copy-status", "start-error", "vote-error", "member-error"]) $(`#${id}`).textContent = "";
  showOffline(null);
  showOutcome(); // The last room may have been left during the roll.
  delete $("#ticket").dataset.key;
  on($("#start"), "click", ({ currentTarget }) => whileBusy(currentTarget, start));
  on($("#copy-link"), "click", copyLink);
  on($("#leave-room"), "click", ({ currentTarget }) => whileBusy(currentTarget, () => removeMember(user.username)));
  for (const button of document.querySelectorAll("[data-choice]")) {
    on(button, "click", () => vote(button.dataset.choice));
  }
  on($("#deck-retry"), "click", loadDeck);
  on($("#reconnect"), "click", () => {
    showOffline("Yeniden bağlanılıyor…"); // Hides the button: a second connection would never be closed.
    connect();
  });
  on($("#result-retry"), "click", ({ currentTarget }) => whileBusy(currentTarget, async () => {
    await refresh();
    if (!closed) renderResult();
  }));
  on(document, "keydown", onKey);
  on(document, "visibilitychange", wake);
  on(window, "online", wake);
  trackSwipes($("#ticket"), (right) => vote(right ? "WANT" : "NO"), listeners.signal);
  const keepAlive = setInterval(refresh, KEEP_ALIVE_MS);

  genres().then((all) => {
    if (closed) return;
    genreNames = new Map(all.map(({ id, name }) => [id, name]));
    if (room?.status === "FINISHED") renderResult();
    else if (room) renderVoting();
  }).catch(() => { /* The cards work without genre names. */ });
  connect();

  return () => {
    closed = true;
    listeners.abort();
    clearInterval(keepAlive);
    clearTimeout(retryTimer);
    disconnect?.();
  };
}
