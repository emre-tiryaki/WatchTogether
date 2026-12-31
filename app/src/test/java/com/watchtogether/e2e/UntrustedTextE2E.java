package com.watchtogether.e2e;

import com.watchtogether.domain.User;
import com.watchtogether.movie.Movie;
import com.watchtogether.movie.MovieCatalog;
import com.watchtogether.movie.SeedMovieCatalog;
import com.watchtogether.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** Markup in movie data and usernames is shown as text and never runs. */
class UntrustedTextE2E extends BrowserTest {

    private static final String TITLE = "Evil <img src=x onerror=\"window.hacked=1\">";
    private static final String OVERVIEW = "<script>window.hacked=1</script><b>bold</b>";
    private static final String GENRE = "<i>Genre</i>";
    private static final String USERNAME = "<b id=injected>x</b>";

    @Autowired
    private UserRepository users;
    @Autowired
    private PasswordEncoder encoder;

    @TestConfiguration
    static class EvilCatalog {

        @Bean
        @Primary
        MovieCatalog evilMovies(ObjectMapper json) throws Exception {
            Movie movie = new Movie(1, TITLE, OVERVIEW, "javascript:window.hacked=1", 2000, List.of(1), 9.9);
            return new SeedMovieCatalog(json, new ByteArrayInputStream(json.writeValueAsBytes(Map.of(
                    "genres", List.of(Map.of("id", 1, "name", GENRE)), "movies", List.of(movie)))));
        }
    }

    @Test
    void markupStaysText() {
        users.save(new User(USERNAME, encoder.encode(Browser.PASSWORD)));
        Browser evil = browserOf(USERNAME);
        evil.open("/");
        evil.submitCredentials("#login-form", USERNAME, Browser.PASSWORD);
        evil.waitForText("#current-user", USERNAME);
        evil.click("#nav-profile");
        evil.waitForTexts("#genres span", GENRE);
        evil.type("#movie-search", "evil");
        evil.waitForTexts("#search-results .title", TITLE);
        evil.click("//*[@id='search-results']//button[normalize-space()='Beğendim']");
        evil.waitForTexts("#liked .title", TITLE);
        assertInert(evil);

        Browser bob = browser("bob").registered();
        evil.open("/#/");
        bob.joinRoom(evil.createRoom());
        bob.waitForTexts("#members .name", USERNAME, bob.username);
        evil.click("#start");
        evil.waitForText("#ticket h2", TITLE);
        assertThat(evil.text("#ticket")).contains(OVERVIEW, GENRE);
        assertInert(evil);
        evil.click("[data-choice=WANT]");
        evil.see("#waiting");
        bob.click("[data-choice=WANT]");

        bob.waitForText("#result-movie h2", TITLE);
        assertInert(bob);
    }

    private static void assertInert(Browser browser) {
        assertThat(browser.run("return window.hacked === undefined && document.querySelector("
                + "'#injected, main script, main i, [onerror]') === null")).isEqualTo(true);
    }
}
