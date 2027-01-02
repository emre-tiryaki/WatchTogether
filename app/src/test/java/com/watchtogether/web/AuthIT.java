package com.watchtogether.web;

import com.watchtogether.repository.UserRepository;
import com.watchtogether.security.LoginThrottle;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The real filter chain, with CSRF tokens handled the way the browser frontend does it. MockMvc covers the logic;
 * the tests that need cookie attributes or the servlet container's error page go over HTTP.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:auth-it;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class AuthIT {

    private static final String REGISTER = "/api/auth/register";
    private static final String LOGIN = "/api/auth/login";
    private static final String LOGOUT = "/api/auth/logout";
    private static final String ME = "/api/auth/me";
    private static final String CSRF = "/api/auth/csrf";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TestRestTemplate http;
    @SpyBean
    private UserRepository users;

    @Test
    void registerCreatesTheAccountAndLogsIn() throws Exception {
        MvcResult result = send(REGISTER, credentials("reg_ok", "secret1"), new MockHttpSession())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.username").value("reg_ok"))
                .andReturn();

        mvc.perform(get(ME).session(session(result)))
                .andExpect(status().isOk())
                .andExpect(content().json(result.getResponse().getContentAsString(), true));
    }

    @Test
    void loginIgnoresCaseAndSurvivesLogout() throws Exception {
        MockHttpSession first = register("Flow_User");

        send(LOGOUT, "", first).andExpect(status().isNoContent()).andExpect(cookie().maxAge("XSRF-TOKEN", 0));
        assertThat(first.isInvalid()).isTrue();

        MvcResult login = send(LOGIN, credentials("fLOW_uSER", "secret1"), new MockHttpSession())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("Flow_User"))
                .andReturn();
        mvc.perform(get(ME).session(session(login))).andExpect(status().isOk());
    }

    @Test
    void registerAndLoginChangeTheSessionId() throws Exception {
        MockHttpSession session = new MockHttpSession();
        String anonymousId = session.getId();

        send(REGISTER, credentials("fixation", "secret1"), session).andExpect(status().isCreated());
        String registeredId = session.getId();
        send(LOGIN, credentials("fixation", "secret1"), session).andExpect(status().isOk());

        assertThat(registeredId).isNotEqualTo(anonymousId);
        assertThat(session.getId()).isNotEqualTo(registeredId);
    }

    @Test
    void loginReplacesTheCsrfToken() throws Exception {
        MockHttpSession session = register("csrf_rotate");
        Cookie before = csrfCookie();

        MvcResult login = mvc.perform(withCsrf(post(LOGIN), before).session(session)
                        .contentType(MediaType.APPLICATION_JSON).content(credentials("csrf_rotate", "secret1")))
                .andExpect(status().isOk()).andReturn();

        // The old cookie is cleared first; a browser keeps the last value.
        List<Cookie> cookies = Arrays.stream(login.getResponse().getCookies())
                .filter(c -> c.getName().equals("XSRF-TOKEN")).toList();
        Cookie after = cookies.get(cookies.size() - 1);
        assertThat(after.getValue()).isNotEmpty().isNotEqualTo(before.getValue());
        mvc.perform(withCsrf(post(LOGOUT), after).session(session)).andExpect(status().isNoContent());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"username\":\"bad_creds\",\"password\":\"wrong-password\"}",
            "{\"username\":\"nobody_here\",\"password\":\"secret1\"}",
            "{\"username\":\"bad_creds\"}",
            "{\"username\":\"bad_creds\",\"password\":null}",
            "{\"password\":\"secret1\"}",
            "{\"username\":\"\",\"password\":\"\"}",
            "{}"})
    void badCredentialsAreUnauthorized(String body) throws Exception {
        if (!users.existsByUsernameIgnoreCase("bad_creds")) {
            register("bad_creds");
        }
        MockHttpSession session = new MockHttpSession();

        expectError(send(LOGIN, body, session), 401, "Unauthorized", LOGIN);

        mvc.perform(get(ME).session(session)).andExpect(status().isUnauthorized());
    }

    @Test
    void guessingAPasswordIsStopped() throws Exception {
        register("guess_me");
        for (int i = 0; i < LoginThrottle.MAX_FAILURES; i++) {
            send(LOGIN, credentials("guess_me", "wrong-" + i), new MockHttpSession()).andExpect(status().isUnauthorized());
        }

        expectError(send(LOGIN, credentials("guess_me", "secret1"), new MockHttpSession()),
                429, "Too Many Requests", LOGIN);
    }

    @Test
    void databaseFailureDuringLoginIsAServerErrorWithoutDetails() throws Exception {
        doThrow(new DataAccessResourceFailureException("db-host refused"))
                .when(users).findByUsernameIgnoreCase("db_down");

        expectError(send(LOGIN, credentials("db_down", "secret1"), new MockHttpSession()),
                500, "Internal Server Error", LOGIN)
                .andExpect(jsonPath("$.message").value("Login is unavailable, try again later"));
    }

    @ParameterizedTest
    @ValueSource(strings = {ME, "/api/profile", "/api/rooms/ABC123", "/api/movies/search", "/api/genres",
            "/api/unknown", "/ws", "/ws/info", "/unlisted", "/error", "/actuator", "/actuator/env"})
    void everythingElseNeedsLogin(String path) throws Exception {
        expectError(mvc.perform(get(path).accept(MediaType.TEXT_HTML)), 401, "Unauthorized", path)
                .andExpect(header().doesNotExist("Location"))
                .andExpect(header().doesNotExist("WWW-Authenticate"));
    }

    @Test
    void anonymousPostWithCsrfTokenStillNeedsLogin() throws Exception {
        expectError(send("/api/rooms", "", new MockHttpSession()), 401, "Unauthorized", "/api/rooms");
    }

    @ParameterizedTest
    @ValueSource(strings = {REGISTER, LOGIN, LOGOUT, "/api/rooms"})
    void postWithoutCsrfTokenIsForbidden(String path) throws Exception {
        expectError(mvc.perform(post(path).cookie(csrfCookie()).contentType(MediaType.APPLICATION_JSON)
                .content(credentials("no_csrf", "secret1"))), 403, "Forbidden", path);

        assertThat(users.existsByUsernameIgnoreCase("no_csrf")).isFalse();
    }

    @Test
    void postWithWrongCsrfTokenIsForbidden() throws Exception {
        expectError(mvc.perform(post(LOGIN).cookie(csrfCookie()).header("X-XSRF-TOKEN", "forged")
                .contentType(MediaType.APPLICATION_JSON).content("{}")), 403, "Forbidden", LOGIN);
    }

    /** Checks access only: the frontend and some controllers are not part of this layer. */
    @ParameterizedTest
    @ValueSource(strings = {"/", "/index.html", "/app.js", "/style.css", "/favicon.ico", "/js/app.js",
            "/css/style.css", "/fonts/a.woff2", "/images/a.png", "/assets/a.svg",
            "/api/version", "/actuator/health", "/actuator/info", CSRF})
    void publicPathsNeedNoLogin(String path) {
        assertThat(http.getForEntity(path, String.class).getStatusCode())
                .isNotIn(HttpStatus.UNAUTHORIZED, HttpStatus.FORBIDDEN);
    }

    @Test
    void sessionCookieIsHiddenFromJavaScriptAndCsrfCookieIsNot() {
        String token = setCookie(http.getForEntity(CSRF, Void.class), "XSRF-TOKEN");
        assertThat(token).contains("Path=/", "SameSite=Lax").doesNotContain("HttpOnly");

        ResponseEntity<String> registered = postOverHttp(REGISTER, credentials("cookie_user", "secret1"), token);

        assertThat(registered.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(setCookie(registered, "JSESSIONID")).contains("HttpOnly", "SameSite=Lax");
    }

    /** The container's error dispatch must not be turned into a 401. */
    @Test
    void malformedJsonIsBadRequest() {
        String token = setCookie(http.getForEntity(CSRF, Void.class), "XSRF-TOKEN");

        assertThat(postOverHttp(LOGIN, "{", token).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    private MockHttpSession register(String username) throws Exception {
        return session(send(REGISTER, credentials(username, "secret1"), new MockHttpSession())
                .andExpect(status().isCreated()).andReturn());
    }

    private ResultActions send(String path, String body, MockHttpSession session) throws Exception {
        return mvc.perform(withCsrf(post(path), csrfCookie()).session(session)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder request, Cookie token) {
        return request.cookie(token).header("X-XSRF-TOKEN", token.getValue());
    }

    private Cookie csrfCookie() throws Exception {
        return mvc.perform(get(CSRF)).andExpect(status().isNoContent()).andReturn().getResponse().getCookie("XSRF-TOKEN");
    }

    private static ResultActions expectError(ResultActions result, int status, String error, String path)
            throws Exception {
        return result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.error").value(error))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.path").value(path))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    private ResponseEntity<String> postOverHttp(String path, String body, String csrfSetCookie) {
        String pair = csrfSetCookie.split(";")[0];
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.add(HttpHeaders.COOKIE, pair);
        headers.add("X-XSRF-TOKEN", pair.substring(pair.indexOf('=') + 1));
        return http.postForEntity(path, new HttpEntity<>(body, headers), String.class);
    }

    private static String setCookie(ResponseEntity<?> response, String name) {
        return response.getHeaders().getOrDefault(HttpHeaders.SET_COOKIE, List.of()).stream()
                .filter(c -> c.startsWith(name + "=")).findFirst().orElseThrow();
    }

    private static MockHttpSession session(MvcResult result) {
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private static String credentials(String username, String password) {
        return "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}";
    }
}
