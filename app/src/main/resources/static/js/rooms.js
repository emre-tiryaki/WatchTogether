import { api } from "./api.js";
import { $, el } from "./dom.js";
import { poster } from "./movie.js";

const STATUSES = { LOBBY: "Grup toplanıyor", SWIPING: "Oylama sürüyor", FINISHED: "Uygun film çıkmadı" };
const DATE = new Intl.DateTimeFormat("tr", { day: "numeric", month: "long" });

function roomItem({ code, status, createdAt, members, result }) {
  return el("li", {},
    result ? poster(result) : el("span", { className: "seat empty", ariaHidden: "true" }),
    el("div", {},
      el("a", { className: "title", href: `#/room/${code}` }, result?.title ?? STATUSES[status]),
      el("p", { className: "facts" }, `${code}, ${DATE.format(new Date(createdAt))}`),
      el("p", { className: "facts" }, members.join(", "))));
}

/** Fills the list of the user's rooms. It stays hidden while there are none, or when they cannot be loaded. */
export async function showRooms(current) {
  const section = $("#my-rooms");
  section.hidden = true;
  try {
    const rooms = await api("GET", "/rooms");
    if (!current()) return;
    $("#rooms").replaceChildren(...rooms.map(roomItem));
    section.hidden = !rooms.length;
  } catch { /* The rest of the screen works without the list. */ }
}
