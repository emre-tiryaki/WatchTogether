package com.watchtogether.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.watchtogether.PostgresConfiguration;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;

/** Each group member uses a separate Chrome session against the running application. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = "tmdb.token=")
@Import(PostgresConfiguration.class)
class GroupMovieNightE2E {

    private final List<Browser> browsers = new ArrayList<>();

    @Value("${local.server.port}")
    private int port;

    @AfterEach
    void closeBrowsers(TestInfo test) {
        String name = test.getTestMethod().orElseThrow().getName();
        for (int i = 0; i < browsers.size(); i++) {
            try (Browser browser = browsers.get(i)) {
                browser.screenshot(Path.of("target", "screenshots", name + "-member" + (i + 1) + ".png"));
            }
        }
    }

    @Test
    @DisplayName("Create a room, a friend joins, both like the same movie and both see the match")
    void findMatch() {
        Browser ali = createRoom("Ali");
        Browser banu = joinRoom(ali, "Banu");
        ali.awaitCount("member", 2);
        String movie = ali.topMovieId();

        ali.voteOnTop(true);
        banu.awaitVerdict(movie, "NO_OBJECTION");
        assertThat(banu.topMovieId()).isEqualTo(movie);
        banu.voteOnTop(true);

        banu.awaitVerdict(movie, "MATCH");
        ali.awaitVerdict(movie, "MATCH");
    }

    @Test
    @DisplayName("One pass prevents a match, and taking it back reopens the movie")
    void passAndUndo() {
        Browser ali = createRoom("Ali");
        Browser banu = joinRoom(ali, "Banu");
        String movie = ali.topMovieId();
        ali.voteOnTop(true);
        banu.awaitVerdict(movie, "NO_OBJECTION");

        banu.voteOnTop(false);
        banu.awaitNoResult(movie);
        ali.awaitNoResult(movie);

        banu.click("undo");
        ali.awaitVerdict(movie, "NO_OBJECTION");
    }

    @Test
    @DisplayName("A movie marked as watched moves from the results to the watched list")
    void markWatched() {
        Browser ali = createRoom("Ali");
        String movie = ali.topMovieId();
        String title = ali.text("ticket-title");
        ali.voteOnTop(true);
        ali.awaitVerdict(movie, "NO_OBJECTION");

        ali.click("watched");
        ali.acceptDialog();

        ali.awaitNoResult(movie);
        assertThat(ali.text("watched-list")).contains(title);
    }

    @Test
    @DisplayName("Only the host can change the filters, and the deck follows them")
    void changeFilters() {
        Browser ali = createRoom("Ali");
        Browser banu = joinRoom(ali, "Banu");
        assertThat(banu.isDisplayed("filters-toggle")).isFalse();
        assertThat(ali.text("ticket-title")).isEqualTo("Inception");

        ali.click("filters-toggle");
        ali.fillByName("filter-form", "maxRuntime", "85");
        ali.click("filters-submit");

        ali.awaitHidden("filters-submit");
        assertThat(ali.text("ticket-title")).isEqualTo("Toy Story");
    }

    @Test
    @DisplayName("Joining with a wrong code shows what went wrong")
    void wrongCode() {
        Browser ali = browser();
        ali.open(url());
        ali.type("join-code", "XXXXXX");
        ali.type("join-nickname", "Ali");
        ali.click("join-submit");

        assertThat(ali.text("join-error")).contains("Bu kodla bir oda bulunamadı");
    }

    private Browser createRoom(String nickname) {
        Browser browser = browser();
        browser.open(url());
        browser.type("create-name", "Cuma gecesi");
        browser.type("create-nickname", nickname);
        browser.click("create-submit");
        browser.visible("ticket");
        return browser;
    }

    private Browser joinRoom(Browser host, String nickname) {
        Browser browser = browser();
        browser.open(url() + "#" + host.text("room-code"));
        browser.type("join-nickname", nickname);
        browser.click("join-submit");
        browser.visible("ticket");
        return browser;
    }

    private Browser browser() {
        Browser browser = new Browser();
        browsers.add(browser);
        return browser;
    }

    private String url() {
        return "http://localhost:" + port + "/";
    }
}
