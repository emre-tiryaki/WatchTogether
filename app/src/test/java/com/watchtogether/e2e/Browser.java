package com.watchtogether.e2e;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.openqa.selenium.By;
import org.openqa.selenium.NoSuchElementException;
import org.openqa.selenium.OutputType;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.support.ui.ExpectedCondition;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

/** One group member's own Chrome window. */
class Browser implements AutoCloseable {

    /** Longer than the page's polling interval, so another member's action has time to arrive. */
    private static final Duration TIMEOUT = Duration.ofSeconds(15);

    private final ChromeDriver driver;

    Browser() {
        ChromeOptions options = new ChromeOptions();
        options.addArguments("--headless=new", "--no-sandbox", "--disable-dev-shm-usage", "--window-size=1280,900");
        driver = new ChromeDriver(options);
    }

    void open(String url) {
        driver.get(url);
    }

    WebElement visible(String testId) {
        return await(ExpectedConditions.visibilityOfElementLocated(byTestId(testId)));
    }

    void click(String testId) {
        await(ExpectedConditions.elementToBeClickable(byTestId(testId))).click();
    }

    void type(String testId, String text) {
        WebElement input = visible(testId);
        input.clear();
        input.sendKeys(text);
    }

    String text(String testId) {
        return visible(testId).getText();
    }

    boolean isDisplayed(String testId) {
        List<WebElement> elements = driver.findElements(byTestId(testId));
        return !elements.isEmpty() && elements.getFirst().isDisplayed();
    }

    /** Votes on the movie at the top of the deck and waits until the next one is shown. */
    void voteOnTop(boolean like) {
        String movie = topMovieId();
        click(like ? "like" : "pass");
        await(driver -> !topMovieId().equals(movie));
    }

    String topMovieId() {
        return await(driver -> driver.findElement(byTestId("ticket")).getDomAttribute("data-movie-id"));
    }

    void awaitVerdict(String movieId, String verdict) {
        await(ExpectedConditions.visibilityOfElementLocated(result(movieId, "[data-verdict=" + verdict + "]")));
    }

    void awaitNoResult(String movieId) {
        await(ExpectedConditions.numberOfElementsToBe(result(movieId, ""), 0));
    }

    void awaitCount(String testId, int count) {
        await(ExpectedConditions.numberOfElementsToBe(byTestId(testId), count));
    }

    void acceptDialog() {
        await(ExpectedConditions.alertIsPresent()).accept();
    }

    void awaitHidden(String testId) {
        await(ExpectedConditions.invisibilityOfElementLocated(byTestId(testId)));
    }

    void fillByName(String formId, String name, String value) {
        WebElement input = await(ExpectedConditions.visibilityOfElementLocated(
                By.cssSelector("#" + formId + " [name=" + name + "]")));
        input.clear();
        input.sendKeys(value);
    }

    void screenshot(Path file) {
        try {
            Files.createDirectories(file.getParent());
            Files.write(file, driver.getScreenshotAs(OutputType.BYTES));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void close() {
        driver.quit();
    }

    private <T> T await(ExpectedCondition<T> condition) {
        return new WebDriverWait(driver, TIMEOUT)
                .ignoring(StaleElementReferenceException.class)
                .ignoring(NoSuchElementException.class)
                .until(condition);
    }

    private static By byTestId(String testId) {
        return By.cssSelector("[data-testid=" + testId + "]");
    }

    private static By result(String movieId, String suffix) {
        return By.cssSelector("[data-testid=result][data-movie-id='" + movieId + "']" + suffix);
    }
}
