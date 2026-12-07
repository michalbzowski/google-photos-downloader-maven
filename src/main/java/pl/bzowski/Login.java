package pl.bzowski;

import org.openqa.selenium.By;
import java.util.List;
import java.util.Locale;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.Keys;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import java.net.URI;
import java.time.Duration;

/**
 * Logowanie do Google Photos — zbudowane wokół adresów URL, nie zgadywania po DOM:
 *
 *  - klasyfikacja stanu po finalnym URL (stateOf): biblioteka / strona gościa / flow logowania;
 *    stron marketingowych i pustych bibliotek dawno już nie mylę z „sesja aktywna";
 *  - gdy nie ma sesji: formularz e-mail → hasło (dane TYLKO z lokalnej konfiguracji),
 *    przejścia Enterem — bez polowania na id przycisków między wersjami UI Google;
 *  - drugi czynnik logowania (SMS / aplikacja) → program CZEKA (domyślnie 240 s,
 *    konfigurowalne login.twoFactorTimeoutSeconds) i podpowiada co robić; człowieka
 *    zastępuje tylko po sukcesie (URL wskazuje bibliotekę);
 *  - CAPTCHA / „zbyt wiele prób" / konto w innym serwisie → czyste zatrzymanie
 *    (LoginBlockedException, kod 2) — nigdy pętla logowania w kółko.
 */
public final class Login {

    /** Stan sesji wywnioskowany z adresu URL — czysta funkcja, łatwa do testowania. */
    public enum State { SIGNED_IN, GUEST_PAGE, SIGNIN_FLOW, UNKNOWN }

    private static final By IDENTIFIER_INPUT = By.cssSelector(
            "input[data-inputfield='identifier'], input[type='email'], " +
                    "input[autocomplete='username'], input[name='GmailUsername']");
    private static final By PASSWORD_INPUT = By.cssSelector("input[type='password']");
    private static final By ONE_TIME_CODE = By.cssSelector(
            "input[autocomplete='one-time-code'], input[name='otpPincode'], input[name='smsCode'], " +
                    "input[data-inputfield='supplementalfactorverification'], " +
                    "input[data-inputfield='p2cfcfemail']");
    private static final By CAPTCHA = By.cssSelector(
            "iframe[src*='recaptcha'], iframe[title*='recaptcha'], .g-recaptcha");
    private static final By GRID_ITEM = By.cssSelector("a[href*='/photo/']");
    private static final By EMPTY_LIBRARY = By.xpath(
            "//*[contains(text(),'Brak zdjęć') or contains(text(),'No photos')]");
    private static final By BLOCKED_TEXT = By.xpath(
            "//*[contains(text(),'zbyt wiele prób') or contains(text(),'too many attempts') "
                    + "or contains(text(),'This browser or app may not be secure') "
                    + "or contains(text(),'To protect your account')]");

    private Login() {
    }

    public static void ensureLoggedIn(BrowserSession session, Config cfg) {
        WebDriver driver = session.driver();
        Log.inf("Otwieram Google Photos…");
        driver.get("https://photos.google.com/");
        // Redirekcje rozstrzygają się na poziomie HTTP — po driver.get URL jest ostateczny.
        State st = stateOf(driver, driver.getCurrentUrl());

        if (st == State.UNKNOWN) {
            // Host photos, ale widok się jeszcze nie rozpoznał — daję mu 15 s (stare UI ładuje wolno).
            long until = System.currentTimeMillis() + 15000L;
            while (!confirmLibrary(driver) && System.currentTimeMillis() < until) {
                sleep(1000);
            }
            st = stateOf(driver, driver.getCurrentUrl());
        }

        if (st == State.SIGNED_IN) {
            if (confirmLibrary(driver)) {
                checkAccountMatchesConfig(driver, cfg);
                Log.inf("Sesja aktywna — widać bibliotekę zdjęć, logowanie niepotrzebne.");
            } else {
                // W bibliotece jesteśmy, ale siatki nie ma (pusta? inne ułożenie?) — sprawdzam raz jeszcze.
                driver.get("https://photos.google.com/");
                if (!confirmLibrary(driver)) {
                    Log.warn("Zalogowany, ale nie rozpoznałem widoku biblioteki — spróbuję dalej; "
                            + "jeśli nie ma tam zdjęć, zakończysz komunikatem o pustej bibliotece.");
                } else {
                    checkAccountMatchesConfig(driver, cfg);
                }
            }
            return;
        }

        // Niezalogowany (flow logowania / strona gościa / nieznana) — potrzebne dane z lokalnego configu.
        String email = cfg.googleEmail();
        String password = cfg.googleAppPassword();
        if (email == null || password == null) {
            throw new ConfigException(
                    "Google zalogować się musi, a w twoim config/application.json brak google.email albo "
                            + "google.appPassword (adresy domenowe: https://myaccount.google.com/apppasswords).\n"
                            + "Wariant B: uruchom raz z --headless=false i zaloguj ręcznie — sesja zostanie "
                            + "zapamiętana w profilu (" + cfg.userDataDir() + ") i następne razy pójdą bez hasła.");
        }

        loginSequence(driver, email, password);
        waitForAuthOutcome(driver, cfg, email);
    }

    // ================= sekwencja logowania =================

    private static void loginSequence(WebDriver driver, String email, String password) {
        // Przechodzę do wejścia flow — Google przekieruje na identifier (V3 albo klasyczny).
        State st = stateOf(driver, driver.getCurrentUrl());
        if (st == State.UNKNOWN) {
            long until = System.currentTimeMillis() + 15000L;
            while (!confirmLibrary(driver) && System.currentTimeMillis() < until) {
                sleep(1000);
            }
            st = stateOf(driver, driver.getCurrentUrl());
        }
        if (st != State.SIGNIN_FLOW) {
            Log.inf("Przechodzę na stronę logowania…");
            driver.get("https://photos.google.com/login");
            sleep(1200);
        }

        if (captchaVisible(driver, Duration.ofSeconds(1))) {
            throw captchaBlocked();
        }

        // Krok 1: identyfikator (e-mail). Jeśli flow zaczął od hasła (konto pojedyncze), polu nie ma — pomijam.
        WebElement identifier = null;
        try {
            identifier = new WebDriverWait(driver, Duration.ofSeconds(20))
                    .until(ExpectedConditions.elementToBeClickable(IDENTIFIER_INPUT));
        } catch (Exception ignored) {
            Log.warn("Nie widać pola e-mail — może to być formularz tylko-hasłowy, przechodzę dalej.");
        }
        if (identifier != null) {
            Log.inf("Wpisuję e-mail (dane z lokalnej konfiguracji)…");
            identifier.clear();
            identifier.sendKeys(email);
            pressEnter(driver);
            sleep(1500);
            if (captchaVisible(driver, Duration.ofSeconds(1))) {
                throw captchaBlocked();
            }
        }

        // Krok 2: hasło.
        WebElement passwordField = clickableOf(driver, PASSWORD_INPUT, 40,
                "Po e-mailu nie pojawiło się pole hasła — Google pokazuje może drugi czynnik albo blokadę.");
        Log.inf("Wpisuję hasło…");
        passwordField.clear();
        passwordField.sendKeys(password);
        pressEnter(driver);
        sleep(1500);
    }

    /**
     * Po wpisie hasła: czekam na rozstrzygnięcie. Może to być biblioteka (sukces),
     * drugi czynnik (człowiek dokończą — mam na to cfg.twoFactorTimeoutSeconds),
     * albo blokada (CAPTCHA / zbyt wiele prób) — wtedy czyste zatrzymanie.
     */
    private static void waitForAuthOutcome(WebDriver driver, Config cfg, String email) {
        long timeoutMs = cfg.twoFactorTimeoutSeconds() * 1000L;
        Log.inf("Czekam na wynik logowania (do " + cfg.twoFactorTimeoutSeconds()
                + " s). Jeśli Google poprosi o drugi czynnik — dokończ telefonem/aplikacją, "
                + "sam tu poczekam.");
        long deadline = System.currentTimeMillis() + timeoutMs;
        boolean hinted2fa = false;
        while (System.currentTimeMillis() < deadline) {
            State st = stateOf(driver, driver.getCurrentUrl());
            // UNKNOWN = host photos, biblioteka się ładuje — pętla po prostu czeka.
            if (st == State.SIGNED_IN) {
                if (confirmLibrary(driver)) {
                    checkAccountMatchesConfig(driver, cfg);
                    Log.inf("Zalogowano pomyślnie — biblioteka gotowa.");
                    return;
                }
                // w bibliotece, ale siatka jeszcze się ładuje — pomieszkayę chwilę w pętli
            }
            if (st == State.SIGNIN_FLOW) {
                if (blockedVisible(driver)) {
                    throw captchaBlocked();
                }
                if (!hinted2fa && twoFactorVisible(driver)) {
                    hinted2fa = true;
                    Log.warn("Widzę drugi czynnik logowania (SMS / kod z aplikacji). "
                            + "Dokończ na telefonie — czekam, aż Google puści dalej.");
                }
            }
            sleep(2000);
        }
        // po deadline — ostatnia próba rozstrzygnięcia
        if (stateOf(driver, driver.getCurrentUrl()) == State.SIGNED_IN) {
            checkAccountMatchesConfig(driver, cfg);
            Log.inf("Zalogowano pomyślnie — biblioteka gotowa.");
            return;
        }
        if (twoFactorVisible(driver)) {
            throw new LoginBlockedException(
                    "Drugi czynnik logowania nie został dokończony w " + cfg.twoFactorTimeoutSeconds()
                            + " s. Dokończ na telefonie, potem odpal ponownie — "
                            + "lub zwiększ limit: login.twoFactorTimeoutSeconds w configu.");
        }
        throw new LoginBlockedException(
                "Po " + cfg.twoFactorTimeoutSeconds()
                        + " s Google nadal nie pokazuje biblioteki. Prawdopodobne przyczyny: CAPTCHA, "
                        + "\"zbyt wiele prób logowania\" albo ekran weryfikacyjny wymagający człowieka.\n"
                        + "Najczęściej działa: uruchom raz z --headless=false (okno), dokończ logowanie ręcznie — "
                        + "sesja zostanie zapamiętana w profilu (" + cfg.userDataDir() + ").");
    }
    /** Ochrona przed obcym kontem. */
    private static void checkAccountMatchesConfig(WebDriver driver, Config cfg) {
        String configured = cfg.googleEmail();
        if (configured == null) return;
        String visible = visibleAccountEmail(driver);
        if (visible == null) {
            Log.warn("Nie moge odczytac adresu konta - pominam weryfikacje zgodnosci.");
            return;
        }
        if (!configured.equalsIgnoreCase(visible)) {
            throw new LoginBlockedException(
                "Konto w browserze nie zgadza sie z google.email w configu:\n"
                + "  sesja:  " + visible + "\n"
                + "  config: " + configured + "\n"
                + "Zatrzymuje, bo nie wolno dotykac cudzego konta."
                        + "\nPoprawka: wyloguj inne konto w profilu ("
                        + cfg.userDataDir() + ") albo zmien google.email w configu.");
        }
    }

    /** Zwraca email z atrybutow UI (title / aria-label) albo null. */
    private static String visibleAccountEmail(WebDriver driver) {
        try {
            String js =
                    "const p = /[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+[.][a-zA-Z][a-zA-Z]/;" +
                    " const e = document.querySelectorAll('[title],[aria-label]');" +
                    " for (const el of e) {" +
                    "   const v = el.getAttribute('title') || el.getAttribute('aria-label');" +
                    "   if (v) { const m = v.match(p); if (m) return m[0]; }" +
                    " } return null;";
            Object r = ((JavascriptExecutor) driver).executeScript(js);
            return r == null ? null : String.valueOf(r).trim();
        } catch (Exception e) {
            return null;
        }
    }

    /** Klasyfikacja biezacego adresu + potwierdzona tresc (stare i nowe UI). */
    private static State stateOf(WebDriver driver, String url) {
        String u = url == null ? "" : url.toLowerCase(Locale.ROOT);
        if (u.contains("accounts.google")) {
            return State.SIGNIN_FLOW;
        }
        if (u.contains("/signin/") || u.contains("/a/identifier")) {
            return State.SIGNIN_FLOW;
        }
        if (u.contains("myaccount.google") || u.contains("support.google")
                || u.contains("/about") || u.contains("maps")) {
            return State.GUEST_PAGE;
        }
        if (u.contains("photos.google.com/login")) {
            return State.SIGNIN_FLOW;
        }
        // Host photos oznacza, ze Google nas puściło — zalogowany to widok
        // biblioteki (root, /library, albumy). Jesli widoku nie rozpoznałem,
        // stronie daję chwilę (UNKNOWN), NIE wchodzę od razu w flow logowania.
        if (u.contains("photos.google")) {
            return confirmLibrary(driver) ? State.SIGNED_IN : State.UNKNOWN;
        }
        return State.GUEST_PAGE;
    }

    /** Czy strona to faktycznie biblioteke zdjec — tytul PL/EN albo pole wyszukiwania w nagłówku. */
    private static boolean confirmLibrary(WebDriver driver) {
        try {
            String t = driver.getTitle().toUpperCase(Locale.ROOT);
            if (t.contains("BIBLIOTEKA") || t.contains("LIBRARY")
                    || t.contains("GOOGLE ZDJĘCIA") || t.contains("GOOGLE PHOTOS")) {
                return true;
            }
        } catch (Exception e) {
            // tytulu nie da się odczytać — dalej po DOM
        }
        try {
            // Nagłówek biblioteki ma pole „Szukaj w Google Zdjęciach” — obecne w obu wersjach UI.
            if (!driver.findElements(By.cssSelector(
                    "input[autocomplete='search'], input[type='search'], input[name='q'],"
                            + " [role='searchbox'], input[aria-label*='Szukaj'], input[aria-label*='Search']"))
                    .isEmpty()) {
                return true;
            }
        } catch (Exception ignored) {
            // DOM w stanie przejściowym
        }
        return false;
    }

    /** Tresc strony (dolny zapis), puste przy problemach. */
    private static String pageText(WebDriver driver) {
        try {
            Object r = ((JavascriptExecutor) driver).executeScript(
                    "return document.body == null ? '' : (document.body.innerText || '');");
            return r == null ? "" : String.valueOf(r).toLowerCase(Locale.ROOT);
        } catch (Exception e) {
            return "";
        }
    }

    /** Czy na stronie wida drugi czynnik logowania (2FA). */
    private static boolean twoFactorVisible(WebDriver driver) {
        String t = pageText(driver);
        if (t.isEmpty()) { return false; }
        String[] keys = {"kod", "code", "one-time", "2-factor", "2fa",
                "autentkacj", "logowanie dwuetap"};
        for (String k : keys) { if (t.contains(k)) { return true; } }
        return false;
    }

    /** Sciana ryzyka/CAPTCHA - nie walimy w nia. */
    private static boolean blockedVisible(WebDriver driver) {
        String t = pageText(driver);
        if (t.isEmpty()) { return false; }
        String[] keys = {"captcha", "unusual access", "niezwyczajna",
                "zbyt wiele prob", "try again later"};
        for (String k : keys) { if (t.contains(k)) { return true; } }
        return false;
    }

    /** Wyjatki "zabezpieczenia Google" — rzucane po `throw captchaBlocked();`. */
    private static LoginBlockedException captchaBlocked() {
        Log.warn("Google pokazuje CAPTCHA / sciane ryzyka — nie wale w nia.");
        return new LoginBlockedException(
                "Logowanie zablokowane przez zabezpieczenia Google (CAPTCHA, \"zbyt wiele prob\").\n"
                        + "Rozwiazanie: poczekaj kilkanascie minut albo uruchom raz z --headless=false, "
                        + "dokolcz logowanie recznie — sesja zostanie zapamieta w profilu ("
                        + "browser.userDataDir) i nastepne razy beda bez hasla.");
    }

    /** Czy w krotkim oknie pojawilo sie CAPTCHA (recaptcha iframe). */
    private static boolean captchaVisible(WebDriver driver, Duration timeout) {
        long limit = System.currentTimeMillis() + Math.min(timeout.toMillis(), 5000L);
        while (true) {
            if (visibleAny(driver, CAPTCHA)) { return true; }
            if (System.currentTimeMillis() >= limit) { return false; }
            sleep(500);
        }
    }

    private static boolean visibleAny(WebDriver driver, By by) {
        try {
            for (WebElement el : driver.findElements(by)) {
                if (el.isDisplayed()) { return true; }
            }
        } catch (Exception e) {
            // selektor umarł — traktujemy jak "nie ma"
        }
        return false;
    }

    private static void pressEnter(WebDriver driver) {
        try {
            driver.switchTo().activeElement().sendKeys(Keys.ENTER);
        } catch (Exception e) {
            // element aktywny nie chce - ignorujemy
        }
    }

    /** Czekam na klikalny element po by; po czasie — czyste zatrzymanie z rada. */
    private static WebElement clickableOf(WebDriver driver, By by, int seconds, String notFoundMessage) {
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(seconds))
                    .until(ExpectedConditions.elementToBeClickable(by));
        } catch (Exception e) {
            Log.warn(notFoundMessage);
            throw new LoginBlockedException(notFoundMessage);
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (Exception e) {
            Thread.currentThread().interrupt();
        }
    }
}
