const POLL_INTERVAL_MS = 3000;
const POSTER_BASE = "https://image.tmdb.org/t/p/w500";
const MAX_PROVIDER_CHIPS = 12;
const VERDICTS = {
  MATCH: "Eşleşme! Herkes izlemek istiyor",
  NO_OBJECTION: "Kimse karşı çıkmadı",
  MAJORITY: "Çoğunluk istiyor",
};

const $ = (selector, root = document) => root.querySelector(selector);

let options = { genres: [], providers: [], demo: false };
let session = null; // { code, token }
let room = null;
let lastVotedId = null;
let pollTimer = null;

function el(tag, props = {}, ...children) {
  const { dataset, ...rest } = props;
  const node = Object.assign(document.createElement(tag), rest);
  Object.assign(node.dataset, dataset);
  node.append(...children.filter((child) => child != null));
  return node;
}

async function api(method, path, body) {
  const headers = {};
  if (body !== undefined) headers["Content-Type"] = "application/json";
  if (session) headers["X-Member-Token"] = session.token;
  let response;
  try {
    response = await fetch(`/api${path}`, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  } catch {
    throw new Error("Sunucuya ulaşılamıyor. Bağlantını kontrol et.");
  }
  const text = await response.text();
  if (!response.ok) {
    let detail;
    try { detail = JSON.parse(text).detail; } catch { /* not a problem document */ }
    throw Object.assign(new Error(detail ?? "Bir şeyler ters gitti. Tekrar dene."), { status: response.status });
  }
  return text ? JSON.parse(text) : null;
}

const tokenKey = (code) => `watchtogether:${code}`;
const readToken = (code) => { try { return localStorage.getItem(tokenKey(code)); } catch { return null; } };
const saveToken = (code, token) => { try { localStorage.setItem(tokenKey(code), token); } catch { /* storage disabled */ } };

/* Filters */

function buildFilters(container) {
  container.append($("#filter-fields").content.cloneNode(true));
  for (const group of container.querySelectorAll("[data-options]")) {
    const all = options[group.dataset.options];
    const shown = group.dataset.options === "providers" ? all.slice(0, MAX_PROVIDER_CHIPS) : all;
    group.append(...shown.map(({ id, name }) => el("label", {},
      el("input", { type: "checkbox", value: id }), el("span", { textContent: name }))));
  }
}

function readFilters(form) {
  const checked = (group) => [...form.querySelectorAll(`[data-options=${group}] input:checked`)].map((input) => Number(input.value));
  const number = (name) => (form.elements[name].value === "" ? null : Number(form.elements[name].value));
  return {
    genreIds: checked("genres"),
    providerIds: checked("providers"),
    yearFrom: number("yearFrom"),
    yearTo: number("yearTo"),
    maxRuntime: number("maxRuntime"),
  };
}

function fillFilters(form, filters) {
  const check = (group, ids) => form.querySelectorAll(`[data-options=${group}] input`)
    .forEach((input) => { input.checked = ids.includes(Number(input.value)); });
  check("genres", filters.genreIds);
  check("providers", filters.providerIds);
  for (const name of ["yearFrom", "yearTo", "maxRuntime"]) form.elements[name].value = filters[name] ?? "";
}

function onSubmit(form, action) {
  form.addEventListener("submit", async (event) => {
    event.preventDefault();
    const button = $("button", form);
    const error = $(".error", form);
    error.textContent = "";
    button.disabled = true;
    try {
      await action(form);
    } catch (failure) {
      error.textContent = failure.message;
    } finally {
      button.disabled = false;
    }
  });
}

/* Room rendering */

const names = (ids, list) => ids.map((id) => list.find((option) => option.id === id)?.name).filter(Boolean).join(", ");

function facts(movie) {
  return [movie.year, movie.runtime && `${movie.runtime} dk`, movie.rating > 0 && `${movie.rating.toFixed(1)} puan`]
    .filter(Boolean).join(", ");
}

function seat(nickname, liked) {
  const state = liked == null ? "empty" : liked ? "like" : "pass";
  const label = { empty: "henüz oylamadı", like: "izler", pass: "geçti" }[state];
  const node = el("span", { className: `seat ${state}`, textContent: [...nickname][0].toLocaleUpperCase("tr"), title: `${nickname}: ${label}` });
  node.setAttribute("role", "img");
  node.setAttribute("aria-label", `${nickname}: ${label}`);
  return node;
}

function poster(movie) {
  return movie.posterPath
    ? el("img", { className: "poster", src: POSTER_BASE + movie.posterPath, alt: "" })
    : el("div", { className: "poster blank", textContent: movie.title, ariaHidden: "true" });
}

function ticket(movie) {
  const platforms = names(movie.providerIds, options.providers);
  return el("article", { className: "ticket", dataset: { testid: "ticket", movieId: movie.id } },
    poster(movie),
    el("div", { className: "ticket-body" },
      el("h2", { textContent: movie.title, dataset: { testid: "ticket-title" } }),
      el("p", { className: "facts", textContent: facts(movie) }),
      el("p", { className: "facts", textContent: names(movie.genreIds, options.genres) }),
      el("p", { className: "overview", textContent: movie.overview }),
      el("p", { textContent: platforms ? `İzlenebileceği yer: ${platforms}` : "Türkiye'de abonelikle izlenebilen bir platform bulunamadı." }),
      el("div", { className: "choices" },
        el("button", { className: "pass", textContent: "Geç", dataset: { testid: "pass" }, onclick: () => vote(movie.id, false) }),
        el("button", { className: "like", textContent: "İzlerim", dataset: { testid: "like" }, onclick: () => vote(movie.id, true) }))));
}

function deckEnd() {
  return el("div", { className: "done", dataset: { testid: "deck-end" } },
    el("h2", { textContent: "Listedeki tüm filmleri oyladın" }),
    el("p", { textContent: room.hasMore ? "Grup hâlâ kararsızsa listeye yeni filmler ekle." : "Bu filtrelere uyan başka film yok. Odayı kuran kişi filtreleri değiştirebilir." }),
    room.hasMore ? el("button", { textContent: "Daha fazla film getir", dataset: { testid: "load-more" }, onclick: (event) => act(event.target, () => api("POST", `/rooms/${session.code}/movies`)) }) : null);
}

function resultRow({ movie, verdict, ballots }) {
  return el("li", { className: verdict === "MATCH" ? "match" : "", dataset: { testid: "result", movieId: movie.id, verdict } },
    el("div", {},
      el("h3", { textContent: movie.title }),
      el("p", { textContent: VERDICTS[verdict] })),
    el("button", { textContent: "İzledik", dataset: { testid: "watched" }, onclick: (event) => markWatched(event.target, movie) }),
    el("div", { className: "seats" }, ...ballots.map((ballot) => seat(ballot.nickname, ballot.liked))));
}

/** Rebuilds a region only when its data changed, so polling does not steal focus. */
function update(container, data, render) {
  const key = JSON.stringify(data);
  if (container.dataset.key === key) return;
  container.dataset.key = key;
  container.replaceChildren(...render());
}

function renderRoom() {
  $("[data-testid=room-name]").textContent = room.name;
  $("[data-testid=room-code]").textContent = room.code;
  update($("#members"), room.members, () => room.members.map((member) => {
    const item = el("li", { dataset: { testid: "member" } });
    const chair = el("span", { className: "seat like", textContent: [...member.nickname][0].toLocaleUpperCase("tr"), ariaHidden: "true" });
    item.append(chair, member.nickname, el("small", { textContent: `${member.voteCount} oy` }));
    return item;
  }));
  const next = room.deck[0];
  update($("#ticket"), next ?? { hasMore: room.hasMore }, () => [next ? ticket(next) : deckEnd()]);
  update($("#results"), room.results, () => room.results.length
    ? room.results.map(resultRow)
    : [el("p", { className: "empty-note", textContent: "Henüz öne çıkan film yok. İlk beğeniler gelince burada sıralanır." })]);
  update($("#watched"), room.watched, () => room.watched.length
    ? [el("h3", { textContent: "Birlikte izlediklerimiz" }), el("p", { textContent: room.watched.map((movie) => movie.title).join(", "), dataset: { testid: "watched-list" } })]
    : []);
  $("#undo").hidden = lastVotedId == null;
  $("#filter-panel").hidden = !room.me.host;
}

/* Room actions */

async function refresh() {
  const current = session;
  const view = await api("GET", `/rooms/${current.code}`);
  if (current !== session) return;
  room = view;
  renderRoom();
}

async function act(button, action) {
  $("#room-error").textContent = "";
  if (button) button.disabled = true;
  try {
    await action();
    await refresh();
  } catch (failure) {
    $("#room-error").textContent = failure.message;
  } finally {
    if (button) button.disabled = false;
  }
}

function vote(movieId, liked) {
  document.querySelectorAll(".choices button").forEach((button) => { button.disabled = true; });
  return act(null, async () => {
    await api("PUT", `/rooms/${session.code}/votes/${movieId}`, { liked });
    lastVotedId = movieId;
  }).finally(() => document.querySelectorAll(".choices button").forEach((button) => { button.disabled = false; }));
}

function markWatched(button, movie) {
  if (!confirm(`"${movie.title}" izlendi olarak işaretlensin mi? Bir daha önerilmez.`)) return;
  act(button, () => api("PUT", `/rooms/${session.code}/watched/${movie.id}`));
  if (lastVotedId === movie.id) lastVotedId = null;
}

async function poll() {
  const current = session;
  try {
    await refresh();
    if ($("#room-error").dataset.source === "poll") {
      $("#room-error").textContent = "";
      delete $("#room-error").dataset.source;
    }
  } catch (failure) {
    $("#room-error").textContent = failure.message;
    $("#room-error").dataset.source = "poll";
  }
  if (current === session) pollTimer = setTimeout(poll, POLL_INTERVAL_MS);
}

/* Navigation: "#ABC123" is a room, anything else is the landing page. */

function show(id) {
  for (const main of document.querySelectorAll("main")) main.hidden = main.id !== id;
}

async function enterRoom(code, token) {
  saveToken(code, token);
  session = { code, token };
  lastVotedId = null;
  await refresh();
  fillFilters($("#filter-form"), room.filters);
  show("room");
  if (location.hash !== `#${code}`) history.pushState(null, "", `#${code}`);
  document.title = `${room.name} | WatchTogether`;
  clearTimeout(pollTimer);
  pollTimer = setTimeout(poll, POLL_INTERVAL_MS);
}

async function route() {
  clearTimeout(pollTimer);
  session = null;
  document.title = "WatchTogether";
  const code = location.hash.slice(1).toUpperCase();
  const token = code && readToken(code);
  if (token) {
    try {
      await enterRoom(code, token);
      return;
    } catch (failure) {
      session = null;
      $("#join-form .error").textContent = failure.message;
    }
  }
  $("#join-form").elements.code.value = code;
  show("landing");
  if (code) $("#join-form").elements.nickname.focus();
}

async function start() {
  try {
    options = await api("GET", "/catalog/options");
  } catch (failure) {
    $("#create-form .error").textContent = failure.message;
  }
  document.querySelectorAll(".filters").forEach(buildFilters);
  $("#attribution").textContent = options.demo
    ? "Demo kataloğu: platform bilgileri örnektir. Gerçek veriler için TMDB erişim anahtarı tanımla."
    : "Film verileri TMDB'den, platform bilgileri JustWatch'tan alınır. Bu ürün TMDB API'sini kullanır ancak TMDB tarafından onaylanmamıştır.";

  onSubmit($("#create-form"), async (form) => {
    const created = await api("POST", "/rooms", {
      name: form.elements.name.value, nickname: form.elements.nickname.value, filters: readFilters(form),
    });
    await enterRoom(created.code, created.memberToken);
  });
  onSubmit($("#join-form"), async (form) => {
    const code = form.elements.code.value.trim().toUpperCase();
    const joined = await api("POST", `/rooms/${encodeURIComponent(code)}/members`, { nickname: form.elements.nickname.value });
    await enterRoom(joined.code, joined.memberToken);
  });
  onSubmit($("#filter-form"), async (form) => {
    await api("PUT", `/rooms/${session.code}/filters`, readFilters(form));
    await refresh();
    $("#filter-panel").open = false;
  });
  $("#undo").onclick = (event) => act(event.target, async () => {
    await api("DELETE", `/rooms/${session.code}/votes/${lastVotedId}`);
    lastVotedId = null;
  });
  $("#copy-link").onclick = async () => {
    const note = $("#copy-link small");
    try {
      await navigator.clipboard.writeText(location.href);
      note.textContent = "Bağlantı kopyalandı";
    } catch {
      note.textContent = "Kopyalanamadı, kodu elle paylaş";
    }
    setTimeout(() => { note.textContent = "Davet bağlantısını kopyala"; }, 2000);
  };
  addEventListener("hashchange", route);
  addEventListener("popstate", route);
  await route();
}

start();
