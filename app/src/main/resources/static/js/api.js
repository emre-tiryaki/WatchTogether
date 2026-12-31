const TIMEOUT_MS = 30000;

/** The API answers in English. The first match wins. */
const MESSAGES = [
  [/^Wrong username or password/, "Kullanıcı adı veya parola yanlış."],
  [/^Login is unavailable/, "Şu anda giriş yapılamıyor. Biraz sonra tekrar dene."],
  [/^Username is already taken/, "Bu kullanıcı adı alınmış. Başka bir ad dene."],
  [/^Username must be/, "Kullanıcı adı 3-20 karakter olmalı ve yalnızca İngilizce harf, rakam veya _ içermeli."],
  [/^Password must be .*byte/i, "Parola çok uzun. Türkçe harfler ve emojiler birden çok karakter sayılır."],
  [/^Password must be/, "Parola 6-72 karakter olmalı."],
  [/^Room not found/, "Bu kodla bir oda yok. Kodu kontrol et."],
  [/^Room is full/, "Bu oda dolu."],
  [/^Room has already started/, "Bu odada oylama çoktan başlamış."],
  [/^You are not a member/, "Bu odanın üyesi değilsin."],
  [/^Only the host can remove/, "Üyeleri yalnızca odayı kuran çıkarabilir."],
  [/^Member not found/, "Bu kişi artık odada değil."],
  [/^Room has already finished/, "Bu odada oylama bitti."],
  [/^Too many login attempts/, "Çok fazla hatalı deneme yapıldı. 15 dakika sonra tekrar dene."],
  [/^Only the host/, "Oylamayı yalnızca odayı kuran başlatabilir."],
  [/^At least \d+ members/, "Başlatmak için en az iki kişi gerekiyor."],
  [/^No movies available/, "Bu gruba uygun film bulunamadı. Zevk profillerinizi değiştirip tekrar deneyin."],
  [/^At most \d+ movies/, "Bir listeye en fazla 100 film ekleyebilirsin."],
];
const BY_STATUS = {
  401: "Oturumun sona erdi. Yeniden giriş yap.",
  403: "Bu işlem için iznin yok. Sayfayı yenileyip tekrar dene.",
  404: "Aradığın şey bulunamadı.",
  409: "Bu sırada bir şey değişti. Tekrar dene.",
  503: "Film servisi şu anda yanıt vermiyor. Biraz sonra tekrar dene.",
};
const UNKNOWN = "Bir şeyler ters gitti. Biraz sonra tekrar dene.";

/** Carries a message for the user. The status is 0 when the server could not be reached. */
export class ApiError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

let page = { user: () => null, loginChanged: () => {} };

/**
 * All tabs of a browser share one login, so another tab can end or switch it.
 * @param app {user(): the user the page is showing, loginChanged(now): the login belongs to someone else, or nobody}
 */
export function watchLogin(app) {
  page = app;
}

function translate(status, message) {
  const known = MESSAGES.find(([pattern]) => pattern.test(message ?? ""));
  return known?.[1] ?? BY_STATUS[status] ?? UNKNOWN;
}

/** Read again for every request, because login and register replace the cookie. */
function csrfToken() {
  return document.cookie.split("; ").find((cookie) => cookie.startsWith("XSRF-TOKEN="))?.slice("XSRF-TOKEN=".length);
}

async function send(method, path, body) {
  const headers = {};
  if (method !== "GET") {
    if (!csrfToken()) { // Logout deletes the cookie.
      await fetch("/api/auth/csrf", { signal: AbortSignal.timeout(TIMEOUT_MS) });
    }
    headers["X-XSRF-TOKEN"] = csrfToken() ?? "";
  }
  if (body !== undefined) headers["Content-Type"] = "application/json";
  const response = await fetch(`/api${path}`, {
    method, headers, body: JSON.stringify(body), signal: AbortSignal.timeout(TIMEOUT_MS),
  });
  return { response, text: await response.text() };
}

async function request(method, path, body) {
  let answer;
  try {
    answer = await send(method, path, body);
  } catch {
    throw new ApiError(0, "Sunucuya ulaşılamıyor. Bağlantını kontrol edip tekrar dene.");
  }
  const { response, text } = answer;
  let json = null;
  try {
    json = JSON.parse(text);
  } catch { /* No body, or an error page of a proxy. */ }
  if (!response.ok) throw new ApiError(response.status, translate(response.status, json?.message));
  return json;
}

/** Calls an endpoint that needs a login. Changes are only made for the given user. Throws an ApiError. */
export async function api(method, path, body, user = page.user()) {
  if (method !== "GET") {
    const now = await currentUser();
    if (now?.id !== user?.id) {
      page.loginChanged(now);
      throw new ApiError(401, now ? "Başka bir kullanıcı giriş yaptığı için bu işlem yapılmadı." : BY_STATUS[401]);
    }
  }
  try {
    return await request(method, path, body);
  } catch (error) {
    if (error.status === 401) page.loginChanged(null);
    throw error;
  }
}

/** The logged-in user, or null. */
export async function currentUser() {
  try {
    return await request("GET", "/auth/me");
  } catch (error) {
    if (error.status === 401) return null;
    throw error;
  }
}

export const login = (username, password) => request("POST", "/auth/login", { username, password });
export const register = (username, password) => request("POST", "/auth/register", { username, password });
export const logout = () => request("POST", "/auth/logout");

let genreRequest;

/** All genres, loaded once. The list is empty while the movie service is down, so an empty one is not kept. */
export function genres() {
  genreRequest ??= api("GET", "/genres").then((all) => {
    if (!all.length) genreRequest = undefined;
    return all;
  }).catch((error) => {
    genreRequest = undefined;
    throw error;
  });
  return genreRequest;
}
