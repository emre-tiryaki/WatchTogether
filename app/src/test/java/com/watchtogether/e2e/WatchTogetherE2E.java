package com.watchtogether.e2e;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.watchtogether.domain.User;
import com.watchtogether.movie.MovieCatalog;
import com.watchtogether.movie.SeedMovieCatalog;
import com.watchtogether.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.Dimension;
import org.openqa.selenium.Keys;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;

/** The user journeys in real browsers, against the real server with H2 and a small catalog with two westerns. */
class WatchTogetherE2E extends BrowserTest {

    private static final String TITLE = "#ticket h2";
    private static final String WANT = "[data-choice=WANT]";
    private static final String MAYBE = "[data-choice=MAYBE]";
    private static final String WATCHED = "[data-choice=WATCHED]";
    private static final String NO = "[data-choice=NO]";
    private static final String COMEDY = "//*[@id='genres']//label[normalize-space()='Komedi']";
    private static final String WELCOME_WESTERN = "//*[@id='welcome-genres']//label[normalize-space()='Vahşi Batı']";
    private static final String MEMBER_NAMES = "#members .name";
    private static final String MEMBER_STATES = "#members .state";

    @Autowired
    private UserRepository users;

    @TestConfiguration
    static class SmallCatalog {

        @Bean
        @Primary
        MovieCatalog smallCatalog(ObjectMapper json) {
            return new SeedMovieCatalog(json, WatchTogetherE2E.class.getResourceAsStream("/movies-e2e.json"));
        }
    }

    @Test
    void registersLogsOutAndLogsInAgain() {
        Browser alice = browser("alice").registered();
        assertThat(alice.text("#current-user")).isEqualTo(alice.username);

        alice.click("#logout");
        alice.submitCredentials("#login-form", alice.username, "wrong-password");
        alice.waitForText("#login-form .error", "Kullanıcı adı veya parola yanlış");
        alice.submitCredentials("#login-form", alice.username, Browser.PASSWORD);
        alice.see("#home");

        alice.reload();
        alice.see("#home");
    }

    @Test
    void registrationErrorsAreInTurkish() {
        Browser alice = browser("alice").registered();
        alice.click("#logout");
        alice.click("#show-register");

        alice.submitCredentials("#register-form", alice.username, Browser.PASSWORD);
        alice.waitForText("#register-form .error", "Bu kullanıcı adı alınmış");
        alice.submitCredentials("#register-form", "çilek", Browser.PASSWORD);
        alice.waitForText("#register-form .error", "Kullanıcı adı 3-20 karakter olmalı");
        alice.submitCredentials("#register-form", "somebody", "short");
        alice.waitForText("#register-form .error", "Parola 6-72 karakter olmalı");
        alice.submitCredentials("#register-form", "somebody", "ş".repeat(37)); // 74 bytes
        alice.waitForText("#register-form .error", "Parola çok uzun");
    }

    @Test
    void aNewUserTellsTheirTaste() {
        Browser alice = browser("alice").askedForTaste();
        alice.click(WELCOME_WESTERN);
        alice.click("#welcome-genres-step button:not([type])");
        alice.see("#welcome-movies li");
        assertThat(alice.texts("#welcome-movies .title"))
                .containsExactlyInAnyOrder("The Good, the Bad and the Ugly", "Django Unchained");

        alice.click(welcomeButton("Django Unchained", "Beğendim"));
        alice.click(welcomeButton("The Good, the Bad and the Ugly", "İzledim"));
        alice.waitForText("#welcome-status", "2 film");
        alice.click("#welcome-more");
        alice.see("#welcome-movies [aria-pressed=true]");
        alice.click("#welcome-movies-step button:not([type])");

        alice.see("#home");
        alice.click("#nav-profile");
        alice.waitForTexts("#genres :checked + span", "Vahşi Batı");
        alice.waitForTexts("#liked .title", "Django Unchained");
        alice.waitForTexts("#watched .title", "The Good, the Bad and the Ugly");
    }

    @Test
    void theTasteIsAskedOnlyAfterTheRegistration() {
        Browser alice = browser("alice").registered();
        alice.click("#logout");
        alice.submitCredentials("#login-form", alice.username, Browser.PASSWORD);
        alice.see("#home");
    }

    @Test
    void chosenGenresAreKeptWhenTheMoviesAreSkipped() {
        Browser alice = browser("alice").askedForTaste();
        alice.click(WELCOME_WESTERN);
        alice.click("#welcome-genres-step button:not([type])");
        alice.click("#welcome-movies-step [data-skip]");

        alice.see("#home");
        alice.click("#nav-profile");
        alice.waitForTexts("#genres :checked + span", "Vahşi Batı");
    }

    @Test
    void theTasteCanBeSentAgainAfterAFailure() {
        Browser alice = browser("alice").askedForTaste();
        alice.click(WELCOME_WESTERN);
        alice.run("window.failing = '/api/profile'");
        alice.click("#welcome-genres-step button:not([type])");
        alice.waitForText("#welcome-genres-step .error", "Film servisi şu anda yanıt vermiyor");

        alice.run("window.failing = '/suggestions'");
        alice.click("#welcome-genres-step button:not([type])");
        alice.waitForText("#welcome-status", "Film servisi şu anda yanıt vermiyor");
        alice.run("window.failing = null");
        alice.click("#welcome-more");
        alice.see("#welcome-movies li");
    }

    @Test
    void profileIsSavedAndRestored() {
        Browser alice = browser("alice").registered();
        alice.click("#nav-profile");
        alice.click(COMEDY);
        alice.type("#movie-search", "matrix");
        alice.click("//*[@id='search-results']//button[normalize-space()='Beğendim']");
        alice.type("#movie-search", "titanic");
        alice.waitForTexts("#search-results .title", "Titanic");
        alice.click("//*[@id='search-results']//button[normalize-space()='İzledim']");
        alice.waitForTexts("#watched .title", "Titanic");
        alice.waitForText("#save-status", "Kaydedildi");

        alice.reload();
        alice.waitForTexts("#genres :checked + span", "Komedi");
        alice.waitForTexts("#liked .title", "The Matrix");
        alice.waitForTexts("#watched .title", "Titanic");

        alice.click("#liked button");
        alice.see("#liked-empty");
        alice.waitForText("#save-status", "Kaydedildi");
        alice.reload();
        alice.waitForTexts("#watched .title", "Titanic");
        alice.see("#liked-empty");
        alice.waitForTexts("#genres :checked + span", "Komedi");
    }

    @Test
    void aMovieTheCatalogCannotLoadStaysSaved() {
        Browser alice = browser("alice").registered();
        User user = users.findByUsernameIgnoreCase(alice.username).orElseThrow();
        user.updateTaste(Set.of(), Set.of(999999L), Set.of());
        users.save(user);
        alice.click("#nav-profile");
        alice.waitForTexts("#liked .title", "Film #999999");

        alice.click(COMEDY);
        alice.waitForText("#save-status", "Kaydedildi");
        alice.reload();
        alice.waitForTexts("#genres :checked + span", "Komedi");
        alice.waitForTexts("#liked .title", "Film #999999");
    }

    @Test
    void aRefusedChangeIsUndoneAndDoesNotBlockTheLogout() {
        Browser alice = browser("alice").registered();
        User user = users.findByUsernameIgnoreCase(alice.username).orElseThrow();
        user.updateTaste(Set.of(), LongStream.range(900000, 900100).boxed().collect(Collectors.toSet()), Set.of());
        users.save(user);
        alice.click("#nav-profile");
        alice.type("#movie-search", "matrix");
        alice.click("//*[@id='search-results']//button[normalize-space()='Beğendim']");
        alice.waitForText("#profile-error", "Bir listeye en fazla 100 film ekleyebilirsin");
        assertThat(alice.texts("#liked .title")).hasSize(100).doesNotContain("The Matrix");

        alice.click("#logout");

        alice.see("#login-form");
    }

    @Test
    void failedSaveKeepsTheChoicesForAnotherTry() {
        Browser alice = browser("alice").registered();
        alice.click("#nav-profile");
        alice.see("#genres");
        alice.run("window.failing = '/api/profile'");
        alice.click(COMEDY);
        alice.waitForText("#profile-error", "Film servisi şu anda yanıt vermiyor");
        alice.waitForTexts("#genres :checked + span", "Komedi");

        alice.run("window.failing = null");
        alice.click("#profile-retry");
        alice.waitForText("#save-status", "Kaydedildi");
        alice.reload();
        alice.waitForTexts("#genres :checked + span", "Komedi");
    }

    @Test
    void failedSaveIsNotLostAfterLeavingTheProfile() {
        Browser alice = browser("alice").registered();
        alice.click("#nav-profile");
        alice.see("#genres");
        alice.run("""
                const realFetch = window.fetch;
                window.fetch = (url, options) => options?.method !== "PUT" ? realFetch(url, options)
                  : new Promise((resolve) => window.failSave = () => {
                      window.fetch = realFetch;
                      resolve(new Response("{}", { status: 503 }));
                    });""");
        alice.click(COMEDY);
        alice.until(d -> alice.run("return Boolean(window.failSave)").equals(true));
        alice.click(".brand");
        alice.see("#home");
        alice.run("window.failSave()");
        alice.waitForText("#notice", "son değişiklikler kaydedilmedi");

        alice.click("#logout");
        alice.waitForText("#notice", "tekrar çıkış yap");
        alice.click("#nav-profile");
        alice.see("#profile-retry");
        alice.waitForTexts("#genres :checked + span", "Komedi");

        alice.switchUser(uniqueName("bob"));
        alice.click("#nav-profile");
        alice.see("#genres");
        assertThat(alice.texts("#genres :checked + span")).isEmpty();
        assertThat(alice.driver.findElement(By.id("profile-retry")).isDisplayed()).isFalse();
    }

    @Test
    void unsavedChoicesCanBeSavedAfterReopeningTheProfile() {
        Browser alice = browser("alice").registered();
        alice.click("#nav-profile");
        alice.see("#genres");
        alice.run("window.failing = '/api/profile'");
        alice.click(COMEDY);
        alice.see("#profile-retry");
        alice.click(".brand");
        alice.see("#home");
        alice.run("window.failing = null");

        alice.click("#nav-profile");
        alice.waitForText("#profile-error", "Film servisi şu anda yanıt vermiyor");
        alice.click("#profile-retry");
        alice.waitForText("#save-status", "Kaydedildi");
        alice.reload();
        alice.waitForTexts("#genres :checked + span", "Komedi");
    }

    @Test
    void genresAreLoadedAgainAfterAnEmptyList() {
        Browser alice = browser("alice").registered();
        alice.reload(); // Forgets the genres that the questions after the registration have loaded.
        alice.see("#home");
        alice.run("""
                window.realFetch = window.fetch;
                window.fetch = (url, options) => url.includes("/genres")
                  ? Promise.resolve(new Response("[]")) : window.realFetch(url, options);""");
        alice.click("#nav-profile");
        alice.waitForText("#genres", "Türler şu anda yüklenemedi");

        alice.run("window.fetch = window.realFetch");
        alice.click(".brand");
        alice.see("#home");
        alice.click("#nav-profile");
        alice.see(COMEDY);
    }

    @Test
    void profileShowsWhatAnotherTabAdded() {
        Browser alice = browser("alice").registered();
        alice.click("#nav-profile");
        alice.see("#genres");
        String oldTab = alice.openNewTab();
        alice.click("#nav-profile");
        alice.type("#movie-search", "matrix");
        alice.click("//*[@id='search-results']//button[normalize-space()='Beğendim']");
        alice.waitForText("#save-status", "Kaydedildi");

        alice.driver.switchTo().window(oldTab);
        alice.waitForTexts("#liked .title", "The Matrix");
        alice.click(COMEDY);
        alice.waitForText("#save-status", "Kaydedildi");
        alice.reload();
        alice.waitForTexts("#liked .title", "The Matrix");
    }

    @Test
    void anOldTabShowsTheUserWhoLoggedInElsewhere() {
        Browser alice = browser("alice").registered();
        String bob = uniqueName("bob");
        String oldTab = alice.openNewTab();
        alice.switchUser(bob);

        alice.driver.switchTo().window(oldTab);

        alice.waitForText("#current-user", bob);
        alice.waitForText("#notice", bob);
    }

    @Test
    void anOldTabCannotChangeTheProfileOfAnotherUser() {
        Browser alice = browser("alice").registered();
        String bob = uniqueName("bob");
        alice.click("#nav-profile");
        alice.see("#genres");
        alice.run("window.ignored = ['visibilitychange', 'focus']"); // The page does not notice the other tab.
        String oldTab = alice.openNewTab();
        alice.switchUser(bob);
        alice.driver.switchTo().window(oldTab);
        assertThat(alice.text("#current-user")).isEqualTo(alice.username);

        alice.click(COMEDY);

        alice.waitForText("#notice", bob);
        alice.click("#nav-profile");
        alice.see("#genres");
        assertThat(alice.texts("#genres :checked + span")).isEmpty();
    }

    @Test
    void profileOfAnotherUserIsNotOpened() {
        Browser alice = browser("alice").registered();
        String bob = uniqueName("bob");
        alice.run("window.ignored = ['visibilitychange', 'focus']"); // The page does not notice the other tab.
        String oldTab = alice.openNewTab();
        alice.switchUser(bob);
        alice.driver.switchTo().window(oldTab);
        assertThat(alice.text("#current-user")).isEqualTo(alice.username);

        alice.click("#nav-profile");

        alice.waitForText("#notice", bob);
        alice.waitForText("#current-user", bob);
        alice.see("#home");
    }

    @Test
    void aWindowThatWasAlwaysVisibleCatchesUpWhenItGetsTheFocus() {
        Browser alice = browser("alice").registered();
        String bob = uniqueName("bob");
        alice.click("#nav-profile");
        alice.see("#genres");
        alice.run("window.ignored = ['visibilitychange']"); // As with two windows side by side.
        String oldWindow = alice.openNewTab();
        String newWindow = alice.driver.getWindowHandle();
        alice.click("#nav-profile");
        alice.click(COMEDY);
        alice.waitForText("#save-status", "Kaydedildi");

        alice.driver.switchTo().window(oldWindow);
        alice.run("window.dispatchEvent(new Event('focus'))");
        alice.waitForTexts("#genres :checked + span", "Komedi");

        alice.driver.switchTo().window(newWindow);
        alice.switchUser(bob);
        alice.driver.switchTo().window(oldWindow);
        alice.run("window.dispatchEvent(new Event('focus'))");
        alice.waitForText("#current-user", bob);
    }

    @Test
    void aLateAnswerDoesNotReplaceTheOpenProfile() {
        Browser alice = browser("alice").registered();
        alice.hold("/api/profile");
        alice.click("#nav-profile");
        alice.waitUntilHeld();
        alice.click(".brand");
        alice.see("#home");
        alice.click("#nav-profile");
        alice.click(COMEDY);
        alice.waitForText("#save-status", "Kaydedildi");

        alice.release();

        alice.waitForTexts("#genres :checked + span", "Komedi");
        alice.click(COMEDY);
        alice.waitForText("#save-status", "Kaydedildi");
        alice.reload();
        alice.see("#genres");
        assertThat(alice.texts("#genres :checked + span")).isEmpty();
    }

    @Test
    void aLateRoomDoesNotReplaceTheOpenProfile() {
        Browser alice = browser("alice").registered();
        alice.hold("/api/rooms");
        alice.click("#create-form button");
        alice.waitUntilHeld();
        alice.click("#nav-profile");
        alice.see("#genres");

        alice.release();

        assertThat(alice.run("return location.hash")).isEqualTo("#/profile");
    }

    @Test
    void homeLinksWorkWhenTheAddressIsAlreadyHome() {
        Browser alice = browser("alice").registered();
        alice.driver.executeCdpCommand("Network.enable", Map.of());
        for (String link : List.of("#screen-error a", ".brand")) {
            alice.driver.executeCdpCommand("Network.setBlockedURLs", Map.of("urls", List.of("*/api/auth/me")));
            alice.open("/?" + uniqueName("again") + "#/");
            alice.waitForText("#error-text", "Sunucuya ulaşılamıyor");

            alice.driver.executeCdpCommand("Network.setBlockedURLs", Map.of("urls", List.of()));
            alice.click(link);

            alice.see("#home");
        }
    }

    @Test
    void profileLinkOpensTheProfileAfterAFailureAndLeavesAnOpenOneAlone() {
        Browser alice = browser("alice").registered();
        alice.run("window.failing = '/api/profile'");
        alice.click("#nav-profile");
        alice.waitForText("#error-text", "Film servisi şu anda yanıt vermiyor");
        alice.run("window.failing = null");

        alice.click("#nav-profile");
        alice.see("#genres");

        alice.type("#movie-search", "matrix");
        alice.click("#nav-profile");
        assertThat(alice.driver.findElement(By.id("screen-profile")).isDisplayed()).isTrue();
        alice.waitForTexts("#search-results .title", "The Matrix");
    }

    @Test
    void homeLinkAfterAFailedStartKeepsTheLogin() {
        Browser alice = browser("alice").registered();
        alice.driver.executeCdpCommand("Network.enable", Map.of());
        alice.driver.executeCdpCommand("Network.setBlockedURLs", Map.of("urls", List.of("*/api/auth/me")));
        alice.open("/?again#/profile");
        alice.waitForText("#error-text", "Sunucuya ulaşılamıyor");

        alice.driver.executeCdpCommand("Network.setBlockedURLs", Map.of("urls", List.of()));
        alice.click("#screen-error a");

        alice.see("#home");
    }

    @Test
    void failedDeckCanBeLoadedAgain() {
        Browser alice = browser("alice").registered();
        Browser bob = browser("bob").registered();
        bob.joinRoom(alice.createRoom());
        alice.run("window.failing = '/deck'");
        alice.click("#start");
        alice.waitForText("#deck-error", "Film servisi şu anda yanıt vermiyor");

        alice.run("window.failing = null");
        alice.click("#deck-retry");
        alice.see(TITLE);
    }

    @Test
    void anEmptyDeckIsNotTheEndOfTheVotes() {
        Browser alice = browser("alice").registered();
        Browser bob = browser("bob").registered();
        bob.joinRoom(alice.createRoom());
        alice.run("""
                window.realFetch = window.fetch;
                window.fetch = (url, options) => url.endsWith("/deck")
                  ? Promise.resolve(new Response("[]")) : window.realFetch(url, options);""");
        alice.click("#start");
        alice.waitForText("#deck-error", "Kalan filmler yüklenemedi");
        assertThat(alice.driver.findElement(By.id("waiting")).isDisplayed()).isFalse();

        alice.run("window.fetch = window.realFetch");
        alice.click("#deck-retry");
        alice.see(TITLE);
    }

    @Test
    void aLateRoomViewDoesNotBringBackTheLobby() {
        Browser alice = browser("alice").registered();
        Browser bob = browser("bob").registered();
        String code = alice.createRoom();
        bob.joinRoom(code);
        alice.waitForTexts(MEMBER_NAMES, alice.username, bob.username);
        alice.hold("/api/rooms/" + code);
        alice.run("window.dispatchEvent(new Event('online'))"); // Makes the page read the room.
        alice.waitUntilHeld();
        alice.click("#start");
        alice.see(TITLE);

        alice.release();

        assertThat(alice.driver.findElement(By.cssSelector(TITLE)).isDisplayed()).isTrue();
        assertThat(alice.driver.findElement(By.id("lobby")).isDisplayed()).isFalse();
    }

    @Test
    void twoUsersGetTheirMovieWithLiveUpdates() {
        Browser alice = browser("alice").registered();
        Browser bob = browser("bob").registered();
        alice.chooseOnlyWesterns();
        String code = alice.createRoom();
        alice.run("window.notReloaded = true");
        assertThat(alice.see("#start").isEnabled()).isFalse();

        bob.joinRoom(code);
        bob.run("window.notReloaded = true");
        alice.waitForTexts(MEMBER_NAMES, alice.username, bob.username);
        assertThat(bob.texts("#start")).containsExactly("");
        alice.click("#start");

        String movie = alice.text(TITLE);
        alice.click(WANT);
        bob.waitForTexts(MEMBER_STATES, "1 / 2", "0 / 2");
        voteForNext(bob, movie); // Everyone has the same movies, but in their own order.
        alice.waitForTexts(MEMBER_STATES, "1 / 2", "1 / 2");
        assertThat(alice.driver.findElement(By.id("result")).isDisplayed()).isFalse();
        alice.vote(MAYBE);
        bob.waitForText("#ticket .position", "2 / 2");
        voteForNext(bob, movie);

        for (Browser browser : new Browser[]{alice, bob}) {
            browser.waitForText("#result-verdict", "Hepinizin zevkine en uygun film");
            assertThat(browser.text("#result-movie h2")).isEqualTo(movie);
            assertThat(browser.run("return window.notReloaded")).isEqualTo(true);
            assertThat(browser.run("return document.querySelector('#live').textContent"))
                    .isEqualTo("Hepinizin zevkine en uygun film bu! " + movie);
        }
        bob.reload();
        bob.waitForText("#result-movie h2", movie);
    }

    @Test
    void theMoviesRollByAndStopAtTheResult() {
        Browser alice = browser("alice").registered();
        Browser bob = browser("bob").registered();
        String movie = finishWithAWish(alice, bob);

        alice.see("#reel .track");
        // Stands still at the end of the roll, however slow the test is.
        alice.run("""
                window.roll = document.querySelector("#reel .track").getAnimations()[0];
                window.roll.pause();
                window.roll.currentTime = window.roll.effect.getComputedTiming().endTime;""");
        assertThat(alice.driver.findElement(By.id("outcome")).isDisplayed()).isFalse();
        assertThat(alice.run("""
                const frame = document.querySelector("#reel .window").getBoundingClientRect();
                const middle = frame.left + frame.width / 2;
                return [...document.querySelectorAll("#reel .poster")].find((poster) => {
                  const { left, right } = poster.getBoundingClientRect();
                  return left < middle && middle < right;
                }).textContent;""")).isEqualTo(movie);

        alice.run("window.roll.play()");
        alice.waitForText("#result-movie h2", movie);
        assertThat(alice.driver.findElement(By.id("reel")).isDisplayed()).isFalse();
    }

    @Test
    void theRollCanBeSkipped() {
        Browser alice = browser("alice").registered();
        String movie = finishWithAWish(alice, browser("bob").registered());
        alice.see("#reel .track");
        alice.run("document.querySelector('#reel .track').getAnimations()[0].pause()"); // Never ends by itself.

        alice.click("#reel-skip");

        alice.waitForText("#result-movie h2", movie);
        assertThat(alice.run("return document.activeElement.id")).isEqualTo("room-title");
    }

    @Test
    void nothingRollsForUsersWhoWantLessMotion() {
        Browser alice = browser("alice").registered();
        alice.driver.executeCdpCommand("Emulation.setEmulatedMedia", Map.of("features",
                List.of(Map.of("name", "prefers-reduced-motion", "value", "reduce"))));
        String movie = finishWithAWish(alice, browser("bob").registered());

        alice.waitForText("#result-movie h2", movie);
        assertThat(alice.driver.findElements(By.cssSelector("#reel .track"))).isEmpty();
    }

    @Test
    void reloadWhileSwipingKeepsThePlace() {
        Browser alice = browser("alice").registered();
        startRoom(alice, browser("bob").registered());
        String first = alice.text(TITLE);
        alice.press(Keys.ARROW_RIGHT);
        alice.waitForTexts(MEMBER_STATES, "1 / 20", "0 / 20");
        alice.until(d -> !alice.text(TITLE).equals(first));
        String second = alice.text(TITLE);

        alice.reload();
        alice.waitForText(TITLE, second);
        alice.waitForText("#ticket .position", "2 / 20");
        alice.press(Keys.ARROW_LEFT);
        alice.waitForTexts(MEMBER_STATES, "2 / 20", "0 / 20");
    }

    @Test
    void inviteLinkSurvivesLogin() {
        Browser alice = browser("alice").registered();
        String code = alice.createRoom();
        Browser bob = browser("bob");
        bob.open(alice.see("#invite-link").getAttribute("value").replaceFirst("^https?://[^/]+", ""));

        bob.waitForText("#invite-note", code);
        bob.click("#show-register");
        bob.submitCredentials("#register-form", bob.username, Browser.PASSWORD);
        bob.see("#welcome-genres-step");
        // Bob is in the room already, so a start does not shut out a slow answer.
        alice.waitForTexts(MEMBER_NAMES, alice.username, bob.username);
        bob.reload();
        bob.skipTaste();

        bob.waitForTexts(MEMBER_NAMES, alice.username, bob.username);
        alice.waitForTexts(MEMBER_NAMES, alice.username, bob.username);
        assertThat(bob.text("#room-code")).isEqualTo(code);
    }

    @Test
    void roomWithoutAnyWishSaysSo() {
        Browser alice = browser("alice").registered();
        Browser bob = browser("bob").registered();
        alice.chooseOnlyWesterns();
        startRoom(alice, bob);

        passAll(alice);
        alice.see("#waiting");
        alice.waitForText("#waiting-for", bob.username);
        alice.reload();
        alice.see("#waiting");
        passAll(bob);

        alice.waitForText("#result-verdict", "Uygun bir film çıkmadı");
        bob.waitForText("#result-verdict", "Uygun bir film çıkmadı");
        bob.see("#result-retry"); // The page cannot tell this from a movie that could not be loaded.
        assertThat(alice.texts("#result-movie h2")).isEmpty();
    }

    @Test
    void withoutAMovieForEveryoneTheClosestOneWins() {
        Browser alice = browser("alice").registered();
        Browser bob = browser("bob").registered();
        alice.chooseOnlyWesterns();
        startRoom(alice, bob);

        String movie = alice.text(TITLE);
        alice.click(WANT);
        alice.until(d -> !alice.text(TITLE).equals(movie));
        alice.vote(NO);
        passAll(bob);

        bob.waitForText("#result-verdict", "Herkese uyan bir film çıkmadı");
        assertThat(bob.text("#result-movie h2")).isEqualTo(movie);
    }

    @Test
    void aMovieVotedAsWatchedAppearsInTheProfile() {
        Browser alice = browser("alice").registered();
        startRoom(alice, browser("bob").registered());
        assertThat(alice.texts(".choices button")).containsExactly("İzlemek istemiyorum", "İzlemek istiyorum",
                "İzledim", "İzlemedim, olabilir");
        alice.vote(MAYBE);
        alice.waitForText("#ticket .position", "2 / 20");
        String movie = alice.text(TITLE);
        alice.vote(WATCHED);
        alice.waitForText("#ticket .position", "3 / 20");

        alice.click("#nav-profile");

        alice.waitForTexts("#watched .title", movie);
    }

    @Test
    void doubleClickCastsOneVote() {
        Browser alice = browser("alice").registered();
        Browser bob = browser("bob").registered();
        startRoom(alice, bob);

        alice.doubleClick(NO, Duration.ZERO);
        alice.waitForText("#ticket .position", "2 / 20");
        alice.see("#ticket:not([aria-busy])");
        alice.doubleClick(NO, Duration.ofMillis(400)); // The next card is there already.
        alice.see("#ticket:not([aria-busy])");
        assertThat(alice.text("#ticket .position")).isEqualTo("3 / 20");
        bob.waitForTexts(MEMBER_STATES, "2 / 20", "0 / 20");
    }

    @Test
    void touchSwipesVote() {
        Browser alice = browser("alice").registered();
        Browser bob = browser("bob").registered();
        alice.chooseOnlyWesterns();
        startRoom(alice, bob);
        String movie = alice.text(TITLE);

        alice.swipe("#ticket", 30); // Too short, so the card returns.
        alice.swipe("#ticket", 300);
        alice.waitForText("#ticket .position", "2 / 2");
        alice.see("#ticket:not([aria-busy])");
        alice.swipe("#ticket", -300);
        alice.see("#waiting");
        passAll(bob);

        alice.waitForText("#result-movie h2", movie); // The only one somebody wants.
    }

    @Test
    void theNextMovieStartsAtItsTopOnAPhone() {
        Browser alice = browser("alice").registered();
        Browser bob = browser("bob").registered();
        alice.driver.manage().window().setSize(new Dimension(500, 700));
        alice.run("""
                const realFetch = window.fetch;
                window.fetch = async (url, options) => {
                  const response = await realFetch(url, options);
                  if (!url.endsWith("/deck")) return response;
                  const movies = await response.json();
                  return new Response(JSON.stringify(movies.map((movie) =>
                    ({ ...movie, overview: "Uzun bir özet. ".repeat(100) }))));
                };""");
        startRoom(alice, bob);
        alice.run("document.querySelector('#ticket .overview').scrollIntoView(false)");
        assertThat(titleIsOnTheScreen(alice)).isFalse();

        alice.click(WANT);

        alice.waitForText("#ticket .position", "2 / 20");
        assertThat(titleIsOnTheScreen(alice)).isTrue();
    }

    @Test
    void votingInAFinishedRoomShowsTheResult() {
        Browser alice = browser("alice").registered();
        Browser bob = browser("bob").registered();
        alice.chooseOnlyWesterns();
        startRoom(alice, bob);
        passAll(bob);
        alice.click(WANT);
        alice.waitForText("#ticket .position", "2 / 2");
        String code = alice.text("#room-code");
        alice.run("window.muted = true; window.ignored = ['visibilitychange', 'focus']"); // Misses the other tab.
        String oldTab = alice.openNewTab();
        alice.open("/#/room/" + code);
        alice.vote(WANT);
        alice.see("#result");
        alice.driver.switchTo().window(oldTab);
        assertThat(alice.driver.findElement(By.id("result")).isDisplayed()).isFalse();

        alice.vote(WANT);

        alice.waitForText("#result-verdict", "Herkese uyan bir film çıkmadı");
    }

    @Test
    void reconnectsAndCatchesUpAfterALostConnection() {
        Browser alice = browser("alice").registered();
        Browser bob = browser("bob").registered();
        String code = alice.createRoom();
        alice.run("window.muted = true");
        bob.joinRoom(code);
        assertThat(alice.texts(MEMBER_NAMES)).containsExactly(alice.username);

        alice.run("window.muted = false; window.sockets.at(-1).close()");

        alice.waitForTexts(MEMBER_NAMES, alice.username, bob.username);
        alice.click("#start");
        alice.see(TITLE);
        bob.click(WANT);
        alice.waitForTexts(MEMBER_STATES, "0 / 20", "1 / 20");
    }

    @Test
    void reconnectingByHandOpensOneConnection() {
        Browser alice = browser("alice").registered();
        alice.createRoom();
        alice.run("window.sockets.at(-1).dispatchEvent(new MessageEvent('message', { data: 'ERROR\\n\\n\\0' }))");
        alice.see("#reconnect");
        alice.run("window.muted = true"); // The next connection stays unfinished.
        alice.click("#reconnect");
        alice.until(d -> alice.run("return window.sockets.length").equals(2L));

        assertThat(alice.driver.findElement(By.id("reconnect")).isDisplayed()).isFalse();
        alice.waitForText("#offline-text", "Yeniden bağlanılıyor");
    }

    @Test
    void waitingInARoomKeepsTheLoginAlive() {
        Browser alice = browser("alice").registered();
        alice.run("window.hurry = true"); // Speeds up the timer. Each request extends the login on the server.
        alice.createRoom();
        alice.run("performance.clearResourceTimings()");

        alice.until(d -> (Long) alice.run("return performance.getEntriesByType('resource')"
                + ".filter((r) => r.name.includes('/api/rooms/')).length") >= 3);
    }

    @Test
    void endOfTheLoginLeadsBackToTheRoomAfterANewLogin() {
        Browser alice = browser("alice").registered();
        String code = alice.createRoom();
        String roomTab = alice.openNewTab();
        alice.click("#logout");
        alice.see("#login-form");
        alice.driver.switchTo().window(roomTab);

        alice.submitCredentials("#login-form", alice.username, Browser.PASSWORD);

        alice.waitForText("#room-code", code);
        alice.waitForTexts(MEMBER_NAMES, alice.username);
    }

    @Test
    void theHomeScreenListsTheRoomsOfTheUser() {
        Browser alice = browser("alice").registered();
        assertThat(alice.driver.findElement(By.id("my-rooms")).isDisplayed()).isFalse();
        String code = alice.createRoom();

        alice.click(".brand");
        alice.waitForTexts("#rooms .title", "Grup toplanıyor");
        alice.click("#rooms a");

        alice.waitForText("#room-code", code);
    }

    @Test
    void theHostRemovesAMemberWhoStoppedVoting() {
        Browser alice = browser("alice").registered();
        Browser bob = browser("bob").registered();
        alice.chooseOnlyWesterns();
        startRoom(alice, bob);
        alice.vote(WANT);
        alice.waitForText("#ticket .position", "2 / 2");
        alice.vote(MAYBE);
        alice.see("#waiting");
        assertThat(bob.texts("#members .remove")).isEmpty();

        alice.click("#members .remove");
        alice.driver.switchTo().alert().accept();

        alice.waitForText("#result-verdict", "Hepinizin zevkine en uygun film");
        alice.waitForTexts(MEMBER_NAMES, alice.username);
        bob.waitForText("#error-text", "Artık bu odada değilsin");
    }

    @Test
    void theNextMemberLeadsTheRoomWhenTheHostLeaves() {
        Browser alice = browser("alice").registered();
        Browser bob = browser("bob").registered();
        bob.joinRoom(alice.createRoom());
        assertThat(bob.texts("#start")).containsExactly("");

        alice.click("#leave-room");
        alice.driver.switchTo().alert().accept();

        alice.see("#home");
        bob.waitForTexts(MEMBER_NAMES, bob.username);
        bob.see("#start");
    }

    @Test
    void unknownRoomsAreExplained() {
        Browser alice = browser("alice").registered();
        alice.type("#join-form [name=code]", " ZZZZZZ "); // Pasted codes can have spaces around them.
        alice.click("#join-form button");
        alice.waitForText("#join-form .error", "Bu kodla bir oda yok");

        alice.open("/#/room/ZZZZZZ");
        alice.waitForText("#error-text", "Bu kodla bir oda yok");
    }

    private static void startRoom(Browser host, Browser guest) {
        guest.joinRoom(host.createRoom());
        host.click("#start");
        host.see(TITLE);
        guest.see(TITLE);
    }

    private static String welcomeButton(String title, String text) {
        return "//*[@id='welcome-movies']/li[.//*[normalize-space()='" + title + "']]//button[normalize-space()='"
                + text + "']";
    }

    /** Votes in a new room with two movies until the result is there. Returns the only movie somebody wants. */
    private static String finishWithAWish(Browser host, Browser guest) {
        host.chooseOnlyWesterns();
        startRoom(host, guest);
        passAll(guest);
        String movie = host.text(TITLE);
        host.vote(WANT);
        host.waitForText("#ticket .position", "2 / 2");
        host.vote(NO);
        return movie;
    }

    /** Wants the favorite, and would not mind the others. */
    private static void voteForNext(Browser browser, String favorite) {
        browser.see("#ticket:not([aria-busy])");
        browser.vote(browser.text(TITLE).equals(favorite) ? WANT : MAYBE);
    }

    /** The vote buttons cover the lower end of a small screen. */
    private static boolean titleIsOnTheScreen(Browser browser) {
        return (boolean) browser.run("""
                const title = document.querySelector("#ticket h2").getBoundingClientRect();
                return title.top >= 0 && title.bottom <= document.querySelector(".choices").getBoundingClientRect().top;
                """);
    }

    /** Votes against both movies of a short deck. */
    private static void passAll(Browser browser) {
        browser.waitForText("#ticket .position", "1 / 2");
        browser.click(NO);
        browser.waitForText("#ticket .position", "2 / 2");
        browser.vote(NO);
    }
}
