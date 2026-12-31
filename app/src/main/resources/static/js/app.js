import { api, currentUser, login, logout, register, watchLogin } from "./api.js";
import { $, onSubmit, whileBusy } from "./dom.js";
import { openProfile, profileSaved } from "./profile.js";
import { openRoom } from "./room.js";
import { showRooms } from "./rooms.js";
import { openWelcome } from "./welcome.js";

const CODE = /^[a-z0-9]{6}$/i;

/** Null when nobody is logged in, undefined until the server has told. */
let user;
let leave = () => {};
/** Counts screen changes, so that a slow answer cannot bring back a screen the user has left. */
let visit = 0;

/** Shows one screen and moves the focus to its heading. */
function show(name, title) {
  for (const screen of document.querySelectorAll("main > section")) screen.hidden = screen.id !== `screen-${name}`;
  $("#account").hidden = !user;
  $("#current-user").textContent = user?.username ?? "";
  if (title) document.title = `${title} | WatchTogether`;
  if (name === "loading") return;
  scrollTo(0, 0);
  $(`#screen-${name} h1`).focus();
}

function fail(error, retry) {
  $("#error-text").textContent = error.message;
  $("#error-retry").onclick = retry;
  show("error", "Bir sorun çıktı");
}

/** The address decides the screen: #/room/CODE, #/profile, #/welcome or #/welcome/CODE, or the home screen. */
async function route() {
  leave();
  leave = () => {};
  const number = ++visit;
  const current = () => number === visit;
  const [, page, code] = location.hash.split("/");
  $("#notice").textContent = "";

  if (user === undefined) {
    show("loading");
    try {
      const now = await currentUser();
      if (!current()) return;
      user = now;
    } catch (error) {
      if (current()) fail(error, route);
      return;
    }
  }
  if (!user) {
    showLanding();
    $("#invite-note").hidden = page !== "room" || !CODE.test(code);
    $("#invite-note").textContent = `${code?.toUpperCase()} odasına davetlisin. Katılmak için giriş yap ya da kayıt ol.`;
  } else if (page === "room" && CODE.test(code)) {
    show("loading");
    leave = openRoom(code.toUpperCase(), user, {
      shown: () => show("room"),
      left: goHome,
      fail: (error) => {
        leave();
        fail(error, route);
      },
    });
  } else if (page === "room") {
    fail(new Error("Bu bağlantıdaki oda kodu geçersiz."), route);
  } else if (page === "profile") {
    show("loading");
    const owner = user;
    try {
      const close = await openProfile(owner, {
        current,
        loginChanged,
        failedLater: (message) => {
          if (user === owner) $("#notice").textContent = message;
        },
      });
      if (!current()) {
        close?.();
        return;
      }
      leave = close;
      show("profile", "Zevk profilim");
    } catch (error) {
      if (current()) fail(error, route);
    }
  } else if (page === "welcome") {
    show("loading");
    try {
      await openWelcome(user, {
        current,
        loginChanged,
        done: () => {
          history.replaceState(null, "", CODE.test(code) ? `#/room/${code}` : "#/");
          route();
        },
      });
      if (current()) show("welcome", "Zevkini tanıyalım");
    } catch (error) {
      if (current()) fail(error, route);
    }
  } else {
    showLanding();
  }
}

function showLanding() {
  $("#auth").hidden = Boolean(user);
  $("#home").hidden = !user;
  for (const error of document.querySelectorAll("#screen-landing .error")) error.textContent = "";
  show("landing", user ? "Oda kur ya da katıl" : "Giriş yap");
  const number = visit;
  if (user) showRooms(() => number === visit);
}

/** The login ended, or another tab logged in as someone else. Never acts for that user unasked. */
function loginChanged(now) {
  if (user?.id === now?.id) return;
  user = now;
  if (now) goHome();
  else route();
  $("#notice").textContent = now
    ? `Bu tarayıcıda artık ${now.username} olarak giriş yapılmış.` : "Oturumun sona erdi. Yeniden giriş yap.";
}

function goHome() {
  history.replaceState(null, "", "#/");
  route();
}

/** Waits for a new or joined room and opens it, unless the user has gone to another screen meanwhile. */
async function goToRoom(request) {
  const number = visit;
  const { code } = await request;
  if (number !== visit) return;
  $("#join-form").reset();
  location.hash = `#/room/${code}`;
}

function showForm(name) {
  for (const form of ["login", "register"]) $(`#${form}-form`).hidden = form !== name;
}

async function enter(credentials, action) {
  user = await action(credentials.username.value, credentials.password.value);
  $("#login-form").reset();
  $("#register-form").reset();
  showForm("login"); // For the next logout: now there is an account.
  route();
}

/** Creates the account and asks for the taste before the user goes on to the home screen or the room of the invite. */
async function signUp(username, password) {
  const created = await register(username, password);
  const [, page, code] = location.hash.split("/");
  const invited = page === "room" && CODE.test(code);
  // Joins now, because nobody can join once the host has started. The room screen joins again and shows any failure.
  if (invited) api("POST", `/rooms/${code.toUpperCase()}/join`, undefined, created).catch(() => {});
  history.replaceState(null, "", invited ? `#/welcome/${code}` : "#/welcome");
  return created;
}

/** Another tab can have switched the user while this one was in the background. */
async function checkLogin() {
  const shown = user;
  if (document.hidden || !shown) return;
  try {
    const now = await currentUser();
    if (user === shown) loginChanged(now);
  } catch { /* Changes check the login again. */ }
}

watchLogin({ user: () => user, loginChanged });
onSubmit($("#login-form"), (fields) => enter(fields, login));
onSubmit($("#register-form"), (fields) => enter(fields, signUp));
onSubmit($("#join-form"), async (fields) => {
  const code = fields.code.value.trim().toUpperCase();
  if (!CODE.test(code)) throw new Error("Oda kodu 6 harf ve rakamdan oluşur.");
  await goToRoom(api("POST", `/rooms/${code}/join`));
});
onSubmit($("#create-form"), () => goToRoom(api("POST", "/rooms")));
for (const name of ["login", "register"]) {
  $(`#show-${name}`).onclick = () => {
    showForm(name);
    $(`#${name}-form [name=username]`).focus();
  };
}
$("#logout").onclick = ({ currentTarget }) => whileBusy(currentTarget, async () => {
  try {
    await profileSaved(user);
    await logout();
    user = null;
    goHome();
  } catch (error) {
    $("#notice").textContent = error.message;
  }
});
addEventListener("hashchange", route);
for (const link of document.querySelectorAll('a[href^="#/"]')) {
  link.addEventListener("click", () => {
    // Opening the profile again would clear the typed search.
    if (!$("#screen-profile").hidden) return;
    if (location.hash === link.hash) route(); // The address stays the same, so there is no hashchange.
  });
}
document.addEventListener("visibilitychange", checkLogin);
// shortcut: a window that is visible but not focused notices another login only at its next change or focus,
// upgrade to a BroadcastChannel if people use windows side by side.
addEventListener("focus", checkLogin);
route();
