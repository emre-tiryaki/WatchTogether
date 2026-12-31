package com.watchtogether.e2e;

import org.openqa.selenium.By;
import org.openqa.selenium.Dimension;
import org.openqa.selenium.Keys;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.WindowType;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.interactions.Actions;
import org.openqa.selenium.interactions.PointerInput;
import org.openqa.selenium.interactions.Sequence;
import org.openqa.selenium.support.ui.ExpectedCondition;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/** One person at one browser, with its own cookies. Every step waits until the page is ready for it. */
class Browser implements AutoCloseable {

    static final String PASSWORD = "secret1";
    private static final Duration TIMEOUT = Duration.ofSeconds(15);

    /**
     * Lets a test drop the live connection, lose messages, fail the requests of one path with a 503, hold back
     * one answer, ignore events of the window, and speed up the timers of a minute or more. Runs in the page
     * before its own scripts.
     */
    private static final String TEST_HOOKS = """
            const RealSocket = WebSocket;
            window.sockets = [];
            window.WebSocket = class extends RealSocket {
              constructor(...args) {
                super(...args);
                window.sockets.push(this);
                this.addEventListener("message", (event) => {
                  if (window.muted) event.stopImmediatePropagation();
                });
              }
            };
            for (const type of ["visibilitychange", "focus"]) {
              window.addEventListener(type, (event) => {
                if (window.ignored?.includes(type)) event.stopImmediatePropagation();
              }, true);
            }
            const realInterval = window.setInterval;
            window.setInterval = (action, ms) => realInterval(action, window.hurry && ms >= 60000 ? 200 : ms);
            const realFetch = window.fetch;
            window.fetch = async (url, options) => {
              if (window.failing && url.includes(window.failing)) return new Response("{}", { status: 503 });
              const held = window.holding && url.endsWith(window.holding);
              if (held) window.holding = null;
              const response = await realFetch(url, options);
              if (held) {
                await new Promise((resolve) => window.release = resolve);
                const text = await response.text();
                response.text = async () => {
                  setTimeout(() => window.released = true); // Runs after the page has handled the answer.
                  return text;
                };
              }
              return response;
            };
            """;

    final String username;
    final ChromeDriver driver;
    private final String baseUrl;

    Browser(String baseUrl, String username) {
        this.baseUrl = baseUrl;
        this.username = username;
        ChromeOptions options = new ChromeOptions();
        options.addArguments("--headless=new", "--no-sandbox", "--disable-dev-shm-usage", "--lang=tr");
        // Chrome warns about leaked passwords in a dialog that swallows clicks. Some test accounts trigger it.
        options.setExperimentalOption("prefs", Map.of("profile.password_manager_leak_detection", false));
        driver = new ChromeDriver(options);
        driver.manage().window().setSize(new Dimension(1280, 900));
        driver.executeCdpCommand("Page.addScriptToEvaluateOnNewDocument", Map.of("source", TEST_HOOKS));
    }

    @Override
    public void close() {
        driver.quit();
    }

    void open(String path) {
        driver.get(baseUrl + path);
    }

    void reload() {
        driver.navigate().refresh();
    }

    /** Opens the start page, creates the account and ends on the home screen, without telling any taste. */
    Browser registered() {
        askedForTaste();
        skipTaste();
        see("#home");
        return this;
    }

    /** Opens the start page, creates the account and ends on the questions about the taste. */
    Browser askedForTaste() {
        open("/");
        click("#show-register");
        submitCredentials("#register-form", username, PASSWORD);
        see("#welcome-genres-step");
        return this;
    }

    void skipTaste() {
        click("#welcome-genres-step [data-skip]");
    }

    void submitCredentials(String form, String name, String password) {
        type(form + " [name=username]", name);
        type(form + " [name=password]", password);
        click(form + " button:not([type])");
    }

    String createRoom() {
        click("#create-form button");
        see("#lobby");
        return text("#room-code");
    }

    void joinRoom(String code) {
        type("#join-form [name=code]", code);
        click("#join-form button");
        see("#lobby");
    }

    /** Keeps the deck of the next room short: the catalog of WatchTogetherE2E has two movies of this genre. */
    void chooseOnlyWesterns() {
        open("/#/profile");
        click("//*[@id='genres']//label[normalize-space()='Vahşi Batı']");
        waitForText("#save-status", "Kaydedildi");
        open("/#/");
        see("#home");
    }

    void click(String selector) {
        until(ExpectedConditions.elementToBeClickable(by(selector))).click();
    }

    void type(String selector, String text) {
        WebElement field = see(selector);
        field.clear();
        field.sendKeys(text);
    }

    void press(Keys key) {
        new Actions(driver).sendKeys(key).perform();
    }

    /** The pause is the time between the two clicks. */
    void doubleClick(String selector, Duration pause) {
        new Actions(driver).click(see(selector)).pause(pause).click().perform();
    }

    /** Votes as soon as the page takes the next vote. */
    void vote(String selector) {
        see("#ticket:not([aria-busy])");
        click(selector);
    }

    /** Drags a finger over the element, by a number of pixels to the right (or left when negative). */
    void swipe(String selector, int distance) {
        PointerInput finger = new PointerInput(PointerInput.Kind.TOUCH, "finger");
        PointerInput.Origin element = PointerInput.Origin.fromElement(see(selector));
        driver.perform(List.of(new Sequence(finger, 0)
                .addAction(finger.createPointerMove(Duration.ZERO, element, 0, 0))
                .addAction(finger.createPointerDown(PointerInput.MouseButton.LEFT.asArg()))
                .addAction(finger.createPointerMove(Duration.ofMillis(200), element, distance, 0))
                .addAction(finger.createPointerUp(PointerInput.MouseButton.LEFT.asArg()))));
    }

    /** Opens the start page in a new tab, which shares the login. Returns the handle of the tab left behind. */
    String openNewTab() {
        String left = driver.getWindowHandle();
        driver.switchTo().newWindow(WindowType.TAB);
        open("/");
        return left;
    }

    /** Ends the login and creates another account in this tab. */
    void switchUser(String name) {
        click("#logout");
        click("#show-register");
        submitCredentials("#register-form", name, PASSWORD);
        waitForText("#current-user", name);
        skipTaste();
        see("#home");
    }

    /** Keeps back the answer to the next request of this path until release(). */
    void hold(String path) {
        run("window.holding = '" + path + "'");
    }

    /** Waits until the server has answered the held request. */
    void waitUntilHeld() {
        until(d -> run("return Boolean(window.release)").equals(true));
    }

    /** Gives the held answer to the page, and waits until the page has handled it. */
    void release() {
        run("window.release()");
        until(d -> run("return Boolean(window.released)").equals(true));
    }

    WebElement see(String selector) {
        return until(ExpectedConditions.visibilityOfElementLocated(by(selector)));
    }

    void waitForText(String selector, String expected) {
        until(ExpectedConditions.textToBePresentInElementLocated(by(selector), expected));
    }

    /** Waits until exactly these texts are in the matching elements. */
    void waitForTexts(String selector, String... expected) {
        until(d -> texts(selector).equals(List.of(expected)));
    }

    <T> T until(ExpectedCondition<T> condition) {
        return new WebDriverWait(driver, TIMEOUT)
                .ignoring(org.openqa.selenium.StaleElementReferenceException.class)
                .withMessage(() -> username + " sees at " + driver.getCurrentUrl() + ":\n"
                        + driver.findElement(By.tagName("body")).getText())
                .until(condition);
    }

    String text(String selector) {
        return see(selector).getText();
    }

    List<String> texts(String selector) {
        return driver.findElements(by(selector)).stream().map(WebElement::getText).toList();
    }

    Object run(String script) {
        return driver.executeScript(script);
    }

    private static By by(String selector) {
        return selector.startsWith("//") ? By.xpath(selector) : By.cssSelector(selector);
    }
}
