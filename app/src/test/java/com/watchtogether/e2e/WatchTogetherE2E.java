package com.watchtogether.e2e;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.Keys;
import org.openqa.selenium.WindowType;

import static org.assertj.core.api.Assertions.assertThat;

/** The user journeys in real browsers, against the real server with H2 and the seed catalog. */
class WatchTogetherE2E extends BrowserTest {

    private static final String TITLE = "#ticket h2";
    private static final String MEMBER_NAMES = "#members .name";
    private static final String MEMBER_STATES = "#members .state";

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
    void profileIsSavedAndRestored() {
        Browser alice = browser("alice").registered();
        alice.click("#nav-profile");
        alice.click("//*[@id='genres']//label[normalize-space()='Komedi']");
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
    void failedSaveKeepsTheChoicesForAnotherTry() {
        Browser alice = browser("alice").registered();
        alice.click("#nav-profile");
        alice.see("#genres");
        alice.run("window.failing = '/api/profile'");
        alice.click("//*[@id='genres']//label[normalize-space()='Komedi']");
        alice.waitForText("#profile-error", "Film servisi şu anda yanıt vermiyor");
        alice.waitForTexts("#genres :checked + span", "Komedi");

        alice.run("window.failing = null");
        alice.click("#profile-retry");
        alice.waitForText("#save-status", "Kaydedildi");
        alice.reload();
        alice.waitForTexts("#genres :checked + span", "Komedi");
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
    void twoUsersReachAMatchWithLiveUpdates() {
        Browser alice = browser("alice").registered();
        Browser bob = browser("bob").registered();
        String code = alice.createRoom();
        alice.run("window.notReloaded = true");
        assertThat(alice.see("#start").isEnabled()).isFalse();

        bob.joinRoom(code);
        bob.run("window.notReloaded = true");
        alice.waitForTexts(MEMBER_NAMES, alice.username, bob.username);
        assertThat(bob.texts("#start")).containsExactly("");
        alice.click("#start");

        String movie = alice.text(TITLE);
        bob.waitForText(TITLE, movie);
        alice.click("#like");
        bob.waitForTexts(MEMBER_STATES, "1 / 20", "0 / 20");
        bob.click("#like");

        for (Browser browser : new Browser[]{alice, bob}) {
            browser.waitForText("#result-verdict", "Herkes izlemek istiyor");
            assertThat(browser.text("#result-movie h2")).isEqualTo(movie);
            assertThat(browser.run("return window.notReloaded")).isEqualTo(true);
        }
        bob.reload();
        bob.waitForText("#result-movie h2", movie);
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

        bob.waitForTexts(MEMBER_NAMES, alice.username, bob.username);
        alice.waitForTexts(MEMBER_NAMES, alice.username, bob.username);
        assertThat(bob.text("#room-code")).isEqualTo(code);
    }

    @Test
    void roomWithoutAnyLikeSaysSo() {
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

        alice.waitForText("#result-verdict", "Kimse bir film beğenmedi");
        bob.waitForText("#result-verdict", "Kimse bir film beğenmedi");
        assertThat(alice.texts("#result-movie h2")).isEmpty();
    }

    @Test
    void withoutACommonMovieTheMostLikedOneWins() {
        Browser alice = browser("alice").registered();
        Browser bob = browser("bob").registered();
        alice.chooseOnlyWesterns();
        startRoom(alice, bob);

        String movie = alice.text(TITLE);
        alice.click("#like");
        alice.until(d -> !alice.text(TITLE).equals(movie));
        alice.click("#pass");
        passAll(bob);

        bob.waitForText("#result-verdict", "En çok beğenilen film");
        assertThat(bob.text("#result-movie h2")).isEqualTo(movie);
    }

    @Test
    void doubleClickCastsOneVote() {
        Browser alice = browser("alice").registered();
        Browser bob = browser("bob").registered();
        startRoom(alice, bob);

        alice.doubleClick("#pass");
        alice.waitForText("#ticket .position", "2 / 20");
        alice.click("#pass");
        bob.waitForTexts(MEMBER_STATES, "2 / 20", "0 / 20");
    }

    @Test
    void touchSwipesVote() {
        Browser alice = browser("alice").registered();
        Browser bob = browser("bob").registered();
        startRoom(alice, bob);
        String movie = alice.text(TITLE);

        alice.swipe("#ticket", 30); // Too short, so the card returns.
        alice.swipe("#ticket", 300);
        alice.waitForText("#ticket .position", "2 / 20");
        bob.click("#like");

        alice.waitForText("#result-movie h2", movie);
    }

    @Test
    void votingInAFinishedRoomShowsTheResult() {
        Browser alice = browser("alice").registered();
        Browser bob = browser("bob").registered();
        startRoom(alice, bob);
        alice.click("#like");
        alice.waitForText("#ticket .position", "2 / 20");

        alice.run("window.muted = true");
        bob.click("#like");
        bob.see("#result");
        alice.click("#like");

        alice.waitForText("#result-verdict", "Herkes izlemek istiyor");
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
        bob.click("#like");
        alice.waitForTexts(MEMBER_STATES, "0 / 20", "1 / 20");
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
        String roomTab = alice.driver.getWindowHandle();
        alice.driver.switchTo().newWindow(WindowType.TAB);
        alice.open("/");
        alice.click("#logout");
        alice.see("#login-form");
        alice.driver.switchTo().window(roomTab);

        alice.submitCredentials("#login-form", alice.username, Browser.PASSWORD);

        alice.waitForText("#room-code", code);
        alice.waitForTexts(MEMBER_NAMES, alice.username);
    }

    @Test
    void unknownRoomsAreExplained() {
        Browser alice = browser("alice").registered();
        alice.type("#join-form [name=code]", "ZZZZZZ");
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

    /** Votes against both movies of a short deck. */
    private static void passAll(Browser browser) {
        browser.waitForText("#ticket .position", "1 / 2");
        browser.click("#pass");
        browser.waitForText("#ticket .position", "2 / 2");
        browser.click("#pass");
    }
}
