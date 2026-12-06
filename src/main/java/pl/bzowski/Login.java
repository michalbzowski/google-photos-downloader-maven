package pl.bzowski;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import java.time.Duration;

/**
 * Logowanie do Google Photos.
 *
 * Strategia niezawodności:
 *  - najpierw sprawdzamy, czy sesja już żyje (profil z poprzedniego uruchomienia) — nic nie robimy;
 *  - tylko gdy nie żyje: formularz e-mail/hasło (dane wyłącznie z lokalnej konfiguracji);
 *  - wykrycie CAPTCHA / weryfikacji 2FA → czyste zatrzymanie (LoginBlockedException, kod 2)
 *    z instrukcją — nigdy pętla "próbuje logować się w kółko".
 */
public final class Login {

    private static final By LOGIN_BUTTON = By.xpath(
            "//button[contains(.,'Otwórz Zdjęcia Google') or contains(.,'Open Google Photos')]");
    private static final By SIGN_IN_TEXT = By.xpath(
            "//span[normalize-space()='Zaloguj się'] | //span[normalize-space()='Sign in']"
                    + " | //div[normalize-space()='Zaloguj się']");
    private static final By EMAIL_FIELD = By.xpath("//input[@type='email'] | //input[@autocomplete='email']");
    private static final By PASSWORD_FIELD = By.xpath("//input[@type='password']");
    private static final By CAPTCHA = By.cssSelector(
            "iframe[src*='recaptcha'], iframe[title*='recaptcha'], .g-recaptcha");
    private static final By GRID_ITEM = By.cssSelector("a[href*='/photo/']");
    private static final By EMPTY_LIBRARY = By.xpath(
            "//*[contains(text(),'Brak zdjęć') or contains(text(),'No photos') or contains(text(),'empty')]");

    private Login() {
    }

    public static void ensureLoggedIn(BrowserSession session, Config cfg) {
        WebDriver driver = session.driver();
        Log.inf("Otwieram Google Photos…");
        driver.get("https://photos.google.com");

        if (libraryReady(driver, Duration.ofSeconds(25))) {
            Log.inf("Sesja aktywna — widać bibliotekę zdjęć, logowanie niepotrzebne.");
            return;
        }

        String email = cfg.googleEmail();
        String password = cfg.googleAppPassword();
        if (email == null || password == null) {
            throw new LoginBlockedException(
                    "Sesja Google nie żyje, a w konfiguracji brakuje google.email / google.appPassword.\n"
                            + "Wariant A: uzupełnij config/application.json.  Wariant B: uruchom raz z oknem"
                            + " (--headless=false) i zaloguj się ręcznie — sesja zostanie zapamiętana w profilu (\"" + cfg.userDataDir() + "\").");
        }

        if (captchaVisible(driver, Duration.ofSeconds(2))) {
            throw captchaBlocked(cfg);
        }

        Log.inf("Formularz logowania — wpisuję dane z lokalnej konfiguracji…");
        clickEventually(driver, LOGIN_BUTTON, 30,
                "Nie znalazłem przycisku logowania („Otwórz Zdjęcia Google”) — strona wygląda inaczej, niż się spodziewałem.");

        tryClickText(driver, SIGN_IN_TEXT, 6); // opcjonalny ekran wyboru konta / „Zaloguj się"

        WebElement emailField = clickableOf(driver, EMAIL_FIELD, 30,
                "Nie znalazłem pola e-mail na stronie logowania Google.");
        emailField.clear();
        emailField.sendKeys(email);
        clickEventually(driver, By.id("identifierNext"), 15,
                "Po podaniu adresu nie pojawił się przycisk kontynuacji (identifierNext).");

        if (captchaVisible(driver, Duration.ofSeconds(2))) {
            throw captchaBlocked(cfg);
        }

        WebElement passwordField = clickableOf(driver, PASSWORD_FIELD, 30,
                "Nie znalazłem pola hasła — Google może od razu żądać kodu weryfikacyjnego.");
        passwordField.clear();
        passwordField.sendKeys(password);
        clickEventually(driver, By.id("passwordNext"), 15,
                "Po wpisie hasła nie pojawił się przycisk zalogowania (passwordNext).");

        // Do 60 s czekam na wynik: albo biblioteka, albo sygnał blokady.
        long deadline = System.currentTimeMillis() + 60_000L;
        while (System.currentTimeMillis() < deadline) {
            if (libraryReady(driver, Duration.ofSeconds(2))) {
                Log.inf("Zalogowano pomyślnie.");
                return;
            }
            if (captchaVisible(driver, Duration.ofMillis(250))) {
                throw captchaBlocked(cfg);
            }
            Log.sleepMs(750);
        }
        if (libraryReady(driver, Duration.ofSeconds(5))) {
            Log.inf("Zalogowano pomyślnie.");
            return;
        }
        throw new LoginBlockedException(
                "Po 60 s Google nadal nie pokazuje biblioteki — prawdopodobnie CAPTCHA albo „zbyt wiele prób logowania”.\n"
                        + "Uruchom raz z --headless=false i dokończ logowanie ręcznie; sesja zostanie zapamiętana w profilu.");
    }

    private static LoginBlockedException captchaBlocked(Config cfg) {
        return new LoginBlockedException(
                "Wykryłem CAPTCHA / weryfikację dodatkową (2FA) po stronie Google.\n"
                        + "Uruchom raz z oknem: --headless=false, dokończ weryfikację ręcznie — sesja zostanie zapamiętana"
                        + " w profilu (" + cfg.userDataDir() + ") i kolejne uruchomienia pójdą bez hasła.");
    }

    static boolean libraryReady(WebDriver driver, Duration timeout) {
        try {
            new WebDriverWait(driver, timeout).until(ExpectedConditions.presenceOfElementLocated(GRID_ITEM));
            return true;
        } catch (Exception e) {
            try {
                new WebDriverWait(driver, Duration.ofSeconds(2))
                        .until(ExpectedConditions.presenceOfElementLocated(EMPTY_LIBRARY));
                return true;
            } catch (Exception e2) {
                return false;
            }
        }
    }

    private static boolean captchaVisible(WebDriver driver, Duration timeout) {
        try {
            new WebDriverWait(driver, timeout).until(ExpectedConditions.presenceOfElementLocated(CAPTCHA));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static void clickEventually(WebDriver driver, By locator, int seconds, String notFoundMessage) {
        try {
            WebElement el = new WebDriverWait(driver, Duration.ofSeconds(seconds))
                    .until(ExpectedConditions.elementToBeClickable(locator));
            el.click();
        } catch (Exception e) {
            throw new LoginBlockedException(notFoundMessage, e);
        }
    }

    private static void tryClickText(WebDriver driver, By locator, int seconds) {
        try {
            WebElement el = new WebDriverWait(driver, Duration.ofSeconds(seconds))
                    .until(ExpectedConditions.elementToBeClickable(locator));
            el.click();
        } catch (Exception ignored) {
            // opcjonalny krok — nie każdy flow go ma
        }
    }

    private static WebElement clickableOf(WebDriver driver, By locator, int seconds, String notFoundMessage) {
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(seconds))
                    .until(ExpectedConditions.elementToBeClickable(locator));
        } catch (Exception e) {
            throw new LoginBlockedException(notFoundMessage, e);
        }
    }
}
