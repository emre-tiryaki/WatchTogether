package com.watchtogether.e2e;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openqa.selenium.Dimension;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Selecting something, a message or the next movie must not move or resize what is around it. */
class SteadyLayoutE2E extends BrowserTest {

    @Test
    void aFailedLoginMovesNothing() {
        Browser alice = browser("alice");
        alice.open("/");
        alice.see("#login-form");
        String before = box(alice, "#login-form button") + box(alice, "#login-form h2");

        alice.submitCredentials("#login-form", alice.username, "wrong-password");
        alice.waitForText("#login-form .error", "Kullanıcı adı veya parola yanlış");

        assertThat(box(alice, "#login-form button") + box(alice, "#login-form h2")).isEqualTo(before);
    }

    @Test
    void theRegistrationStartsWhereTheLoginDid() {
        Browser alice = browser("alice");
        alice.open("/");
        alice.see("#login-form");
        String login = box(alice, "#login-form label");
        alice.click("#show-register");
        alice.see("#register-form");

        assertThat(top(alice, "#register-form label")).isEqualTo(login.split(" ")[1]);
    }

    @ParameterizedTest
    @ValueSource(ints = {500, 1280})
    void selectedGenresAndMoviesKeepTheirSize(int width) {
        Browser alice = browser("alice").askedForTaste();
        alice.driver.manage().window().setSize(new Dimension(width, 900));
        String genre = "#welcome-genres label:first-child";
        String before = box(alice, genre);
        alice.click(genre);
        alice.see("#welcome-genres input:checked + span");
        assertThat(box(alice, genre)).isEqualTo(before);

        alice.click("#welcome-genres-step button:not([type])");
        alice.see("#welcome-movies li");
        String button = "#welcome-movies li:first-child button";
        String last = "#welcome-movies li:last-child";
        before = box(alice, button) + box(alice, last);
        alice.click(button);
        alice.waitForText("#welcome-status", "1 film");
        assertThat(box(alice, button) + box(alice, last)).isEqualTo(before);
    }

    @ParameterizedTest
    @ValueSource(ints = {500, 1280})
    void theVoteButtonsStayInPlaceForEveryMovie(int width) {
        Browser alice = browser("alice").registered();
        Browser bob = browser("bob").registered();
        alice.driver.manage().window().setSize(new Dimension(width, 900));
        alice.run("""
                const realFetch = window.fetch;
                window.fetch = async (url, options) => {
                  const response = await realFetch(url, options);
                  if (!url.endsWith("/deck")) return response;
                  const movies = await response.json();
                  return new Response(JSON.stringify(movies.map((movie, i) =>
                    ({ ...movie, overview: "Uzun bir özet. ".repeat(1 + i * 40) }))));
                };""");
        bob.joinRoom(alice.createRoom());
        alice.click("#start");

        Set<String> places = new HashSet<>();
        for (int movie = 1; movie <= 4; movie++) {
            alice.waitForText("#ticket .position", movie + " / 20");
            places.add(box(alice, ".choices"));
            alice.vote("[data-choice=NO]");
        }
        assertThat(places).hasSize(1);
    }

    /** Left, top, width and height on the page, in whole pixels. */
    private static String box(Browser browser, String selector) {
        return (String) browser.run("const box = document.querySelector('" + selector + "').getBoundingClientRect();"
                + "return [box.left + scrollX, box.top + scrollY, box.width, box.height].map(Math.round).join(' ') + ';'");
    }

    private static String top(Browser browser, String selector) {
        return box(browser, selector).split(" ")[1];
    }
}
