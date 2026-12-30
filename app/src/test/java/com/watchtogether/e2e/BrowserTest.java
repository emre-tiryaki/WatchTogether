package com.watchtogether.e2e;

import org.junit.jupiter.api.AfterEach;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Starts the server on a random port, and closes the browsers a test opened. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:e2e-${random.uuid};DB_CLOSE_DELAY=-1", "tmdb.api-key="})
abstract class BrowserTest {

    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    @LocalServerPort
    private int port;

    private final List<Browser> browsers = new ArrayList<>();

    @AfterEach
    void closeBrowsers() {
        browsers.forEach(Browser::close);
    }

    /** A new browser session. The username is unique, and is not registered yet. */
    Browser browser(String prefix) {
        return browserOf(uniqueName(prefix));
    }

    /** A username that nobody has yet. */
    static String uniqueName(String prefix) {
        return prefix + SEQUENCE.incrementAndGet();
    }

    Browser browserOf(String username) {
        Browser browser = new Browser("http://localhost:" + port, username);
        browsers.add(browser);
        return browser;
    }
}
